package com.nada.music.ui.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset

private val Roll = spring<IntOffset>(dampingRatio = 0.72f, stiffness = 420f)

/** Angka yang tiap digitnya bergulir sendiri: ke atas saat bertambah, ke bawah saat berkurang. */
@Composable
fun RollingText(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    // Lebar semua digit sama, supaya angkanya tidak bergeser-geser.
    val digits = style.copy(fontFeatureSettings = "tnum")
    Row(modifier.clearAndSetSemantics { this.text = AnnotatedString(text) }) {
        text.forEachIndexed { index, char ->
            key(text.length - index) {
                AnimatedContent(
                    char,
                    transitionSpec = {
                        // 0 → 9 dihitung turun, 9 → 0 dihitung naik.
                        val up = (targetState - initialState).mod(10) <= 5
                        (slideInVertically(Roll) { if (up) it / 2 else -it / 2 } + fadeIn(tween(180))) togetherWith
                            (slideOutVertically(Roll) { if (up) -it / 2 else it / 2 } + fadeOut(tween(110))) using
                            SizeTransform(clip = false)
                    },
                    label = "digit",
                ) { Text(it.toString(), style = digits) }
            }
        }
    }
}
