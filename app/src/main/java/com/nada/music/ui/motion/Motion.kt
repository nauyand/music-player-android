package com.nada.music.ui.motion

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout

/**
 * Pegas yang dipakai di seluruh aplikasi. Semua gerakan memakai pegas, bukan durasi tetap:
 * kecepatan jari ikut terbawa saat dilepas, dan gerakan yang disela di tengah jalan tidak patah.
 *
 * Rasio redaman di bawah 1 berarti membal sedikit; makin besar kekakuan, makin cepat.
 */
object Motion {
    /** Mini player memuai menjadi layar pemutar. */
    val Sheet: SpringSpec<Float> = spring(dampingRatio = 0.72f, stiffness = 210f)

    /** Sampul berputar saat ganti lagu. */
    val Flip: SpringSpec<Float> = spring(dampingRatio = 0.8f, stiffness = 150f)

    /** Penanda tab muncul membal. */
    val Pop: SpringSpec<Float> = spring(dampingRatio = 0.52f, stiffness = 380f)

    /** Ikon melompat saat dipilih. */
    val Jump: SpringSpec<Float> = spring(dampingRatio = 0.38f, stiffness = 420f)

    /** Bentuk ikon putar berubah menjadi jeda. */
    val Morph: SpringSpec<Float> = spring(dampingRatio = 0.62f, stiffness = 360f)

    /** Kaca melentur saat disentuh. */
    val Press: SpringSpec<Float> = spring(dampingRatio = 0.4f, stiffness = 320f)

    /** Layar mekar dari sebuah tombol. */
    val Reveal: SpringSpec<Float> = spring(dampingRatio = 0.92f, stiffness = 110f)

    /** Benda berat yang meluncur jauh, lalu sedikit kelewatan sebelum diam. */
    val Glide: SpringSpec<Float> = spring(dampingRatio = 0.66f, stiffness = 65f)

    /** Perpindahan isi layar: tanpa membal. */
    val Settle: SpringSpec<Float> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 260f)
}

fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/** 0 di bawah [from], 1 di atas [to], halus di antaranya. Dipakai untuk memecah satu gerakan jadi beberapa tahap. */
fun ramp(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

/**
 * Tetap disusun dan diukur, tapi hanya ditempatkan selama [visible]. Isi yang tidak ditempatkan
 * tidak digambar dan tidak menerima sentuhan, sehingga layar berat sudah siap sebelum dibuka.
 */
fun Modifier.placeIf(visible: () -> Boolean): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { if (visible()) placeable.place(0, 0) }
}
