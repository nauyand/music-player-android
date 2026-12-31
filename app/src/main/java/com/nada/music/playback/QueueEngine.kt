package com.nada.music.playback

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import com.nada.music.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.random.Random

/**
 * Mengatur antrean [player]: radio otomatis, acak pintar, urutan acak, dan lagu yang gagal.
 * Dipisah dari [PlaybackService] supaya bisa diuji dengan ExoPlayer asli tanpa service.
 */
@UnstableApi
class QueueEngine(
    private val player: ExoPlayer,
    private val scope: CoroutineScope,
    private val library: Library,
    private val errorPolicy: StreamErrorPolicy,
) : Player.Listener {

    /** Data yang dibutuhkan untuk memilih lagu berikutnya. */
    interface Library {
        /** Lagu terkait dari YouTube. */
        suspend fun related(songId: String): List<Song>

        /** Riwayat, lagu yang sering diputar, dan favorit. */
        suspend fun personal(): List<Song>

        /** Lagu yang sedang populer, untuk pengguna yang riwayatnya masih sedikit. */
        suspend fun popular(count: Int): List<Song>

        suspend fun recordPlay(song: Song)
    }

    /** Lagu di antrean ini yang sudah pernah diputar (atau dicoba, kalau gagal). */
    private val playedIds = HashSet<String>()

    /** Lagu yang baru dicatat ke riwayat setelah benar-benar terdengar. */
    private var pendingRecord: Song? = null
    private var lastHeard: Song? = null

    private var extendingFor: String? = null
    private var extendJob: Job? = null

    /** Percobaan ulang untuk error pemutar (dekoder, output audio) pada lagu sekarang. */
    private var playerRetries = 0
    private var lastErrorPositionMs = 0L
    private var consecutiveSkips = 0
    private var keepSkipMessage = false

    fun start() {
        player.addListener(this)
        // Acak pintar dinyalakan: buang sisa hasil pencarian / radio, ganti dengan campuran baru.
        scope.launch {
            SmartShuffle.enabled.drop(1).collect { on -> if (on) replaceFillers() }
        }
        // Internet putus terlalu lama: jeda, supaya baterai tidak terkuras dan musik tidak tiba-tiba
        // berbunyi berjam-jam kemudian saat HP kebetulan tersambung lagi.
        scope.launch {
            PlaybackStatus.waitingForNetwork.collectLatest { waiting ->
                if (!waiting) return@collectLatest
                delay(MAX_OFFLINE_WAIT_MS)
                if (player.playbackState == Player.STATE_BUFFERING) {
                    player.pause()
                    // Kalau masih offline, statusnya menyala lagi dan batas waktunya dihitung ulang.
                    PlaybackStatus.setWaitingForNetwork(false)
                }
            }
        }
    }

    /** Dipanggil saat pengguna memutar daftar baru, sebelum antreannya diganti. */
    fun onQueueReplaced() {
        playedIds.clear()
        consecutiveSkips = 0
        lastHeard = null
        extendJob?.cancel()
        extendingFor = null
        PlaybackStatus.setSkipped(null)
    }

    // ---- Kejadian pemutar ----

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        mediaItem ?: return
        playerRetries = 0
        if (!keepSkipMessage) PlaybackStatus.setSkipped(null)
        keepSkipMessage = false
        PlaybackStatus.setWaitingForNetwork(false)
        // Setelah error pemutar berhenti total: "berikutnya" dari notifikasi atau headset perlu
        // menyiapkannya lagi, kalau tidak lagunya tidak pernah mulai.
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && player.playbackState == Player.STATE_IDLE) {
            player.prepare()
        }
        playedIds += mediaItem.mediaId
        pendingRecord = mediaItem.toSong()
        recordIfHeard()
        repairShuffleOrder()
        extendIfNeeded()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) = recordIfHeard()

    override fun onPlaybackStateChanged(playbackState: Int) {
        when (playbackState) {
            Player.STATE_READY -> {
                consecutiveSkips = 0
                PlaybackStatus.setWaitingForNetwork(false)
            }
            // Antrean habis padahal radio belum sempat (atau gagal) menambah lagu: coba sekali lagi.
            Player.STATE_ENDED -> extendIfNeeded(force = true)
            else -> Unit
        }
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) repairShuffleOrder()
    }

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = repairShuffleOrder()

    /** Lagu yang gagal dimuat tidak masuk riwayat, supaya tidak dipilih lagi oleh acak pintar. */
    private fun recordIfHeard() {
        if (!player.isPlaying) return
        val song = pendingRecord ?: return
        pendingRecord = null
        lastHeard = song
        scope.launch { library.recordPlay(song) }
    }

    // ---- Lagu yang gagal ----

    override fun onPlayerError(error: PlaybackException) {
        PlaybackStatus.setWaitingForNetwork(false)
        val current = player.currentMediaItem ?: return
        val currentIndex = player.currentMediaItemIndex
        val failure = errorPolicy.takeFailure()

        // Gagal dimuat: percobaan ulang sudah dilakukan oleh StreamErrorPolicy, jadi langsung dilewati.
        if ((error as? ExoPlaybackException)?.type == ExoPlaybackException.TYPE_SOURCE) {
            skip(currentIndex, failure?.takeIf { it.songId == current.mediaId }?.reason ?: "gagal dimuat")
            return
        }

        // Dekoder atau output audio (mis. saat pindah Bluetooth): biasanya pulih kalau disiapkan ulang.
        val position = player.currentPosition
        if (abs(position - lastErrorPositionMs) > RETRY_RESET_MS) playerRetries = 0
        lastErrorPositionMs = position
        if (playerRetries < MAX_PLAYER_RETRIES) {
            playerRetries++
            Log.w(TAG, "Pemutar error (${error.errorCodeName}), menyiapkan ulang", error)
            // Error membaca isi audio (3xxx) atau dekoder (4xxx) bisa berasal dari cache yang rusak.
            if (error.errorCode in 3000..4999) errorPolicy.forget(current.mediaId)
            player.prepare()
            return
        }
        // Output audio HP yang bermasalah (5xxx) juga menggagalkan lagu lain, jadi jangan dilewati.
        if (error.errorCode in 5000..5999) return
        skip(currentIndex, "tidak bisa diputar di HP ini")
    }

    private fun skip(failedIndex: Int, reason: String) {
        val failed = player.getMediaItemAt(failedIndex).toSong()
        playedIds += failed.id
        Log.w(TAG, "Gagal memutar ${failed.id} \"${failed.title}\": $reason")
        PlaybackStatus.setSkipped("\"${failed.title}\" dilewati: $reason")
        // Kalau beberapa lagu berturut-turut gagal, masalahnya bukan di lagunya. Berhenti di sini
        // supaya antrean tidak habis terlewati; tombol putar mencoba lagi.
        if (++consecutiveSkips > MAX_CONSECUTIVE_SKIPS) return

        val next = nextIndexAfter(failedIndex)
        if (next != null) jumpTo(next) else continueAfterLastFailed()
    }

    private fun jumpTo(index: Int) {
        keepSkipMessage = true
        player.seekToDefaultPosition(index)
        player.prepare()
    }

    /** Lagu terakhir di antrean gagal: lanjutkan radio dari lagu terakhir yang berhasil. */
    private fun continueAfterLastFailed() {
        val seed = lastHeard ?: return
        extendJob?.cancel()
        extendJob = scope.launch {
            val songs = moreSongs(seed)
            ensureActive()
            if (songs.isEmpty() || player.playerError == null) return@launch
            val first = player.mediaItemCount
            player.addMediaItems(songs.map { it.toMediaItem(filler = true) })
            jumpTo(first)
        }
    }

    // ---- Radio & acak pintar ----

    /**
     * Radio otomatis: saat tidak ada lagu lagi setelah yang sekarang, tambahkan lagu terkait supaya
     * musik tidak berhenti. Kalau acak pintar aktif, yang ditambahkan campuran riwayat, favorit, dan
     * lagu terkait (lihat [SmartShuffle]).
     */
    private fun extendIfNeeded(force: Boolean = false) {
        if (player.repeatMode != Player.REPEAT_MODE_OFF && !SmartShuffle.enabled.value) return
        val current = player.currentMediaItem ?: return
        if (nextIndexAfter(player.currentMediaItemIndex, Player.REPEAT_MODE_OFF) != null) return
        if (extendingFor == current.mediaId && !force) return
        extendingFor = current.mediaId
        extendJob?.cancel()
        extendJob = scope.launch {
            val songs = moreSongs(current.toSong())
            ensureActive()
            if (songs.isEmpty()) {
                extendingFor = null
                return@launch
            }
            if (player.currentMediaItem?.mediaId != current.mediaId) return@launch
            player.addMediaItems(songs.map { it.toMediaItem(filler = true) })
            if (player.playbackState == Player.STATE_ENDED) player.seekToNextMediaItem()
        }
    }

    private suspend fun moreSongs(seed: Song): List<Song> {
        val queue = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).toSong() }
        return runCatching {
            if (SmartShuffle.enabled.value) {
                smartBatch(seed, queue)
            } else {
                val existing = queue.map { it.id }.toSet()
                library.related(seed.id).filter { it.id !in existing }.distinctBy { it.id }.take(RADIO_BATCH)
            }
        }.onFailure { Log.w(TAG, "Radio gagal", it) }.getOrDefault(emptyList())
    }

    private suspend fun smartBatch(current: Song, queue: List<Song>): List<Song> = coroutineScope {
        var personal = library.personal().distinctBy { it.id }
        // Riwayat pengguna baru hampir cuma berisi lagu dari pencarian tadi.
        if (personal.distinctBy(SmartShuffle::artistKey).size < FEW_ARTISTS) {
            personal = personal + runCatching { library.popular(POPULAR_COUNT) }.getOrDefault(emptyList())
        }
        val relatedNow = async { runCatching { library.related(current.id) }.getOrDefault(emptyList()) }
        // Lagu "benih": lagu lain yang pernah didengar (atau, untuk pengguna baru, lagu terkait).
        val seeds = SmartShuffle.pickSeeds(current, personal, SEED_COUNT)
            .ifEmpty { SmartShuffle.pickSeeds(current, relatedNow.await(), SEED_COUNT) }
        val relatedSeeds = seeds
            .map { seed -> async { runCatching { library.related(seed.id) }.getOrDefault(emptyList()) } }
            .awaitAll()
            .flatten()
        SmartShuffle.mix(current, relatedNow.await(), relatedSeeds, personal, queue)
    }

    /**
     * Membuang lagu yang tidak dipilih pengguna (hasil pencarian lain, tambahan radio) dan belum
     * diputar, lalu mengisi antrean dengan campuran acak pintar. Playlist tidak disentuh.
     */
    private fun replaceFillers() {
        for (i in player.mediaItemCount - 1 downTo 0) {
            if (i == player.currentMediaItemIndex) continue
            val item = player.getMediaItemAt(i)
            if (item.isFiller && item.mediaId !in playedIds) player.removeMediaItem(i)
        }
        extendIfNeeded(force = true)
    }

    // ---- Urutan ----

    private fun repairShuffleOrder() {
        if (!player.shuffleModeEnabled || player.mediaItemCount < 2) return
        val timeline = player.currentTimeline
        val order = generateSequence(timeline.getFirstWindowIndex(true)) {
            timeline.getNextWindowIndex(it, Player.REPEAT_MODE_OFF, true)
        }.takeWhile { it != C.INDEX_UNSET }.toList().toIntArray()
        val fixed = ShuffleQueue.repair(
            order,
            player.currentMediaItemIndex,
            isUpNext = { player.getMediaItemAt(it).isUpNext },
            isPlayed = { idAt(it) in playedIds },
        )
        if (!fixed.contentEquals(order)) {
            player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(fixed, Random.nextLong()))
        }
    }

    private fun idAt(index: Int) = player.getMediaItemAt(index).mediaId

    /** Indeks lagu setelah [index] sesuai urutan putar, atau null kalau tidak ada. */
    private fun nextIndexAfter(
        index: Int,
        repeatMode: Int = if (player.repeatMode == Player.REPEAT_MODE_ALL) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF,
    ): Int? {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return null
        return timeline.getNextWindowIndex(index, repeatMode, player.shuffleModeEnabled)
            .takeIf { it != C.INDEX_UNSET && it != index }
    }

    private companion object {
        const val TAG = "QueueEngine"
        const val MAX_PLAYER_RETRIES = 2

        /** Error sejauh ini dari error sebelumnya dianggap masalah baru, bukan lagu yang rusak. */
        const val RETRY_RESET_MS = 10_000L
        const val MAX_OFFLINE_WAIT_MS = 10 * 60_000L
        const val MAX_CONSECUTIVE_SKIPS = 3
        const val RADIO_BATCH = 10

        /** Berapa lagu dari riwayat yang dipakai sebagai sumber lagu terkait. */
        const val SEED_COUNT = 3

        /** Di bawah jumlah penyanyi ini, riwayat dianggap belum cukup beragam. */
        const val FEW_ARTISTS = 6
        const val POPULAR_COUNT = 5
    }
}
