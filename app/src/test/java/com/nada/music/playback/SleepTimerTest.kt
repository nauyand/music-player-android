package com.nada.music.playback

import android.app.Application
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.test.utils.FakeRenderer
import com.nada.music.audio.AppVolume
import com.nada.music.playback.SleepTimer.State
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, manifest = Config.NONE)
class SleepTimerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val movements = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    private lateinit var player: ExoPlayer
    private lateinit var engine: SleepTimerEngine

    @Before
    fun setUp() {
        player = ExoPlayer.Builder(
            RuntimeEnvironment.getApplication(),
            { _, _, _, _, _ -> arrayOf<Renderer>(FakeRenderer(C.TRACK_TYPE_AUDIO)) },
        ).setClock(Clock.DEFAULT).build()
        engine = SleepTimerEngine(player, scope, movements)
        engine.start()
        player.setMediaSources(List(3) { SilenceMediaSource(3_600_000_000L) })
        player.prepare()
        player.play()
        pass(seconds = 1)
    }

    @After
    fun tearDown() {
        engine.release()
        scope.cancel()
        player.release()
    }

    private fun pass(minutes: Int = 0, seconds: Int = 0) = repeat((minutes * 60 + seconds) * 2) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(500))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private val left get() = ((SleepTimer.state.value as State.Until).remainingMs + 500) / 1000

    @Test
    fun musicFadesDuringTheLastMinuteAndThenStops() {
        SleepTimer.start(40)
        pass(minutes = 38, seconds = 55)
        assertEquals(1f, AppVolume.sleepFade, 0f)
        pass(seconds = 35)
        assertEquals(0.25f, AppVolume.sleepFade, 0.03f)
        assertTrue(player.playWhenReady)
        pass(seconds = 32)
        assertFalse(player.playWhenReady)
        assertEquals(State.Done, SleepTimer.state.value)
        // Volume normal lagi untuk lagu berikutnya.
        assertEquals(1f, AppVolume.sleepFade, 0f)

        player.play()
        pass(minutes = 5)
        assertTrue(player.playWhenReady)
        assertEquals(State.Off, SleepTimer.state.value)
    }

    @Test
    fun cancellingDuringTheFadeBringsTheMusicBackGently() {
        SleepTimer.start(10)
        pass(minutes = 9, seconds = 45)
        assertTrue(AppVolume.sleepFade < 0.1f)
        SleepTimer.cancel()
        pass(seconds = 1)
        assertTrue("langsung penuh", AppVolume.sleepFade in 0.1f..0.99f)
        pass(seconds = 30)
        assertEquals(1f, AppVolume.sleepFade, 0f)
        assertTrue(player.playWhenReady)
    }

    @Test
    fun movingThePhoneRestartsTheStillnessCountdown() {
        SleepTimer.start(20, untilStill = true)
        repeat(3) {
            pass(minutes = 19, seconds = 20)
            assertTrue("belum mengecil", AppVolume.sleepFade < 0.5f)
            movements.tryEmit(Unit)
            pass(seconds = 20)
            assertEquals(20 * 60 - 20.0, left.toDouble(), 1.0)
            assertEquals(1f, AppVolume.sleepFade, 0f)
        }
        assertTrue(player.playWhenReady)
        pass(minutes = 20)
        assertFalse(player.playWhenReady)
        assertEquals(State.Done, SleepTimer.state.value)
    }

    @Test
    fun movingThePhoneDoesNotChangeAPlainTimer() {
        SleepTimer.start(20)
        pass(minutes = 10)
        movements.tryEmit(Unit)
        SleepTimer.moved()
        pass(minutes = 10, seconds = 2)
        assertFalse(player.playWhenReady)
    }

    @Test
    fun aTimerThatRanOutWhilePausedDoesNotStopTheNextSong() {
        SleepTimer.start(5)
        pass(minutes = 1)
        player.pause()
        pass(minutes = 20)
        assertEquals(State.Off, SleepTimer.state.value)
        player.play()
        pass(minutes = 2)
        assertTrue(player.playWhenReady)
        assertEquals(1f, AppVolume.sleepFade, 0f)
    }

    @Test
    fun extendingKeepsTheMusicGoing() {
        SleepTimer.start(5)
        pass(minutes = 4, seconds = 50)
        SleepTimer.extend(5)
        pass(seconds = 30)
        assertEquals(1f, AppVolume.sleepFade, 0f)
        assertEquals(4 * 60 + 40.0, left.toDouble(), 1.0)
    }
}
