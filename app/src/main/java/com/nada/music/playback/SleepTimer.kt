package com.nada.music.playback

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.nada.music.audio.AppVolume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Timer tidur. Satu untuk seluruh aplikasi: layar timer dan perintah suara Jarvis mengatur timer yang sama. */
object SleepTimer {
    /** Batas di layar timer; lewat Jarvis boleh sampai [LONGEST_MINUTES]. */
    const val MAX_MINUTES = 120
    private const val LONGEST_MINUTES = 240
    private const val KEY_MINUTES = "minutes"
    private const val KEY_STILL = "untilStill"

    sealed interface State {
        data object Off : State

        /**
         * Berhenti saat [SystemClock.elapsedRealtime] mencapai [endsAt]. Kalau [untilStill], hitungannya
         * diulang dari [totalMs] tiap kali HP bergerak: musik berhenti setelah HP diam selama itu.
         */
        data class Until(val endsAt: Long, val totalMs: Long, val untilStill: Boolean = false) : State {
            val remainingMs: Long get() = (endsAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        }

        data object EndOfSong : State

        /** Musik baru saja dihentikan oleh timer. */
        data object Done : State
    }

    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = _state.asStateFlow()

    val isRunning: Boolean get() = _state.value is State.Until || _state.value == State.EndOfSong

    private var prefs: SharedPreferences? = null

    /** Pilihan terakhir di layar timer. */
    var lastMinutes = 30
        private set
    var lastUntilStill = false
        private set

    fun load(context: Context) {
        prefs = context.getSharedPreferences("sleep", Context.MODE_PRIVATE).also {
            lastMinutes = it.getInt(KEY_MINUTES, 30).coerceIn(1, MAX_MINUTES)
            lastUntilStill = it.getBoolean(KEY_STILL, false)
        }
    }

    fun rememberChoice(minutes: Int, untilStill: Boolean) {
        lastMinutes = minutes.coerceIn(1, MAX_MINUTES)
        lastUntilStill = untilStill
        prefs?.edit()?.putInt(KEY_MINUTES, lastMinutes)?.putBoolean(KEY_STILL, untilStill)?.apply()
    }

    fun start(minutes: Int, untilStill: Boolean = false) {
        val ms = minutes.coerceIn(1, LONGEST_MINUTES) * 60_000L
        _state.value = State.Until(SystemClock.elapsedRealtime() + ms, ms, untilStill)
    }

    fun startEndOfSong() {
        _state.value = State.EndOfSong
    }

    fun extend(minutes: Int) {
        val until = _state.value as? State.Until ?: return
        val remaining = (until.remainingMs + minutes * 60_000L).coerceAtMost(LONGEST_MINUTES * 60_000L)
        _state.value = until.copy(
            endsAt = SystemClock.elapsedRealtime() + remaining,
            totalMs = maxOf(until.totalMs, remaining),
        )
    }

    /** HP bergerak atau disentuh: orangnya masih bangun, jadi hitungan mode "HP diam" diulang. */
    fun moved() {
        val until = _state.value as? State.Until ?: return
        if (!until.untilStill || until.totalMs - until.remainingMs < MOVE_GAP_MS) return
        _state.value = until.copy(endsAt = SystemClock.elapsedRealtime() + until.totalMs)
    }

    fun cancel() {
        _state.value = State.Off
    }

    internal fun finish() {
        _state.value = State.Done
    }

    /** Menutup pesan "Selamat tidur" tanpa menyentuh timer yang sedang berjalan. */
    fun dismissDone() {
        _state.compareAndSet(State.Done, State.Off)
    }

    /** Gerakan beruntun cukup mengulang hitungan sekali tiap sekian. */
    private const val MOVE_GAP_MS = 2_000L
}

/**
 * Menjalankan [SleepTimer] pada [player]: mengecilkan musik pelan-pelan, lalu menjedanya.
 * [movements] mengirim kejadian tiap kali HP bergerak; hanya dikumpulkan selama dibutuhkan.
 */
@UnstableApi
class SleepTimerEngine(
    private val player: ExoPlayer,
    private val scope: CoroutineScope,
    private val movements: Flow<Unit>,
) : Player.Listener {

    /** Keinginan pengguna, bukan `isPlaying`: lagu yang sedang memuat tetap harus dihentikan. */
    private val wantsToPlay = MutableStateFlow(player.playWhenReady)

    fun start() {
        player.addListener(this)
        scope.launch {
            SleepTimer.state.collect { player.pauseAtEndOfMediaItems = it == SleepTimer.State.EndOfSong }
        }
        scope.launch {
            combine(SleepTimer.state, wantsToPlay) { state, playing ->
                playing && state is SleepTimer.State.Until && state.untilStill
            }.distinctUntilChanged().collectLatest { watching ->
                if (watching) movements.collect { SleepTimer.moved() }
            }
        }
        scope.launch {
            combine(SleepTimer.state, wantsToPlay, ::Pair).collectLatest { (state, playing) ->
                when (state) {
                    is SleepTimer.State.Until -> countDown(state, playing)
                    SleepTimer.State.Done -> {
                        // Tunggu sampai benar-benar diam, supaya volumenya tidak terdengar naik lagi.
                        delay(SETTLE_MS)
                        AppVolume.sleepFade = 1f
                    }
                    else -> restoreVolume(playing)
                }
            }
        }
    }

    private suspend fun countDown(until: SleepTimer.State.Until, playing: Boolean) {
        // Habis selama musiknya dijeda: lagu yang baru dilanjutkan tidak boleh langsung mati lagi.
        if (until.remainingMs <= 0 || !playing) {
            delay(until.remainingMs)
            SleepTimer.cancel()
            return
        }
        val fade = minOf(FADE_MS, until.totalMs / 4)
        if (until.remainingMs > fade) {
            restoreVolume(playing = true)
            delay(until.remainingMs - fade)
        }
        while (until.remainingMs > 0) {
            val left = (until.remainingMs.toFloat() / fade).coerceIn(0f, 1f)
            // Kuadrat: telinga mendengar keras-pelan secara logaritmik.
            AppVolume.sleepFade = left * left
            delay(FADE_STEP_MS)
        }
        player.pause()
        SleepTimer.finish()
    }

    /** Dibatalkan atau ditambah di tengah pengecilan: naik lagi pelan-pelan, jangan mengagetkan. */
    private suspend fun restoreVolume(playing: Boolean) {
        while (playing && AppVolume.sleepFade < 1f) {
            AppVolume.sleepFade += 0.04f
            delay(FADE_STEP_MS / 2)
        }
        AppVolume.sleepFade = 1f
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
            SleepTimer.state.value == SleepTimer.State.EndOfSong
        ) {
            SleepTimer.finish()
        }
        if (playWhenReady) SleepTimer.dismissDone()
        wantsToPlay.value = playWhenReady
    }

    /** Ganti lagu dari headset atau layar kunci juga berarti masih bangun. */
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) SleepTimer.moved()
    }

    /** Dipanggil saat service ditutup: tidak ada lagi yang menjalankan timernya. */
    fun release() {
        SleepTimer.cancel()
        AppVolume.sleepFade = 1f
    }

    private companion object {
        const val FADE_MS = 60_000L
        const val FADE_STEP_MS = 100L
        const val SETTLE_MS = 400L
    }
}
