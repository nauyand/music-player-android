package com.nada.music.ui.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.ViewTreeObserver
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Cahaya datang dari kiri atas (radian, sumbu y ke bawah). */
const val GlassLightAngle = -2.2f

/** Satu lempeng kaca. [amount] 0 berarti tidak terlihat. */
class GlassPane(val rect: Rect, val radius: Float, val amount: Float = 1f)

/**
 * Menggambar kaca 1 mm yang lentur: tepinya cembung seperti tetesan, kilaunya memudar di
 * sepanjang tepi, dan isinya sedikit terbias.
 *
 * - Android 13+: pembiasan dan kilau lewat shader.
 * - Android 12: latar buram dan kilau dari gradasi.
 * - Lebih lama: lapisan gelap tembus pandang dan kilau dari gradasi.
 *
 * Satu objek untuk satu permukaan, karena masing-masing menyimpan shader dan lapisannya sendiri.
 */
class GlassPainter internal constructor(private val layer: GraphicsLayer?) {
    private val refraction = shader(GlassShaders.REFRACTION).takeIf { layer != null }
    private val light = shader(GlassShaders.LIGHT)
    private val lightBrush =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) light?.let { ShaderBrush(it) } else null
    private val path = Path()

    /** Latar yang diburamkan dan dibiaskan di balik kaca. Panggil sebelum [drawLight]. */
    fun DrawScope.drawBackdrop(backdrop: GlassBackdrop, a: GlassPane, b: GlassPane? = null, merge: Float = 0f) {
        val target = layer
        backdrop.version.intValue // dibaca supaya digambar ulang saat berubah
        if (target == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            forEachPane(a, b) { drawPath(path, Color(0xFF241F36), alpha = 0.86f * it.amount) }
            return
        }
        // Sisi lapisan dibulatkan ke 128 px supaya tidak dialokasikan ulang tiap frame saat memuai.
        val pad = 24.dp.toPx()
        val area = (if (b == null) a.rect else a.rect.union(b.rect)).inflate(pad).intersect(Rect(Offset.Zero, size))
        if (area.isEmpty) return
        val step = 128f
        val origin = Offset(floor(area.left / step) * step, floor(area.top / step) * step)
        val extent = IntSize(
            (ceil((area.right - origin.x) / step) * step).toInt(),
            (ceil((area.bottom - origin.y) / step) * step).toInt(),
        )
        target.renderEffect = effect(8.dp.toPx(), a, b, merge, origin).asComposeRenderEffect()
        target.record(extent) { translate(-origin.x, -origin.y) { drawLayer(backdrop.layer) } }
        target.topLeft = IntOffset(origin.x.toInt(), origin.y.toInt())
        if (refraction != null) {
            drawLayer(target)
        } else {
            forEachPane(a, b) {
                target.alpha = it.amount
                clipPath(path) { drawLayer(target) }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun DrawScope.effect(blur: Float, a: GlassPane, b: GlassPane?, merge: Float, origin: Offset): RenderEffect {
        val soft = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
        val shader = refraction
        if (shader == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return soft
        shader.setPanes(density, a, b, merge, origin)
        return RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"), soft)
    }

    /**
     * Rona, kilau, dan bayangan. [tint] adalah kadar putih susu, [glow] pendar dari tepi,
     * [angle] arah cahaya.
     */
    fun DrawScope.drawLight(
        a: GlassPane,
        b: GlassPane? = null,
        merge: Float = 0f,
        tint: Float = 0.1f,
        glow: Float = 0f,
        angle: Float = GlassLightAngle,
    ) {
        val brush = lightBrush
        if (brush != null && light != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            light.setPanes(density, a, b, merge, Offset.Zero)
            light.setFloatUniform("uLight", cos(angle), sin(angle))
            light.setFloatUniform("uTint", tint)
            light.setFloatUniform("uGlow", glow)
            val area = (if (b == null) a.rect else a.rect.union(b.rect)).inflate(40.dp.toPx())
            drawRect(brush, area.topLeft, area.size)
            return
        }
        forEachPane(a, b) { drawSimpleLight(it, tint + glow * 0.4f, angle) }
    }

    /** Pengganti shader: gradasi yang terang di sisi cahaya, hilang di tengah, terang lagi di seberangnya. */
    private fun DrawScope.drawSimpleLight(pane: GlassPane, tint: Float, angle: Float) {
        val rect = pane.rect
        clipPath(path, ClipOp.Difference) {
            translate(1.5.dp.toPx(), 5.dp.toPx()) {
                for (i in 1..4) drawPath(path, Color.Black, 0.06f * pane.amount, Stroke(i * 4.dp.toPx()))
            }
        }
        drawPath(path, Color.White, alpha = tint * pane.amount)
        val reach = Offset(cos(angle) * rect.width / 2, sin(angle) * rect.height / 2)
        fun sheen(strength: Float) = Brush.linearGradient(
            0f to Color.White.copy(alpha = strength),
            0.42f to Color.White.copy(alpha = 0f),
            0.62f to Color.White.copy(alpha = 0f),
            1f to Color.White.copy(alpha = strength * 0.6f),
            start = rect.center + reach,
            end = rect.center - reach,
        )
        clipPath(path) {
            drawPath(path, sheen(0.62f), pane.amount, Stroke(2 * 1.2.dp.toPx()))
            // Pendar ke dalam: banyak lapis tipis supaya tidak tampak bertingkat.
            val soft = sheen(0.026f)
            for (i in 1..9) drawPath(path, soft, pane.amount, Stroke(2 * i * 0.9.dp.toPx()))
        }
    }

    private inline fun forEachPane(a: GlassPane, b: GlassPane?, draw: (GlassPane) -> Unit) {
        for (pane in arrayOf(a, b)) {
            if (pane == null || pane.amount <= 0f || pane.rect.isEmpty) continue
            path.reset()
            path.addLiquidRect(pane.rect, pane.radius)
            draw(pane)
        }
    }

    private companion object {
        /** Null di Android lama, atau kalau driver HP menolak shadernya: dipakai versi gradasi. */
        fun shader(code: String): RuntimeShader? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) runCatching { RuntimeShader(code) }.getOrNull() else null
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun RuntimeShader.setPanes(density: Float, a: GlassPane, b: GlassPane?, merge: Float, origin: Offset) {
    fun pane(name: String, pane: GlassPane) {
        val half = pane.rect.size / 2f
        setFloatUniform("u$name", pane.rect.center.x - origin.x, pane.rect.center.y - origin.y, half.width, half.height)
        setFloatUniform("uRadius$name", pane.radius.coerceIn(1f, maxOf(1f, minOf(half.width, half.height))))
    }
    setFloatUniform("uDp", density)
    pane("A", a)
    pane("B", b ?: a)
    setFloatUniform("uHasB", if (b == null) 0f else 1f)
    setFloatUniform("uMerge", merge)
    setFloatUniform("uAmount", a.amount, b?.amount ?: 0f)
}

private fun Rect.union(other: Rect) =
    Rect(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))

private operator fun Size.div(by: Float) = Size(width / by, height / by)

/** Isi layar yang direkam supaya bisa dibiaskan oleh kaca di atasnya. */
class GlassBackdrop internal constructor(internal val layer: GraphicsLayer) {
    /** Bertambah saat kacanya harus digambar ulang; hanya dipakai di Android 12. */
    internal val version = mutableIntStateOf(0)
}

@Composable
fun rememberGlassBackdrop(): GlassBackdrop {
    val layer = rememberGraphicsLayer()
    val backdrop = remember(layer) { GlassBackdrop(layer) }
    if (Build.VERSION.SDK_INT in Build.VERSION_CODES.S..Build.VERSION_CODES.S_V2) RefreshOnDraw(backdrop)
    return backdrop
}

/**
 * Di Android 12, lapisan yang diburamkan tidak ikut diperbarui saat isi di dalamnya bergeser, jadi kacanya
 * diminta menggambar ulang sesudah tiap bingkai. Bingkai akibat permintaan itu sendiri dilewati, supaya
 * layar yang diam tidak terus menggambar.
 */
@Composable
private fun RefreshOnDraw(backdrop: GlassBackdrop) {
    val view = LocalView.current
    DisposableEffect(view, backdrop) {
        var requested = false
        val listener = ViewTreeObserver.OnPreDrawListener {
            requested = !requested
            if (requested) backdrop.version.intValue++
            true
        }
        view.viewTreeObserver.addOnPreDrawListener(listener)
        onDispose { view.viewTreeObserver.removeOnPreDrawListener(listener) }
    }
}

/** Pasang di konten yang berada di balik kaca. Tidak menggambar apa pun selama [visible] salah. */
fun Modifier.glassBackdrop(backdrop: GlassBackdrop, visible: () -> Boolean = { true }): Modifier = drawWithContent {
    if (!visible()) return@drawWithContent
    backdrop.layer.record { this@drawWithContent.drawContent() }
    drawLayer(backdrop.layer)
}

/** [refracts] hanya perlu untuk kaca yang memakai [GlassPainter.drawBackdrop]. */
@Composable
fun rememberGlassPainter(refracts: Boolean = false): GlassPainter {
    val layer = if (refracts && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) rememberGraphicsLayer() else null
    return remember(layer) { GlassPainter(layer) }
}

/**
 * Permukaan kaca tanpa pembiasan, untuk latar yang memang sudah buram (layar pemutar, kartu efek).
 * [glow] dibaca saat menggambar, jadi boleh berubah tiap frame.
 */
@Composable
fun Modifier.glass(radius: Dp = 24.dp, tint: Float = 0.1f, glow: () -> Float = { 0f }): Modifier {
    val painter = rememberGlassPainter()
    val shape = remember(radius) { LiquidShape(radius) }
    return this
        .drawBehind {
            with(painter) { drawLight(GlassPane(Rect(Offset.Zero, size), radius.toPx()), tint = tint, glow = glow()) }
        }
        .clip(shape)
}
