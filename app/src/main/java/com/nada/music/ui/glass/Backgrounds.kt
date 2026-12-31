package com.nada.music.ui.glass

import android.graphics.drawable.BitmapDrawable
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.imageLoader
import coil.request.ImageRequest
import kotlin.math.roundToInt

/**
 * Latar "ambient" di belakang seluruh aplikasi: gradasi dan cahaya lembut
 * dari warna cover lagu yang sedang diputar. Permukaan kaca jadi terlihat hidup.
 */
@Composable
fun AmbientBackground(artwork: ArtworkColorsState, modifier: Modifier = Modifier) {
    val bg = MaterialTheme.colorScheme.background
    val dark = bg.luminance() < 0.5f
    val strength = if (dark) 0.55f else 0.35f
    Box(
        modifier
            .fillMaxSize()
            .background(bg)
            .drawBehind {
                val colors = artwork.current
                drawRect(
                    Brush.verticalGradient(
                        0f to lerp(bg, colors.dark, strength + 0.15f),
                        0.6f to lerp(bg, colors.dark, strength * 0.4f),
                        1f to bg,
                    ),
                )
                drawCircle(
                    Brush.radialGradient(
                        listOf(colors.vibrant.copy(alpha = if (dark) 0.35f else 0.28f), Color.Transparent),
                        center = Offset(size.width * 0.15f, size.height * 0.1f),
                        radius = size.width * 0.9f,
                    ),
                    radius = size.width * 0.9f,
                    center = Offset(size.width * 0.15f, size.height * 0.1f),
                )
                drawCircle(
                    Brush.radialGradient(
                        listOf(colors.muted.copy(alpha = if (dark) 0.3f else 0.22f), Color.Transparent),
                        center = Offset(size.width * 0.95f, size.height * 0.45f),
                        radius = size.width * 0.8f,
                    ),
                    radius = size.width * 0.8f,
                    center = Offset(size.width * 0.95f, size.height * 0.45f),
                )
            },
    )
}

/**
 * Latar layar pemutar: cover lagu diperbesar dan dibuat sangat buram, lalu digelapkan.
 * Gambar dimuat dalam resolusi sangat kecil, jadi tetap terlihat buram walau
 * Android < 12 tidak mendukung Modifier.blur.
 */
@Composable
fun ArtworkBackdrop(url: String?, colors: ArtworkColorsState) {
    val context = LocalContext.current
    // Latar lagu lama tetap tampil sampai yang baru selesai dimuat, lalu yang baru melebur di atasnya.
    var previous by remember { mutableStateOf<ImageBitmap?>(null) }
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    val blend = remember { Animatable(1f) }
    LaunchedEffect(url) {
        val request = ImageRequest.Builder(context).data(url).size(24).build()
        val drawable = context.imageLoader.execute(request).drawable
        blend.snapTo(0f)
        previous = image
        image = (drawable as? BitmapDrawable)?.bitmap?.asImageBitmap()
        blend.animateTo(1f, tween(500))
    }
    Box(Modifier.fillMaxSize().drawBehind { drawRect(lerp(Color.Black, colors.current.dark, 0.6f)) }) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(40.dp) else Modifier)
                .drawBehind {
                    if (blend.value < 1f) previous?.let { drawCropped(it, 1f) }
                    image?.let { drawCropped(it, blend.value) }
                },
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.25f),
                        0.5f to Color.Black.copy(alpha = 0.45f),
                        1f to Color.Black.copy(alpha = 0.8f),
                    ),
                ),
        )
    }
}

private fun DrawScope.drawCropped(image: ImageBitmap, alpha: Float) {
    val scale = minOf(image.width / size.width, image.height / size.height)
    val source = IntSize(
        (size.width * scale).roundToInt().coerceIn(1, image.width),
        (size.height * scale).roundToInt().coerceIn(1, image.height),
    )
    drawImage(
        image,
        srcOffset = IntOffset((image.width - source.width) / 2, (image.height - source.height) / 2),
        srcSize = source,
        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
        alpha = alpha,
        filterQuality = FilterQuality.High,
    )
}
