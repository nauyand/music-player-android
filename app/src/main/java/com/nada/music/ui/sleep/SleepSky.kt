package com.nada.music.ui.sleep

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nada.music.playback.SleepTimer
import com.nada.music.ui.glass.ArtworkColorsState
import com.nada.music.ui.glass.GlassLightAngle
import com.nada.music.ui.motion.lerp
import com.nada.music.ui.motion.ramp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

internal val Moonlight = Color(0xFFFFF1D0)

/** Satu bintang untuk tiap menit. */
internal const val STARS = SleepTimer.MAX_MINUTES

/** Jarak tengah cincin dari tepi kotak dial. */
internal val RingInset = 30.dp
private val GrooveWidth = 36.dp

/** Semua yang bergerak di layar timer. Dibaca saat menggambar saja. */
@Stable
internal class SleepScene {
    /** Letak bulan di cincin: 0 = atas, 1 = satu putaran penuh searah jarum jam. */
    val turn = Animatable(0f)

    /** Langit meredup selama timer berjalan. */
    val dim = Animatable(0f)

    /** Cincin cahaya saat timer dimulai; 1 = tidak terlihat. */
    val pulse = Animatable(1f)

    /** Bulan terbenam di balik bukit setelah musik berhenti. */
    val set = Animatable(0f)

    /** Bintang yang baru padam, jatuh; 1 = tidak terlihat. */
    val fall = Animatable(1f)
    var fallingStar by mutableIntStateOf(0)

    /** Detik berjalan, untuk kedip bintang. */
    val time = mutableFloatStateOf(0f)

    /** Kotak dial dalam koordinat layar. */
    var dial by mutableStateOf(Rect.Zero)

    /** Tinggi cakrawala dari atas layar, tepat di atas tombol-tombolnya. 0 = belum diketahui. */
    var horizon by mutableFloatStateOf(0f)
}

internal fun turnOffset(turn: Float, radius: Float): Offset {
    val angle = turn * 2 * PI.toFloat()
    return Offset(sin(angle) * radius, -cos(angle) * radius)
}

@Composable
internal fun SleepSky(scene: SleepScene, sheet: SleepSheetState, colors: ArtworkColorsState) {
    val stars = remember { StarField() }
    val hills = remember { Hills() }
    val moon = remember { MoonPainter() }
    Box(Modifier.fillMaxSize()) {
        // Tiap lapis punya graphicsLayer sendiri: kedip bintang tidak ikut menggambar ulang cincinnya.
        Canvas(Modifier.fillMaxSize().graphicsLayer()) { drawSky(scene, colors) }
        Canvas(Modifier.fillMaxSize().graphicsLayer()) {
            stars.prepare(size, scene, this)
            with(stars) { drawStars(scene, sheet.progress) }
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer()) {
            val sinking = scene.set.value
            if (sinking > 0f) with(moon) { drawMoonOf(scene, sheet) }
            with(hills) { drawHills(scene, sheet.progress, colors) }
            drawRing(scene, sheet.progress, lerp(colors.current.vibrant, Moonlight, 0.35f))
            if (sinking <= 0f) with(moon) { drawMoonOf(scene, sheet) }
        }
    }
}

private fun DrawScope.drawSky(scene: SleepScene, colors: ArtworkColorsState) {
    val art = colors.current
    val night = scene.turn.value.coerceIn(0f, 1f)
    val dim = scene.dim.value
    fun shade(dusk: Color, deep: Color) = lerp(lerp(dusk, deep, night), Color.Black, dim)
    val top = shade(Color(0xFF191338), Color(0xFF050817))
    val middle = shade(lerp(art.muted, Color(0xFF3A2C78), 0.72f), Color(0xFF0E1740))
    val horizon = shade(lerp(art.vibrant, Color(0xFFD9718A), 0.45f), lerp(art.vibrant, Color(0xFF24357A), 0.72f))
    drawRect(Brush.verticalGradient(0f to top, 0.48f to middle, 0.86f to horizon, 1f to horizon))
}

/** Punggung bukit tempat bulan terbenam; juga alas gelap untuk tombol-tombolnya. */
private class Hills {
    private val back = Path()
    private val front = Path()
    private var madeFor: Pair<Size, Float>? = null

    private fun DrawScope.prepare(horizon: Float) {
        if (madeFor == size to horizon) return
        madeFor = size to horizon
        ridge(back, horizon - 30.dp.toPx(), height = 26.dp.toPx(), waves = 1.35f, phase = 0.6f)
        ridge(front, horizon - 8.dp.toPx(), height = 13.dp.toPx(), waves = 1.9f, phase = 2.9f)
    }

    private fun DrawScope.ridge(path: Path, top: Float, height: Float, waves: Float, phase: Float) {
        path.reset()
        val bottom = size.height * 1.4f
        path.moveTo(0f, bottom)
        for (i in 0..48) {
            val u = i / 48f
            val y = top + height * (sin(u * waves * 2 * PI.toFloat() + phase) * 0.7f + sin(u * waves * 5.1f + phase * 2) * 0.3f)
            path.lineTo(u * size.width, y)
        }
        path.lineTo(size.width, bottom)
        path.close()
    }

    fun DrawScope.drawHills(scene: SleepScene, reveal: Float, colors: ArtworkColorsState) {
        if (scene.horizon <= 0f) return
        prepare(scene.horizon)
        val dark = lerp(colors.current.dark, Color(0xFF0B0A1C), 0.72f)
        val dim = scene.dim.value
        val rise = 1 - ramp(0.2f, 1f, reveal)
        drawContext.canvas.save()
        drawContext.canvas.translate(0f, rise * size.height * 0.10f)
        drawPath(back, lerp(lerp(dark, Color(0xFF3B2F66), 0.30f), Color.Black, dim))
        drawContext.canvas.translate(0f, rise * size.height * 0.08f)
        drawPath(front, lerp(dark, Color.Black, 0.25f + 0.7f * dim))
        drawContext.canvas.restore()
    }
}

/**
 * Bintang ke-i berada di arah yang ditunjuk bulan saat timernya i menit. Jadi bintang menyala
 * mengikuti bulan yang digeser, dan padam satu per satu saat waktunya habis.
 */
private class StarField {
    private val spots = Array(STARS) { Offset.Zero }
    private val sizes = FloatArray(STARS)
    private val speeds = FloatArray(STARS)
    private val sparkle = Path()
    private var madeFor: Triple<Size, Rect, Float>? = null

    fun prepare(size: Size, scene: SleepScene, density: Density) {
        val dial = scene.dial
        val place = Triple(size, dial, scene.horizon)
        if (dial.isEmpty || scene.horizon <= 0f || madeFor == place) return
        madeFor = place
        val dp = density.density
        val random = Random(7)
        val center = dial.center
        val ring = dial.width / 2 - RingInset.value * dp
        val limit = Rect(10 * dp, 34 * dp, size.width - 10 * dp, scene.horizon - 64 * dp)
        val reach = hypot(size.width, size.height)

        fun free(spot: Offset): Boolean {
            val from = spot - center
            val onRing = abs(from.getDistance() - ring) < (GrooveWidth.value / 2 + 9) * dp
            val onText = abs(from.x) < ring * 0.74f && abs(from.y) < ring * 0.5f
            return limit.contains(spot) && !onRing && !onText
        }

        for (i in 0 until STARS) {
            var best = center + turnOffset((i + 0.5f) / STARS, ring * 0.78f)
            var bestGap = -1f
            repeat(60) {
                val spot = center + turnOffset((i + 0.1f + 0.8f * random.nextFloat()) / STARS, reach * sqrt(random.nextFloat()) * 0.6f)
                if (!free(spot)) return@repeat
                var gap = Float.MAX_VALUE
                for (j in maxOf(0, i - 30) until i) gap = min(gap, (spots[j] - spot).getDistance())
                if (gap > bestGap) {
                    bestGap = gap
                    best = spot
                }
            }
            spots[i] = best
            sizes[i] = (if (i % 9 == 4) 2.2f else 0.9f + 1f * random.nextFloat()) * dp
            speeds[i] = 0.7f + 1.7f * random.nextFloat()
        }
    }

    fun DrawScope.drawStars(scene: SleepScene, reveal: Float) {
        if (madeFor == null) return
        val lit = scene.turn.value * STARS
        val time = scene.time.floatValue
        val shown = ramp(0.25f, 0.8f, reveal) * (1 - 0.35f * scene.dim.value)
        for (i in 0 until STARS) {
            val on = ((lit - i) * 5).coerceIn(0f, 1f)
            if (on <= 0f) break
            val twinkle = 0.72f + 0.28f * sin(time * speeds[i] + i * 2.4f)
            // Membesar sebentar saat baru menyala.
            val size = sizes[i] * (on + 1.4f * sin(on * PI.toFloat()))
            val spot = spots[i]
            if (i % 9 == 4) drawSparkle(spot, size * 3.2f, twinkle * shown)
            drawCircle(Color.White, size, spot, alpha = on * twinkle * shown)
        }
        drawFallingStar(scene)
    }

    private fun DrawScope.drawSparkle(at: Offset, reach: Float, alpha: Float) {
        val waist = reach * 0.11f
        sparkle.reset()
        sparkle.moveTo(at.x, at.y - reach)
        sparkle.quadraticTo(at.x + waist, at.y - waist, at.x + reach, at.y)
        sparkle.quadraticTo(at.x + waist, at.y + waist, at.x, at.y + reach)
        sparkle.quadraticTo(at.x - waist, at.y + waist, at.x - reach, at.y)
        sparkle.quadraticTo(at.x - waist, at.y - waist, at.x, at.y - reach)
        drawPath(sparkle, Moonlight, alpha = alpha * 0.75f)
    }

    private fun DrawScope.drawFallingStar(scene: SleepScene) {
        val t = scene.fall.value
        if (t >= 1f) return
        val from = spots[scene.fallingStar.coerceIn(0, STARS - 1)]
        // Jatuh ke arah tengah layar, supaya tidak langsung keluar.
        val direction = Offset(if (from.x < center.x) 0.82f else -0.82f, 0.57f)
        val head = from + direction * (170.dp.toPx() * t)
        val tail = head - direction * (70.dp.toPx() * sin(t * PI.toFloat()) + 1f)
        val alpha = 1 - t * t
        drawLine(
            Brush.linearGradient(listOf(Color.Transparent, Moonlight), tail, head),
            tail, head, 2.2.dp.toPx(), StrokeCap.Round, alpha = alpha,
        )
        drawCircle(Color.White, 2.2.dp.toPx(), head, alpha = alpha)
    }
}

/** Alur kaca tempat bulan meluncur. */
private fun DrawScope.drawRing(scene: SleepScene, reveal: Float, accent: Color) {
    val dial = scene.dial
    if (dial.isEmpty) return
    val shown = ramp(0.3f, 0.95f, reveal) * (1 - scene.set.value).coerceIn(0f, 1f)
    val center = dial.center
    val radius = (dial.width / 2 - RingInset.toPx()) * lerp(0.86f, 1f, ramp(0.3f, 1f, reveal))
    val groove = GrooveWidth.toPx()

    val pulse = scene.pulse.value
    if (pulse < 1f) {
        for (delay in floatArrayOf(0f, 0.18f)) {
            val k = (pulse - delay) / (1 - delay)
            if (k > 0f) {
                drawCircle(
                    accent, radius + groove / 2 + k * 120.dp.toPx(), center,
                    alpha = (1 - k) * 0.55f, style = Stroke((1 + 8 * (1 - k)).dp.toPx()),
                )
            }
        }
    }
    if (shown <= 0f) return

    drawCircle(Color.White, radius, center, alpha = 0.07f * shown, style = Stroke(groove))
    // Kilau di kedua tepi alur, searah dengan kaca lain di aplikasi.
    rotate(Math.toDegrees(GlassLightAngle.toDouble()).toFloat(), center) {
        fun sheen(strength: Float) = Brush.sweepGradient(
            0f to Color.White.copy(alpha = strength),
            0.2f to Color.White.copy(alpha = 0.07f),
            0.36f to Color.White.copy(alpha = 0.05f),
            0.5f to Color.White.copy(alpha = strength * 0.5f),
            0.64f to Color.White.copy(alpha = 0.05f),
            0.8f to Color.White.copy(alpha = 0.07f),
            1f to Color.White.copy(alpha = strength),
            center = center,
        )
        drawCircle(sheen(0.62f), radius + groove / 2, center, alpha = shown, style = Stroke(1.2.dp.toPx()))
        drawCircle(sheen(0.34f), radius - groove / 2, center, alpha = shown, style = Stroke(1.dp.toPx()))
    }

    val turn = scene.turn.value.coerceIn(0f, 1f)
    for (i in 0 until 24) {
        val at = (i + 1) / 24f
        val ahead = ((at - turn) * 24).coerceIn(0f, 1f)
        if (ahead <= 0f) continue
        val major = (i + 1) % 3 == 0
        drawCircle(
            Color.White, (if (major) 2.1f else 1.2f).dp.toPx(), center + turnOffset(at, radius),
            alpha = (if (major) 0.5f else 0.26f) * ahead * shown,
        )
    }
    if (turn <= 0.001f) return
    // Ekor cahaya di belakang bulan, makin terang mendekatinya.
    val box = Size(radius * 2, radius * 2)
    val corner = center - Offset(radius, radius)
    rotate(-90f, center) {
        fun tail(strength: Float) = Brush.sweepGradient(
            0f to accent.copy(alpha = strength * 0.08f),
            turn to accent.copy(alpha = strength),
            1f to accent.copy(alpha = 0f),
            center = center,
        )
        drawArc(tail(0.34f), 0f, turn * 360, false, corner, box, shown, Stroke(groove - 3.dp.toPx()))
        drawArc(tail(1f), 0f, turn * 360, false, corner, box, shown, Stroke(3.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Bulan dengan fase: makin lama timernya, makin purnama. */
internal class MoonPainter {
    private val lit = Path()

    fun DrawScope.drawMoonOf(scene: SleepScene, sheet: SleepSheetState) {
        if (scene.dial.isEmpty) return
        val p = sheet.progress.coerceIn(0f, 1.05f)
        val ring = scene.dial.width / 2 - RingInset.toPx()
        val place = scene.dial.center + turnOffset(scene.turn.value, ring)
        // Terbang melengkung dari tombolnya ke cincin.
        val bend = Offset(scene.dial.center.x, sheet.origin.y)
        val a = sheet.origin + (bend - sheet.origin) * p
        val b = bend + (place - bend) * p
        var at = a + (b - a) * p
        var radius = lerp(MoonIconRadius.toPx(), 21.dp.toPx(), p) + 7.dp.toPx() * sin(p.coerceAtMost(1f) * PI.toFloat())

        val sinking = scene.set.value
        if (sinking > 0f) {
            // Menyusuri sisi kiri cincin, supaya tidak melintasi tulisan di tengahnya.
            val below = Offset(scene.dial.center.x, scene.horizon + 46.dp.toPx())
            at = Offset(
                lerp(at.x, below.x, sinking) - ring * sin(sinking * PI.toFloat()),
                lerp(at.y, below.y, ramp(0f, 1f, sinking)),
            )
            radius = lerp(radius, 34.dp.toPx(), sinking)
        }
        drawMoon(
            at, radius,
            phase = lerp(MoonIconPhase, 1f, scene.turn.value.coerceIn(0f, 1f)),
            glow = p.coerceAtMost(1f),
            horn = MoonIconHorn * (1 - p).coerceAtLeast(0f),
        )
    }

    /** Sabit di tombolnya; bentuk awal bulan yang terbang ke cincin. */
    fun DrawScope.drawIcon(color: Color) {
        val radius = MoonIconRadius.toPx()
        drawMoon(center + MoonIconShift * radius, radius, MoonIconPhase, glow = 0f, horn = MoonIconHorn, color = color)
    }

    /**
     * [phase] 0 = bulan baru, 1 = purnama. [horn] memanjangkan kedua ujung sabitnya (derajat);
     * bulan asli tidak bertanduk, tapi sebagai ikon kecil bentuk itu lebih mudah dikenali.
     */
    private fun DrawScope.drawMoon(
        at: Offset, radius: Float, phase: Float, glow: Float, horn: Float, color: Color = Moonlight,
    ) {
        if (glow > 0f) {
            val reach = radius * 3.6f
            drawCircle(
                Brush.radialGradient(
                    0f to color.copy(alpha = 0.5f),
                    0.28f to color.copy(alpha = 0.26f),
                    0.6f to color.copy(alpha = 0.07f),
                    1f to color.copy(alpha = 0f),
                    center = at, radius = reach,
                ),
                reach, at, alpha = glow * (0.45f + 0.55f * phase),
            )
            drawCircle(Color(0xFF2B2850), radius, at, alpha = 0.85f * glow)
        }
        val disc = Rect(at, radius)
        // Batas terang-gelapnya setengah elips di antara kedua ujung sabit.
        val tip = horn * PI.toFloat() / 180
        val tipX = -sin(tip) * radius
        val bulge = (1 - 2 * phase) * radius - tipX
        val terminator = Rect(
            at.x + tipX - abs(bulge), at.y - cos(tip) * radius, at.x + tipX + abs(bulge), at.y + cos(tip) * radius,
        )
        lit.reset()
        lit.arcTo(disc, -90f - horn, 180f + 2 * horn, true)
        lit.arcTo(terminator, 90f, if (bulge > 0) -180f else 180f, false)
        lit.close()
        rotate(-28f, at) {
            drawPath(lit, color)
            if (glow > 0f) {
                clipPath(lit) {
                    for (crater in Craters) {
                        drawCircle(
                            Color(0xFFB59B74), radius * crater[2], at + Offset(crater[0], crater[1]) * radius,
                            alpha = 0.34f * glow,
                        )
                    }
                }
            }
        }
    }

    private companion object {
        val Craters = arrayOf(
            floatArrayOf(0.62f, -0.18f, 0.15f),
            floatArrayOf(0.38f, 0.42f, 0.21f),
            floatArrayOf(0.12f, -0.50f, 0.17f),
            floatArrayOf(-0.38f, 0.08f, 0.25f),
            floatArrayOf(0.78f, 0.24f, 0.09f),
            floatArrayOf(-0.20f, 0.66f, 0.12f),
        )
    }
}

internal val MoonIconRadius = 9.5.dp
private const val MoonIconPhase = 0.38f
private const val MoonIconHorn = 36f

/** Sabitnya berat ke kanan: digeser supaya terlihat di tengah tombol. Dalam satuan jari-jari. */
internal val MoonIconShift = Offset(-0.2f, 0.1f)
