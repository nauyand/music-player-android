package com.nada.music.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import com.nada.music.ui.motion.lerp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

private const val BARS = 61

/**
 * Garis waktu berupa deretan batang. Batang di sekitar posisi lagu ikut berdenyut bersama bass.
 * Tinggi dasarnya pola tetap per lagu ([seed]), bukan bentuk gelombang asli lagunya.
 */
@Composable
fun BeatSeekBar(
    fraction: () -> Float,
    beat: () -> Float,
    playing: Boolean,
    enabled: Boolean,
    seed: Int,
    onScrub: (Float) -> Unit,
    onScrubEnd: () -> Unit,
    onScrubCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val color = MaterialTheme.colorScheme.primary
    val wave by animateFloatAsState(if (playing) 1f else 0f, label = "wave")
    val heights = remember(seed) {
        val phase = (seed and 0xFFFF) / 1000f
        FloatArray(BARS) { 0.35f + 0.65f * abs(sin(it * 1.7f + phase) * cos(it * 0.61f + phase)) }
    }
    val played = remember { ArrayList<Offset>(BARS * 2) }
    val rest = remember { ArrayList<Offset>(BARS * 2) }
    val scrub by rememberUpdatedState(onScrub)
    val end by rememberUpdatedState(onScrubEnd)
    val cancel by rememberUpdatedState(onScrubCancel)

    Canvas(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .progressSemantics(fraction())
            .semantics {
                contentDescription = "Posisi lagu"
                if (enabled) {
                    setProgress { target ->
                        scrub(target.coerceIn(0f, 1f))
                        end()
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    fun at(x: Float) = scrub((x / size.width).coerceIn(0f, 1f))
                    val down = awaitFirstDown()
                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                        change.consume()
                        at(change.position.x)
                    }
                    if (drag != null) {
                        val finished = horizontalDrag(drag.id) {
                            it.consume()
                            at(it.position.x)
                        }
                        if (finished) end() else cancel()
                    } else if (currentEvent.changes.all { !it.pressed && !it.isConsumed }) {
                        at(down.position.x)
                        end()
                    }
                }
            },
    ) {
        val f = fraction()
        val b = beat()
        played.clear()
        rest.clear()
        val stroke = 3.2.dp.toPx()
        for (i in 0 until BARS) {
            val u = i / (BARS - 1f)
            val near = (u - f) * 7
            val live = 1 + 0.55f * b * exp(-near * near)
            val h = (3.dp + 20.dp * heights[i]).toPx() * lerp(0.45f, live, wave)
            val x = stroke / 2 + (size.width - stroke) * u
            val target = if (u <= f) played else rest
            target += Offset(x, center.y - h / 2)
            target += Offset(x, center.y + h / 2)
        }
        drawPoints(rest, PointMode.Lines, Color.White.copy(alpha = 0.26f), stroke, StrokeCap.Round)
        drawPoints(played, PointMode.Lines, color, stroke, StrokeCap.Round)
    }
}
