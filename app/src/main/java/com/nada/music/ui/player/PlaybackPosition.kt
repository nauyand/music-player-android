package com.nada.music.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import com.nada.music.ui.LocalPlayer
import kotlinx.coroutines.delay

/** Posisi & durasi pemutaran dalam ms. */
@Immutable
data class PlaybackPosition(val position: Long = 0L, val duration: Long = 0L) {
    val fraction: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
}

/**
 * Posisi pemutaran, diperbarui tiap 200 ms.
 *
 * Yang dikembalikan sengaja [State], bukan nilainya: baca `.value` di composable sekecil mungkin
 * (atau saat menggambar), supaya layar lain tidak ikut disusun ulang 5× per detik.
 *
 * Selama tidak [active] (layarnya tertutup) posisinya tidak ditanyakan terus-menerus.
 */
@Composable
fun rememberPlaybackPosition(active: Boolean = true): State<PlaybackPosition> {
    val player = LocalPlayer.current
    return produceState(PlaybackPosition(), player, active) {
        value = PlaybackPosition(player.position, player.duration)
        while (active) {
            delay(200)
            value = PlaybackPosition(player.position, player.duration)
        }
    }
}
