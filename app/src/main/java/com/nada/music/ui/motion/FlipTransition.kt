package com.nada.music.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.abs

private const val ANGLE = 62f
private const val TRAVEL = 0.82f
private const val SHRINK = 0.3f

/**
 * Pergantian isi seperti deretan sampul 3D: yang lama berputar menjauh ke samping,
 * yang baru datang dari sisi seberang. [forward] menentukan arahnya. Isi dengan [id] yang sama
 * diperbarui di tempat, tanpa berputar.
 */
@Composable
fun <T : Any> FlipTransition(
    target: T,
    forward: Boolean,
    modifier: Modifier = Modifier,
    id: (T) -> Any = { it },
    content: @Composable (T) -> Unit,
) {
    var shown by remember { mutableStateOf(target) }
    var leaving by remember { mutableStateOf<T?>(null) }
    val progress = remember { Animatable(1f) }
    val direction = remember { mutableFloatStateOf(1f) }

    LaunchedEffect(target) {
        if (id(target) == id(shown)) {
            shown = target
            return@LaunchedEffect
        }
        direction.floatValue = if (forward) 1f else -1f
        progress.snapTo(0f)
        leaving = shown
        shown = target
        progress.animateTo(1f, Motion.Flip)
        leaving = null
    }

    Box(modifier) {
        // Satu perulangan dengan `key`: isi lama dipindah, bukan disusun ulang, jadi gambarnya tidak dimuat lagi.
        for (item in listOfNotNull(leaving, shown)) {
            key(id(item)) {
                Box(
                    Modifier.graphicsLayer {
                        val d = direction.floatValue
                        // 0 = di tempatnya, 1 = sudah jauh di samping.
                        val away = if (item == shown) progress.value - 1 else progress.value
                        val distance = abs(away)
                        rotationY = d * away * ANGLE
                        translationX = -d * away * TRAVEL * size.width
                        scaleX = 1 - SHRINK * distance
                        scaleY = 1 - SHRINK * distance
                        alpha = if (item == shown) ramp(0f, 0.45f, progress.value) else 1 - ramp(0.45f, 1f, progress.value)
                    },
                ) { content(item) }
            }
        }
    }
}
