package com.nada.music.ui.motion

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

// Dua keping dalam kotak 24×24: batang jeda (x, y) lalu belahan segitiga putar (x, y).
private val Pieces = arrayOf(
    floatArrayOf(6f, 5f, 8f, 5f, 10f, 5f, 13.6f, 8.4f, 10f, 19f, 13.6f, 15.6f, 6f, 19f, 8f, 19f),
    floatArrayOf(14f, 5f, 13.4f, 8.3f, 18f, 5f, 19f, 12f, 18f, 19f, 19f, 12f, 14f, 19f, 13.4f, 15.7f),
)

/** Ikon jeda yang berubah bentuk menjadi segitiga putar, bukan sekadar berganti gambar. */
@Composable
fun PlayPauseIcon(playing: Boolean, tint: Color, modifier: Modifier = Modifier) {
    val morph by animateFloatAsState(if (playing) 0f else 1f, Motion.Morph, label = "playPause")
    val path = remember { Path() }
    val label = if (playing) "Jeda" else "Putar"
    Canvas(modifier.semantics { contentDescription = label }) {
        val scale = size.minDimension / 24f
        path.reset()
        for (p in Pieces) {
            for (i in 0 until 4) {
                val x = lerp(p[i * 4], p[i * 4 + 2], morph) * scale
                val y = lerp(p[i * 4 + 1], p[i * 4 + 3], morph) * scale
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
        }
        drawPath(path, tint)
    }
}
