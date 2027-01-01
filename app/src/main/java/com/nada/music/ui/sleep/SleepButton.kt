package com.nada.music.ui.sleep

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.nada.music.playback.SleepTimer
import com.nada.music.ui.LocalPlayer
import com.nada.music.ui.glass.glass
import com.nada.music.ui.motion.rememberPressBounce
import kotlinx.coroutines.delay

/** Sisa waktu dalam milidetik, diperbarui tepat tiap pergantian detik. Untuk "akhir lagu": sisa lagunya. */
@Composable
internal fun rememberSleepRemaining(timer: SleepTimer.State, active: Boolean): LongState {
    val player = LocalPlayer.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val remaining = remember { mutableLongStateOf((timer as? SleepTimer.State.Until)?.remainingMs ?: 0L) }
    LaunchedEffect(timer, active, lifecycle) {
        if (!active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = if (timer is SleepTimer.State.Until) timer.remainingMs
                else (player.duration - player.position).coerceAtLeast(0L)
                remaining.longValue = now
                delay(now % 1000 + 10)
            }
        }
    }
    return remaining
}

internal fun minutesLeft(ms: Long): Int = ((ms + 59_999) / 60_000).toInt()

/** Bulan sabit di bilah atas pemutar. Melebar dan menampilkan sisa waktu selama timer berjalan. */
@Composable
fun SleepButton(sheet: SleepSheetState) {
    val timer by SleepTimer.state.collectAsState()
    val running = timer is SleepTimer.State.Until || timer == SleepTimer.State.EndOfSong
    val remaining = rememberSleepRemaining(timer, active = running)
    val label by remember(timer) {
        derivedStateOf {
            if (timer is SleepTimer.State.Until) "${minutesLeft(remaining.longValue)} mnt" else "Akhir lagu"
        }
    }
    val bounce = rememberPressBounce()
    val moon = remember { MoonPainter() }
    val shift = with(LocalDensity.current) { MoonIconShift * MoonIconRadius.toPx() }
    Row(
        Modifier
            .minimumInteractiveComponentSize()
            .graphicsLayer {
                val scale = 1 + 0.05f * bounce.value
                scaleX = scale
                scaleY = scale
            }
            .height(34.dp)
            .then(if (running) Modifier.glass(radius = 17.dp, tint = 0.14f) else Modifier)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                bounce.kick()
                sheet.open()
            }
            .semantics(mergeDescendants = true) {
                contentDescription = "Timer tidur"
                stateDescription = if (running) label else "Mati"
            }
            .padding(horizontal = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(24.dp).onGloballyPositioned { sheet.origin = it.boundsInRoot().center + shift }) {
            with(moon) { drawIcon(if (running) Moonlight else Color.White) }
        }
        AnimatedVisibility(running) {
            Text(label, Modifier.padding(start = 4.dp, end = 6.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}
