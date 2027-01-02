package com.nada.music.ui.sleep

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import com.nada.music.ui.motion.Motion

/** Layar timer yang mekar dari tombol bulan. Baca [progress] hanya saat menggambar. */
@Stable
class SleepSheetState {
    var isOpen by mutableStateOf(false)
        private set

    /** Titik tengah bulan di tombolnya, dalam koordinat layar. */
    var origin by mutableStateOf(Offset.Zero)

    private val animation = Animatable(0f)
    val progress: Float get() = animation.value

    /** Masih perlu disusun: terbuka, atau sedang menutup. */
    val visible by derivedStateOf { isOpen || progress > 0f }

    /** Sudah menutupi seluruh layar, jadi yang di baliknya tidak perlu digambar. */
    val covers by derivedStateOf { progress >= 1f }

    fun open() {
        isOpen = true
    }

    fun close() {
        isOpen = false
    }

    /** Dijalankan oleh layarnya sendiri sesudah tersusun, supaya bingkai pertama tidak tersendat. */
    internal suspend fun settle() {
        if (isOpen) withFrameNanos { }
        animation.animateTo(if (isOpen) 1f else 0f, if (isOpen) Motion.Reveal else Motion.Settle)
    }
}
