package com.nada.music.ui.glass

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection

/** Pegangan bezier untuk seperempat superelips berpangkat 2,35 (lingkaran biasa: 0,552). */
private const val HANDLE = 0.652f

/**
 * Sudut superelips: lengkungannya menyambung mulus ke sisi lurus, seperti tetesan,
 * tidak "patah" seperti lingkaran yang ditempel ke garis. Bentuknya sama dengan [GlassShaders].
 */
data class LiquidShape(val radius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(
            Path().apply { addLiquidRect(Rect(0f, 0f, size.width, size.height), with(density) { radius.toPx() }) },
        )
}

fun Path.addLiquidRect(rect: Rect, radius: Float) {
    val r = radius.coerceIn(0f, minOf(rect.width, rect.height) / 2)
    val c = r * (1 - HANDLE)
    with(rect) {
        moveTo(left + r, top)
        lineTo(right - r, top)
        cubicTo(right - c, top, right, top + c, right, top + r)
        lineTo(right, bottom - r)
        cubicTo(right, bottom - c, right - c, bottom, right - r, bottom)
        lineTo(left + r, bottom)
        cubicTo(left + c, bottom, left, bottom - c, left, bottom - r)
        lineTo(left, top + r)
        cubicTo(left, top + c, left + c, top, left + r, top)
    }
    close()
}
