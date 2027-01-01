package com.nada.music.ui.sleep

import android.animation.ValueAnimator
import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.nada.music.playback.SleepTimer
import com.nada.music.playback.canSenseMovement
import com.nada.music.ui.LocalPlayer
import com.nada.music.ui.glass.ArtworkColorsState
import com.nada.music.ui.glass.GlassDarkTheme
import com.nada.music.ui.glass.GlassPane
import com.nada.music.ui.glass.LiquidShape
import com.nada.music.ui.glass.glass
import com.nada.music.ui.glass.rememberGlassPainter
import com.nada.music.ui.motion.Motion
import com.nada.music.ui.motion.OutlineShape
import com.nada.music.ui.motion.RollingText
import com.nada.music.ui.motion.lerp
import com.nada.music.ui.motion.ramp
import com.nada.music.ui.motion.rememberPressBounce
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Date
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val STEP_MINUTES = 5
private val ControlsHeight = 224.dp
private const val FULL_TURN_MS = SleepTimer.MAX_MINUTES * 60_000f

private enum class SleepMode(val label: String) {
    Time("Waktu"), Still("HP diam"), Song("Akhir lagu")
}

/** Layar timer tidur: langit malam yang mekar dari tombol bulan di pemutar. */
@Composable
fun SleepScreen(sheet: SleepSheetState, colors: ArtworkColorsState) {
    if (!sheet.visible) return
    LaunchedEffect(sheet.isOpen) { sheet.settle() }
    LaunchedEffect(Unit) { SleepTimer.dismissDone() }
    if (sheet.isOpen) BackHandler { sheet.close() }

    val scene = remember { SleepScene() }
    val timer by SleepTimer.state.collectAsState()
    val running = timer is SleepTimer.State.Until || timer == SleepTimer.State.EndOfSong

    val context = LocalContext.current
    val modes = remember { SleepMode.entries.filter { it != SleepMode.Still || canSenseMovement(context) } }
    var mode by rememberSaveable {
        val started = SleepTimer.state.value
        val still = if (started is SleepTimer.State.Until) started.untilStill else SleepTimer.lastUntilStill
        mutableStateOf(
            when {
                started == SleepTimer.State.EndOfSong -> SleepMode.Song
                still && SleepMode.Still in modes -> SleepMode.Still
                else -> SleepMode.Time
            },
        )
    }
    var minutes by rememberSaveable { mutableIntStateOf(SleepTimer.lastMinutes) }
    var dragging by remember { mutableStateOf(false) }
    val remaining = rememberSleepRemaining(timer, active = sheet.isOpen)
    SceneMotion(scene, sheet, timer, mode, minutes, dragging, remaining)

    GlassDarkTheme(colors) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    clip = true
                    shape = OutlineShape(sheet.circle(size))
                }
                // Sentuhan tidak boleh tembus ke layar pemutar.
                .pointerInput(Unit) {},
        ) {
            val wide = maxWidth > maxHeight
            SleepSky(scene, sheet, colors)
            val dial = @Composable { modifier: Modifier ->
                Dial(
                    scene, sheet, modifier,
                    enabled = timer == SleepTimer.State.Off && mode != SleepMode.Song,
                    minutes = minutes,
                    onMinutes = { minutes = it },
                    onDragging = { dragging = it },
                ) { Readout(timer, mode, minutes, remaining) }
            }
            val controls = @Composable { modifier: Modifier ->
                Box(
                    modifier
                        // Tingginya tetap, supaya cincinnya tidak bergeser saat tombolnya berganti.
                        .height(ControlsHeight)
                        .onGloballyPositioned { scene.horizon = if (wide) it.boundsInRoot().bottom else it.boundsInRoot().top }
                        .enterWith(sheet, 90.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Controls(
                        timer, running, modes, mode, minutes,
                        onMode = { mode = it },
                        onMinutes = { minutes = it },
                        onStart = {
                            if (mode == SleepMode.Song) {
                                SleepTimer.startEndOfSong()
                            } else {
                                SleepTimer.rememberChoice(minutes, mode == SleepMode.Still)
                                SleepTimer.start(minutes, untilStill = mode == SleepMode.Still)
                            }
                        },
                        onClose = sheet::close,
                    )
                }
            }
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(
                    Modifier.enterWith(sheet, 0.dp).fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = sheet::close) { Icon(Icons.Rounded.Close, "Tutup") }
                    Text("Timer tidur", style = MaterialTheme.typography.titleSmall)
                }
                if (wide) {
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        dial(Modifier.weight(1f).fillMaxHeight())
                        controls(Modifier.weight(1f).padding(horizontal = 24.dp))
                    }
                } else {
                    dial(Modifier.weight(1f).fillMaxWidth())
                    controls(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 16.dp))
                }
            }
        }
    }
}

/** Lingkaran yang membesar dari tombolnya sampai menutupi layar. */
private fun SleepSheetState.circle(screen: Size): Outline {
    val far = hypot(maxOf(origin.x, screen.width - origin.x), maxOf(origin.y, screen.height - origin.y))
    val radius = (far * progress).coerceAtLeast(0f)
    return if (progress >= 1f) Outline.Rectangle(Rect(Offset.Zero, screen))
    else Outline.Rounded(RoundRect(Rect(origin, radius), CornerRadius(radius)))
}

private fun Modifier.enterWith(sheet: SleepSheetState, rise: Dp) = graphicsLayer {
    alpha = ramp(0.45f, 0.95f, sheet.progress)
    translationY = (1 - sheet.progress) * rise.toPx()
}

/** Menggerakkan [scene] mengikuti timer dan pilihan di layar. */
@Composable
private fun SceneMotion(
    scene: SleepScene,
    sheet: SleepSheetState,
    timer: SleepTimer.State,
    mode: SleepMode,
    minutes: Int,
    dragging: Boolean,
    remaining: LongState,
) {
    val player = LocalPlayer.current
    val done = timer == SleepTimer.State.Done
    val until = timer as? SleepTimer.State.Until
    val running = until != null || timer == SleepTimer.State.EndOfSong

    LaunchedEffect(timer, mode, minutes, dragging) {
        if (dragging) return@LaunchedEffect
        // Bulannya tiba dulu di puncak cincin, baru meluncur.
        snapshotFlow { sheet.progress > 0.93f }.first { it }
        snapshotFlow {
            when {
                done -> 0f
                until != null -> remaining.longValue / FULL_TURN_MS
                running || mode == SleepMode.Song -> remaining.longValue / player.duration.coerceAtLeast(1L).toFloat()
                else -> minutes * 60_000 / FULL_TURN_MS
            }.coerceIn(0f, 1f)
        }.collectLatest { target ->
            if (abs(target - scene.turn.value) < 0.002f) scene.turn.snapTo(target)
            else scene.turn.animateTo(target, Motion.Glide)
        }
    }
    LaunchedEffect(running, done) {
        scene.dim.animateTo(if (done) 0.86f else if (running) 0.5f else 0f, tween(if (done) 4200 else 1600))
    }
    LaunchedEffect(done) {
        if (done) scene.set.animateTo(1f, tween(3200)) else scene.set.animateTo(0f, tween(500))
    }
    // Cincin cahaya saat dimulai, dan saat hitungannya diulang karena HP bergerak.
    val started = remember { arrayOf(until?.endsAt ?: if (running) 0L else null) }
    LaunchedEffect(until?.endsAt, running) {
        val now = until?.endsAt ?: if (running) 0L else null
        if (now == started[0]) return@LaunchedEffect
        started[0] = now
        if (now == null) return@LaunchedEffect
        scene.pulse.snapTo(0f)
        scene.pulse.animateTo(1f, tween(1300, easing = LinearOutSlowInEasing))
    }
    LaunchedEffect(until) {
        if (until == null) return@LaunchedEffect
        var last = -1
        snapshotFlow { minutesLeft(remaining.longValue) }.collectLatest { left ->
            val fell = last == left + 1
            last = left
            if (!fell || left >= STARS) return@collectLatest
            scene.fallingStar = left
            scene.fall.snapTo(0f)
            scene.fall.animateTo(1f, tween(1400, easing = LinearEasing))
        }
    }

    // Kedip bintang cukup ±30 kali per detik, supaya HP yang dibiarkan semalaman tidak boros baterai.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        if (!ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = withFrameNanos { it }
            while (true) {
                delay(25)
                withFrameNanos {
                    scene.time.floatValue += (it - last) / 1e9f
                    last = it
                }
            }
        }
    }
}

/** Cincin yang bulannya bisa digeser, dengan angka di tengahnya. */
@Composable
private fun Dial(
    scene: SleepScene,
    sheet: SleepSheetState,
    modifier: Modifier,
    enabled: Boolean,
    minutes: Int,
    onMinutes: (Int) -> Unit,
    onDragging: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val current by rememberUpdatedState(minutes)
    val choose by rememberUpdatedState { value: Int ->
        if (value != current) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onMinutes(value)
        }
    }
    Box(modifier.padding(horizontal = 24.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .sizeIn(maxWidth = 400.dp, maxHeight = 400.dp)
                .aspectRatio(1f)
                .onGloballyPositioned { scene.dial = it.boundsInRoot() }
                .semantics {
                    if (!enabled) return@semantics
                    contentDescription = "Lama timer dalam menit"
                    val range = STEP_MINUTES.toFloat()..SleepTimer.MAX_MINUTES.toFloat()
                    progressBarRangeInfo =
                        ProgressBarRangeInfo(minutes.toFloat(), range, SleepTimer.MAX_MINUTES / STEP_MINUTES - 2)
                    setProgress {
                        choose(snapMinutes(it / SleepTimer.MAX_MINUTES))
                        true
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val ring = size.width / 2f - RingInset.toPx()
                        if (abs((down.position - center).getDistance() - ring) > 34.dp.toPx()) return@awaitEachGesture
                        down.consume()
                        onDragging(true)
                        var finger = turnOf(down.position - center)
                        // Menyentuh bulannya: ikuti dari tempatnya. Menyentuh bagian lain: bulan datang ke jari.
                        val moon = turnOffset(scene.turn.value, ring) + center
                        var turn = if ((down.position - moon).getDistance() < 44.dp.toPx()) scene.turn.value else finger
                        fun follow() {
                            val shown = turn.coerceIn(STEP_MINUTES.toFloat() / SleepTimer.MAX_MINUTES, 1f)
                            scope.launch { scene.turn.snapTo(shown) }
                            choose(snapMinutes(shown))
                        }
                        follow()
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            val next = turnOf(change.position - center)
                            var moved = next - finger
                            if (moved > 0.5f) moved -= 1f else if (moved < -0.5f) moved += 1f
                            finger = next
                            turn = (turn + moved).coerceIn(-0.2f, 1.2f)
                            follow()
                        }
                        onDragging(false)
                    }
                }
                .enterWith(sheet, 24.dp),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

private fun turnOf(offset: Offset): Float {
    val turn = atan2(offset.x, -offset.y) / (2 * PI.toFloat())
    return if (turn < 0) turn + 1 else turn
}

private fun snapMinutes(turn: Float): Int =
    ((turn * SleepTimer.MAX_MINUTES / STEP_MINUTES).roundToInt() * STEP_MINUTES)
        .coerceIn(STEP_MINUTES, SleepTimer.MAX_MINUTES)

/** Angka dan keterangan di tengah cincin. */
@Composable
private fun Readout(timer: SleepTimer.State, mode: SleepMode, minutes: Int, remaining: LongState) {
    AnimatedContent(
        timer == SleepTimer.State.Done,
        transitionSpec = {
            (fadeIn(tween(900, delayMillis = 500)) + scaleIn(tween(900, 500), initialScale = 0.92f)) togetherWith
                fadeOut(tween(500)) using SizeTransform(clip = false)
        },
        contentAlignment = Alignment.Center,
        label = "readout",
    ) { done ->
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (done) {
                Text("Selamat tidur", fontSize = 32.sp, fontWeight = FontWeight.Light, color = Moonlight)
                Spacer(Modifier.height(6.dp))
                Caption("Musik sudah berhenti")
                return@Column
            }
            val until = timer as? SleepTimer.State.Until
            val running = until != null || timer == SleepTimer.State.EndOfSong
            val clock = running || mode == SleepMode.Song
            val number by remember(clock, minutes) {
                derivedStateOf { if (clock) formatCountdown(remaining.longValue) else minutes.toString() }
            }
            val style = MaterialTheme.typography.displayLarge.copy(
                fontSize = when {
                    !clock -> 76.sp
                    number.length <= 5 -> 60.sp
                    else -> 44.sp
                },
                fontWeight = FontWeight.Light,
            )
            RollingText(number, style)
            Caption(
                when {
                    !running && mode == SleepMode.Time -> "menit"
                    !running && mode == SleepMode.Still -> "menit HP diam"
                    until == null -> "sampai lagu ini selesai"
                    until.untilStill -> "kalau HP tetap diam"
                    else -> "lalu musik berhenti"
                },
            )
            if (until != null && !until.untilStill || !running && mode == SleepMode.Time) {
                StopTime { if (until != null) remaining.longValue else minutes * 60_000L }
            }
        }
    }
}

@Composable
private fun Caption(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
)

/** "Berhenti 23.40", dengan format jam sesuai pengaturan HP. */
@Composable
private fun StopTime(inMs: () -> Long) {
    val format = DateFormat.getTimeFormat(LocalContext.current)
    val length by rememberUpdatedState(inMs)
    val text by remember { derivedStateOf { "Berhenti " + format.format(Date(System.currentTimeMillis() + length())) } }
    Spacer(Modifier.height(8.dp))
    Text(text, style = MaterialTheme.typography.labelLarge, color = Moonlight)
}

internal fun formatCountdown(ms: Long): String {
    val seconds = (ms + 999) / 1000
    val h = seconds / 3600
    val m = seconds / 60 % 60
    val s = (seconds % 60).toString().padStart(2, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$s" else "$m:$s"
}

@Composable
private fun Controls(
    timer: SleepTimer.State,
    running: Boolean,
    modes: List<SleepMode>,
    mode: SleepMode,
    minutes: Int,
    onMode: (SleepMode) -> Unit,
    onMinutes: (Int) -> Unit,
    onStart: () -> Unit,
    onClose: () -> Unit,
) {
    val player = LocalPlayer.current
    AnimatedContent(
        if (timer == SleepTimer.State.Done) 2 else if (running) 1 else 0,
        transitionSpec = {
            (fadeIn(tween(260, 90)) + scaleIn(Motion.Settle, initialScale = 0.94f)) togetherWith fadeOut(tween(120)) using
                SizeTransform(clip = false) { _, _ -> tween(1) }
        },
        contentAlignment = Alignment.BottomCenter,
        label = "controls",
    ) { shown ->
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            when (shown) {
                0 -> {
                    Hint(mode)
                    SlidingChoice(modes, mode, { it.label }, onMode)
                    Spacer(Modifier.height(12.dp))
                    PresetRow(enabled = mode != SleepMode.Song, minutes, onMinutes)
                    Spacer(Modifier.height(12.dp))
                    BigButton("Mulai", filled = true, Modifier.fillMaxWidth(), onStart)
                }
                1 -> {
                    val until = timer as? SleepTimer.State.Until
                    Caption(
                        when {
                            until == null -> "Musik berhenti setelah lagu ini."
                            until.untilStill -> "Masih bangun? Gerakkan HP, hitungannya mulai lagi."
                            else -> "Di menit terakhir musik mengecil pelan-pelan."
                        },
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (until != null && !until.untilStill) {
                            BigButton("+5 menit", filled = false, Modifier.weight(1f)) { SleepTimer.extend(5) }
                        }
                        BigButton("Matikan timer", filled = false, Modifier.weight(1f), SleepTimer::cancel)
                    }
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BigButton("Putar lagi", filled = false, Modifier.weight(1f), player::play)
                    BigButton("Tutup", filled = false, Modifier.weight(1f), onClose)
                }
            }
        }
    }
}

@Composable
private fun Hint(mode: SleepMode) {
    Box(Modifier.height(44.dp), contentAlignment = Alignment.Center) {
        Caption(
            when (mode) {
                SleepMode.Time -> "Satu bintang untuk tiap menit."
                SleepMode.Still -> "Musik berhenti setelah HP tidak bergerak selama ini."
                SleepMode.Song -> "Musik berhenti setelah lagu ini."
            },
        )
    }
}

/** Pilihan dalam satu kaca; penandanya meluncur ke pilihan yang diketuk. */
@Composable
private fun <T> SlidingChoice(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    val painter = rememberGlassPainter()
    val place by animateFloatAsState(options.indexOf(selected).toFloat(), Motion.Morph, label = "choice")
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .glass(radius = 24.dp, tint = 0.08f)
            .drawBehind {
                val inset = 4.dp.toPx()
                val slot = (size.width - 2 * inset) / options.size
                val rect = Rect(Offset(inset + slot * place, inset), Size(slot, size.height - 2 * inset))
                with(painter) { drawLight(GlassPane(rect, 20.dp.toPx()), tint = 0.2f) }
            }
            .padding(4.dp),
    ) {
        for (option in options) {
            val on = option == selected
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .selectable(on, remember { MutableInteractionSource() }, indication = null, role = Role.RadioButton) {
                        onSelect(option)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PresetRow(enabled: Boolean, minutes: Int, onMinutes: (Int) -> Unit) {
    val shown by animateFloatAsState(if (enabled) 1f else 0.25f, label = "presets")
    Row(
        Modifier.fillMaxWidth().graphicsLayer { alpha = shown },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (preset in listOf(15, 30, 40, 60, 90)) {
            val on = enabled && preset == minutes
            val bounce = rememberPressBounce()
            Box(
                Modifier
                    .weight(1f)
                    .height(48.dp)
                    .graphicsLayer {
                        val scale = 1 + 0.05f * bounce.value
                        scaleX = scale
                        scaleY = scale
                    }
                    .padding(vertical = 4.dp)
                    .glass(radius = 20.dp, tint = if (on) 0.26f else 0.06f)
                    .selectable(
                        on, remember { MutableInteractionSource() }, indication = null, enabled = enabled,
                        role = Role.RadioButton,
                    ) {
                        bounce.kick()
                        onMinutes(preset)
                    }
                    .semantics { contentDescription = "$preset menit" },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "$preset",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (on) Moonlight else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BigButton(label: String, filled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val bounce = rememberPressBounce()
    Box(
        modifier
            .height(56.dp)
            .graphicsLayer {
                val scale = 1 + 0.025f * bounce.value
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (filled) Modifier.clip(remember { LiquidShape(28.dp) }).background(Moonlight)
                else Modifier.glass(radius = 28.dp, tint = 0.12f),
            )
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                bounce.kick()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleMedium,
            color = if (filled) Color(0xFF1B1533) else Color.White,
            maxLines = 1,
        )
    }
}
