package com.nada.music.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/** Bagian tinggi layar yang harus ditarik jari untuk membuka penuh. */
private const val DRAG_RANGE = 0.72f

/**
 * Bilah kecil yang memuai menjadi layar penuh, dan sebaliknya.
 *
 * [progress] 0 = bilah, 1 = layar penuh; boleh lewat sedikit dari 1 karena pegasnya membal.
 * Bacalah [progress] hanya di `graphicsLayer`, `drawBehind`, atau `placeIf`, jangan langsung di
 * badan composable, supaya tiap frame cukup menggambar ulang tanpa menyusun ulang layar.
 */
@Stable
class MorphSheetState internal constructor(private val scope: CoroutineScope) {
    var isOpen by mutableStateOf(false)
        private set

    private val animation = Animatable(0f)
    val progress: Float get() = animation.value

    /** Kotak bilah dan slot gambar (kecil dan besar), dalam koordinat layar. Diisi dari `onGloballyPositioned`. */
    var bar by mutableStateOf(Rect.Zero)
    var smallImage by mutableStateOf(Rect.Zero)
    var largeImage by mutableStateOf(Rect.Zero)

    fun open(velocity: Float = 0f) = settle(true, velocity)
    fun close(velocity: Float = 0f) = settle(false, velocity)

    /** Tanpa animasi, misalnya saat isinya sudah tidak ada. */
    fun reset() {
        isOpen = false
        scope.launch { animation.snapTo(0f) }
    }

    private fun settle(open: Boolean, velocity: Float) {
        isOpen = open
        scope.launch { animation.animateTo(if (open) 1f else 0f, Motion.Sheet, velocity) }
    }

    internal fun drag(delta: Float) {
        scope.launch { animation.snapTo((progress - delta).coerceIn(0f, 1.03f)) }
    }

    /** Lemparan cepat menang atas posisi terakhir jari. */
    internal fun release(velocity: Float) = settle(progress - velocity * 0.18f > 0.5f, -velocity)

    /** Seberapa jauh sisi atas lembar sudah naik dari bilahnya. */
    val lift: Float get() = bar.top * -progress.coerceIn(-0.05f, 1f)

    /** Kotak yang sedang ditempati lembar, di layar seukuran [screen]. */
    fun rect(screen: Size): Rect {
        val t = progress.coerceIn(-0.05f, 1f)
        return Rect(
            lerp(bar.left, 0f, t),
            bar.top + lift,
            lerp(bar.right, screen.width, t),
            lerp(bar.bottom, screen.height, t),
        )
    }

    /** Bentuk lembar saat ini untuk memotong isinya. Kosong saat tertutup, jadi tidak bisa tersentuh. */
    fun outline(screen: Size, radius: Float): Outline =
        if (progress <= 0f) Outline.Rectangle(Rect.Zero) else Outline.Rounded(RoundRect(rect(screen), CornerRadius(radius)))

    /** Sudutnya membesar di tengah jalan, lalu lurus saat memenuhi layar. */
    fun radius(small: Float, middle: Float): Float {
        val t = progress.coerceIn(0f, 1f)
        return lerp(small, middle, sin(t * PI.toFloat())) * (1 - ramp(0.85f, 1f, t))
    }
}

/** Bentuk siap pakai untuk `graphicsLayer { shape = ... }`. */
data class OutlineShape(private val outline: Outline) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = outline
}

@Composable
fun rememberMorphSheetState(): MorphSheetState {
    val scope = rememberCoroutineScope()
    return remember { MorphSheetState(scope) }
}

/** Menarik ke atas membuka, ke bawah menutup, mengikuti jari. */
@Composable
fun Modifier.sheetDrag(sheet: MorphSheetState, screenHeight: Float): Modifier {
    val range = screenHeight * DRAG_RANGE
    return draggable(
        rememberDraggableState { sheet.drag(it / range) },
        Orientation.Vertical,
        onDragStopped = { velocity -> sheet.release(velocity / range) },
    )
}

/** Pantulan kecil saat disentuh; [value] 0 = diam. */
@Stable
class PressBounce internal constructor(private val scope: CoroutineScope) {
    private val animation = Animatable(0f)
    val value: Float get() = animation.value

    fun kick(velocity: Float = 30f) {
        scope.launch { animation.animateTo(0f, Motion.Press, velocity) }
    }
}

@Composable
fun rememberPressBounce(): PressBounce {
    val scope = rememberCoroutineScope()
    return remember { PressBounce(scope) }
}

/** Menjalankan [block] tiap kali [key] berubah, tapi tidak pada pemunculan pertama. */
@Composable
fun OnChange(key: Any?, block: suspend () -> Unit) {
    val previous = remember { arrayOf(key) }
    LaunchedEffect(key) {
        if (previous[0] == key) return@LaunchedEffect
        previous[0] = key
        block()
    }
}
