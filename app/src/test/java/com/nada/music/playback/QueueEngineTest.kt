package com.nada.music.playback

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.test.utils.FakeRenderer
import com.nada.music.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import java.io.IOException
import java.net.UnknownHostException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** Memutar antrean dengan ExoPlayer asli; hanya sumber datanya (YouTube) yang dibuat-buat. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, manifest = Config.NONE)
class QueueEngineTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Error yang dilempar berurutan saat lagu dibuka. Kalau habis, lagunya berhasil dimuat. */
    private val failures = ConcurrentHashMap<String, MutableList<(DataSpec) -> IOException>>()
    private val alwaysFails = ConcurrentHashMap<String, (DataSpec) -> IOException>()

    @Volatile
    private var online = true

    /** Internet putus begitu lagu ini selesai dibuka. */
    @Volatile
    private var offlineAfter: String? = null

    /** Lagu yang URL tersimpannya ditolak server sampai URL-nya dibuang dan diambil ulang. */
    @Volatile
    private var staleUrl: String? = null
    private val forgottenUrls = CopyOnWriteArrayList<String>()
    private val forgottenCaches = CopyOnWriteArrayList<String>()

    private val library = FakeLibrary()
    private val renderer = FlakyAudioRenderer()
    private lateinit var player: ExoPlayer
    private lateinit var engine: QueueEngine

    private class FakeLibrary : QueueEngine.Library {
        val heard = mutableListOf<String>()
        var related: (String) -> List<Song> = { emptyList() }
        var personal: List<Song> = emptyList()
        var popular: List<Song> = emptyList()

        override suspend fun related(songId: String) = related.invoke(songId)
        override suspend fun personal() = personal
        override suspend fun popular(count: Int) = popular.take(count)
        override suspend fun recordPlay(song: Song) {
            heard += song.id
        }
    }

    /** Renderer audio yang bisa dibuat gagal, seperti dekoder atau output audio HP yang bermasalah. */
    private class FlakyAudioRenderer : FakeRenderer(C.TRACK_TYPE_AUDIO) {
        @Volatile
        var failNext = 0

        @Volatile
        var errorCode = PlaybackException.ERROR_CODE_DECODING_FAILED

        override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
            if (failNext > 0) {
                failNext--
                throw ExoPlaybackException.createForRenderer(
                    IllegalStateException("rusak"), name, 0, null, C.FORMAT_HANDLED, false, errorCode,
                )
            }
            super.render(positionUs, elapsedRealtimeUs)
        }
    }

    private inner class ScriptedDataSource : BaseDataSource(true) {
        private var uri: Uri? = null
        private var data: ByteBuffer = ByteBuffer.allocate(0)

        override fun open(dataSpec: DataSpec): Long {
            val id = SongUri.videoId(dataSpec.uri)!!
            if (!online) throw IOException("Gagal", UnknownHostException("youtube"))
            if (id == offlineAfter) {
                offlineAfter = null
                online = false
            }
            if (id == staleUrl && id !in forgottenUrls) throw http(403)(dataSpec)
            alwaysFails[id]?.let { throw it(dataSpec) }
            failures[id]?.removeFirstOrNull()?.let { throw it(dataSpec) }
            uri = dataSpec.uri
            data = ByteBuffer.wrap(WAV).apply { position(dataSpec.position.toInt()) }
            return data.remaining().toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (!data.hasRemaining()) return C.RESULT_END_OF_INPUT
            val n = minOf(length, data.remaining())
            data.get(buffer, offset, n)
            return n
        }

        override fun getUri() = uri
        override fun close() = Unit
    }

    @Before
    fun setUp() {
        val policy = StreamErrorPolicy(
            isOnline = { online },
            forgetUrl = { forgottenUrls += it },
            forgetCache = { forgottenCaches += it },
            onWaitingForNetwork = PlaybackStatus::setWaitingForNetwork,
        )
        player = ExoPlayer.Builder(context, { _, _, _, _, _ -> arrayOf<Renderer>(renderer) })
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DataSource.Factory { ScriptedDataSource() }).setLoadErrorHandlingPolicy(policy),
            )
            .setClock(Clock.DEFAULT)
            .build()
        engine = QueueEngine(player, scope, library, policy)
        engine.start()
    }

    @After
    fun tearDown() {
        scope.cancel()
        player.release()
        SmartShuffle.set(context, false)
        PlaybackStatus.setSkipped(null)
        PlaybackStatus.setWaitingForNetwork(false)
    }

    private fun song(id: String, artist: String = "Artis $id") = Song(id, "Judul$id Lagu$id", artist, null, 6)

    private fun play(ids: List<String>, index: Int = 0, shuffle: Boolean = false, fillers: Boolean = false) {
        engine.onQueueReplaced()
        library.heard.clear()
        player.shuffleModeEnabled = shuffle
        player.setMediaItems(ids.mapIndexed { i, id -> item(song(id), filler = fillers && i != index) }, index, 0L)
        player.prepare()
        player.play()
    }

    private fun item(song: Song, filler: Boolean = false, upNext: Boolean = false) =
        song.toMediaItem(filler, upNext).buildUpon().setUri(SongUri.of(song.id)).build()

    /** Memajukan jam HP sampai [done], paling lama [maxSeconds] detik (waktu simulasi). */
    private fun runUntil(maxSeconds: Int = 200, stepMs: Int = STEP_MS, done: () -> Boolean): Boolean {
        repeat(maxSeconds * 1000 / stepMs) {
            if (done()) return true
            ShadowSystemClock.advanceBy(Duration.ofMillis(stepMs.toLong()))
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(1)
        }
        return done()
    }

    private fun runToEnd() = assertTrue("berhenti di ${library.heard}", runUntil { player.playbackState == Player.STATE_ENDED })

    private fun http(code: Int): (DataSpec) -> IOException = {
        HttpDataSource.InvalidResponseCodeException(code, null, null, emptyMap(), it, ByteArray(0))
    }

    private val unavailable: (DataSpec) -> IOException = {
        IOException("Gagal", ContentNotAvailableException("Video unavailable"))
    }

    // ---- Lagu yang terskip ----

    @Test
    fun rejectedUrlOfTheNextSongIsRefreshedInsteadOfSkipped() {
        staleUrl = "b"
        play(listOf("a", "b", "c"))
        runToEnd()
        assertEquals(listOf("a", "b", "c"), library.heard)
        assertTrue(forgottenUrls.isNotEmpty() && forgottenUrls.all { it == "b" })
        assertNull(PlaybackStatus.skipped.value)
    }

    @Test
    fun offlineWaitsAndThenContinuesWithTheSameSong() {
        offlineAfter = "a"
        play(listOf("a", "b", "c"))
        assertTrue(runUntil { player.currentMediaItem?.mediaId == "b" })
        assertFalse(runUntil(60) { player.currentMediaItem?.mediaId != "b" || player.playerError != null })
        assertEquals(Player.STATE_BUFFERING, player.playbackState)
        assertTrue(PlaybackStatus.waitingForNetwork.value)

        online = true
        runToEnd()
        assertEquals(listOf("a", "b", "c"), library.heard)
        assertFalse(PlaybackStatus.waitingForNetwork.value)
    }

    @Test
    fun longOfflineWaitEndsInPause() {
        offlineAfter = "a"
        play(listOf("a", "b"))
        assertTrue(runUntil { library.heard.size == 1 && player.playbackState == Player.STATE_BUFFERING })
        assertTrue(runUntil(11 * 60, stepMs = 200) { !player.playWhenReady })

        online = true
        runUntil(5) { false }
        assertEquals(listOf("a"), library.heard)
        player.play()
        runToEnd()
        assertEquals(listOf("a", "b"), library.heard)
    }

    @Test
    fun corruptDataClearsTheCacheAndRetries() {
        failures["b"] = mutableListOf(http(416))
        play(listOf("a", "b"))
        runToEnd()
        assertEquals(listOf("a", "b"), library.heard)
        assertEquals(listOf("b"), forgottenCaches)
    }

    @Test
    fun unavailableSongIsSkippedWithAReasonAndNotRecorded() {
        alwaysFails["b"] = unavailable
        play(listOf("a", "b", "c"))
        assertTrue(runUntil { "c" in library.heard })
        assertEquals("\"Judulb Lagub\" dilewati: tidak tersedia di YouTube", PlaybackStatus.skipped.value)
        assertEquals(listOf("a", "c"), library.heard)
    }

    @Test
    fun manyFailuresInARowStopInsteadOfBurningTheQueue() {
        val ids = listOf("a", "b", "c", "d", "e", "f", "g", "h")
        ids.drop(1).forEach { alwaysFails[it] = http(500) }
        play(ids)
        runUntil(400) { player.playerError != null && player.currentMediaItem?.mediaId == "e" }
        runUntil(5) { false }
        assertEquals("e", player.currentMediaItem?.mediaId)
        assertNotNull(player.playerError)

        // Server pulih: tombol putar melanjutkan dari lagu yang sama.
        alwaysFails.clear()
        player.prepare()
        runToEnd()
        assertEquals(listOf("a", "e", "f", "g", "h"), library.heard)
    }

    @Test
    fun nextButtonWorksAfterPlaybackStoppedWithAnError() {
        listOf("a", "b", "c", "d").forEach { alwaysFails[it] = unavailable }
        play(listOf("a", "b", "c", "d", "e"))
        assertTrue(runUntil { player.playerError != null && player.currentMediaItem?.mediaId == "d" })
        runUntil(1) { false }
        // Seperti tombol "berikutnya" di notifikasi atau headset: hanya pindah lagu, tanpa prepare().
        player.seekToNextMediaItem()
        runToEnd()
        assertEquals(listOf("e"), library.heard)
    }

    @Test
    fun radioContinuesWhenTheLastSongFails() {
        library.related = { id -> if (id == "a") listOf(song("r1"), song("r2")) else emptyList() }
        alwaysFails["b"] = unavailable
        play(listOf("a", "b"))
        assertTrue(runUntil { library.heard.size == 3 })
        assertEquals(listOf("a", "r1", "r2"), library.heard)
    }

    @Test
    fun audioGlitchRetriesTheSameSong() {
        play(listOf("a", "b"))
        assertTrue(runUntil { library.heard == listOf("a") && player.currentPosition > 500 })
        renderer.failNext = 1
        runToEnd()
        assertEquals("a", library.heard.first())
        assertEquals("b", library.heard.last())
        assertTrue("a" in forgottenCaches)
        assertNull(PlaybackStatus.skipped.value)
    }

    @Test
    fun brokenAudioOutputDoesNotSkipSongs() {
        play(listOf("a", "b"))
        assertTrue(runUntil { library.heard == listOf("a") })
        renderer.errorCode = PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED
        renderer.failNext = 3
        assertTrue(runUntil { renderer.failNext == 0 && player.playerError != null })
        assertEquals("a", player.currentMediaItem?.mediaId)
    }

    // ---- Acak ----

    @Test
    fun shufflePlaysEverySong() {
        val ids = ('a'..'h').map { it.toString() }
        repeat(4) { round ->
            play(ids, index = round * 2, shuffle = true)
            runToEnd()
            assertEquals(ids[round * 2], library.heard.first())
            assertEquals(ids, library.heard.sorted())
        }
    }

    @Test
    fun songsAddedWhileShufflingArePlayed() {
        play(listOf("a", "b", "c", "d"), index = 1, shuffle = true)
        assertTrue(runUntil { library.heard.size == 2 })
        player.addMediaItem(item(song("queued")))
        player.addMediaItem(player.currentMediaItemIndex + 1, item(song("next"), upNext = true))
        runToEnd()
        assertEquals("next", library.heard[2])
        assertEquals(setOf("a", "b", "c", "d", "queued", "next"), library.heard.toSet())
        assertEquals(6, library.heard.size)
    }

    // ---- Radio & acak pintar ----

    @Test
    fun smartShuffleReplacesTheOtherSearchResults() {
        library.personal = (1..12).map { song("h$it") }
        library.related = { id -> (1..5).map { song("rel-$id-$it") } }
        val search = (1..20).map { "s$it" }
        play(search, index = 4, fillers = true)
        assertTrue(runUntil { "s5" in library.heard })

        SmartShuffle.set(context, true)
        assertTrue(runUntil(5) { player.getMediaItemAt(0).mediaId == "s5" && player.mediaItemCount > 1 })
        val queue = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        assertEquals(11, queue.size)
        assertTrue(queue.drop(1).none { it in search })
        assertTrue(queue.count { it.startsWith("rel-s5-") } <= 2)
    }

    @Test
    fun smartShuffleKeepsPlaylists() {
        library.personal = (1..12).map { song("h$it") }
        play(listOf("a", "b", "c"))
        SmartShuffle.set(context, true)
        runUntil(1) { false }
        assertEquals(listOf("a", "b", "c"), (0 until 3).map { player.getMediaItemAt(it).mediaId })
        assertTrue(runUntil { library.heard.size >= 5 })
        assertEquals(listOf("a", "b", "c"), library.heard.take(3))
    }

    @Test
    fun smartShuffleUsesPopularSongsForNewUsers() {
        library.popular = (1..5).map { song("top$it") }
        library.related = { id -> (1..10).map { song("rel-$id-$it", artist = "Penyanyi Pencarian") } }
        SmartShuffle.set(context, true)
        play(listOf("s1"))
        assertTrue(runUntil(5) { player.mediaItemCount > 1 })
        val queue = (1 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        assertEquals(5, queue.count { it.startsWith("top") })
        assertTrue(queue.count { it.startsWith("rel-s1-") } <= 2)
    }

    @Test
    fun radioAddsRelatedSongsAtTheEndOfAShuffledQueue() {
        library.related = { id -> if (id.startsWith("r")) emptyList() else listOf(song("r1")) }
        play(listOf("a", "b", "c"), index = 1, shuffle = true)
        assertTrue(runUntil { library.heard.size == 4 })
        assertEquals("r1", library.heard.last())
        assertEquals(setOf("a", "b", "c", "r1"), library.heard.toSet())
    }

    // ---- Timer tidur "akhir lagu" ----

    @Test
    fun endOfSongTimerStopsAfterThisSongEvenWhenTheRadioAddsMore() {
        val sleep = SleepTimerEngine(player, scope, emptyFlow())
        sleep.start()
        try {
            library.related = { listOf(song("r1"), song("r2")) }
            play(listOf("a", "b"))
            SleepTimer.startEndOfSong()
            assertTrue(runUntil { !player.playWhenReady })
            runUntil(5) { false }
            assertEquals(listOf("a"), library.heard)
            assertEquals(SleepTimer.State.Done, SleepTimer.state.value)

            // Lagu terakhir di antrean, padahal radio menambahkan lagu sesudahnya.
            play(listOf("z"))
            SleepTimer.startEndOfSong()
            assertTrue(runUntil { !player.playWhenReady })
            runUntil(5) { false }
            assertEquals(listOf("z"), library.heard)

            player.play()
            assertTrue(runUntil { library.heard.size > 2 })
            assertEquals(SleepTimer.State.Off, SleepTimer.state.value)
        } finally {
            sleep.release()
        }
    }

    private companion object {
        const val STEP_MS = 50

        /** 6 detik hening, WAV mono 8 kHz 16-bit. Di bawah 2,5 detik ExoPlayer menunggu lagu berikutnya dulu. */
        val WAV: ByteArray = run {
            val samples = 8000 * 2 * 6
            ByteBuffer.allocate(44 + samples).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray()); putInt(36 + samples); put("WAVEfmt ".toByteArray()); putInt(16)
                putShort(1); putShort(1); putInt(8000); putInt(16000); putShort(2); putShort(16)
                put("data".toByteArray()); putInt(samples)
            }.array()
        }
    }
}
