package com.nada.music.ui.player

import android.animation.ValueAnimator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.nada.music.audio.BeatMeter

/**
 * Denyut bass lagu yang sedang terdengar, 0..1, diperbarui tiap frame selama [active].
 * Bacalah saat menggambar saja. Berhenti total kalau dijeda, layar tidak terlihat, atau animasi HP
 * dimatikan.
 */
@Composable
fun rememberBeat(active: Boolean, playing: Boolean): FloatState {
    val beat = remember { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(active, playing, lifecycle) {
        if (!active || !ValueAnimator.areAnimatorsEnabled()) {
            beat.floatValue = 0f
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            BeatMeter.playback.enabled = true
            try {
                while (playing || beat.floatValue > 0f) withFrameNanos {
                    // Di bawah 0,02 tidak terlihat: dibulatkan supaya layar tidak digambar sia-sia.
                    beat.floatValue = BeatMeter.playback.current().let { if (it < 0.02f) 0f else it }
                }
            } finally {
                BeatMeter.playback.enabled = false
            }
        }
    }
    return beat
}
