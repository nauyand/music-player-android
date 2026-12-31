package com.nada.music.ui.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable
data class ArtworkColors(val vibrant: Color, val muted: Color, val dark: Color)

val DefaultArtworkColors = ArtworkColors(
    vibrant = Color(0xFFF472B6),
    muted = Color(0xFF6366F1),
    dark = Color(0xFF1E1B4B),
)

/**
 * Warna cover lagu yang sedang diputar.
 *
 * [current] berubah di setiap frame selama animasi, jadi bacalah hanya saat menggambar
 * (`drawBehind`). Untuk warna tema pakai [target]; kalau tema ikut dianimasikan, seluruh layar
 * disusun ulang di tiap frame dan pergantian lagu jadi tersendat.
 */
@Stable
class ArtworkColorsState(
    private val targetState: State<ArtworkColors>,
    private val vibrant: State<Color>,
    private val muted: State<Color>,
    private val dark: State<Color>,
) {
    val target: ArtworkColors get() = targetState.value
    val current: ArtworkColors get() = ArtworkColors(vibrant.value, muted.value, dark.value)
}

/** Mengambil warna dominan dari cover lagu (dianimasikan saat lagu berganti). */
@Composable
fun rememberArtworkColors(url: String?): ArtworkColorsState {
    val context = LocalContext.current
    val target = produceState(DefaultArtworkColors, url) {
        if (url == null) {
            value = DefaultArtworkColors
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            runCatching {
                val result = context.imageLoader.execute(
                    ImageRequest.Builder(context).data(url).size(128).allowHardware(false).build(),
                ) as? SuccessResult ?: return@runCatching DefaultArtworkColors
                val palette = Palette.from(result.drawable.toBitmap()).generate()
                fun c(rgb: Int?) = rgb?.let { Color(it) }
                ArtworkColors(
                    vibrant = c(palette.vibrantSwatch?.rgb) ?: c(palette.lightVibrantSwatch?.rgb)
                        ?: c(palette.dominantSwatch?.rgb) ?: DefaultArtworkColors.vibrant,
                    muted = c(palette.mutedSwatch?.rgb) ?: c(palette.dominantSwatch?.rgb)
                        ?: DefaultArtworkColors.muted,
                    dark = c(palette.darkMutedSwatch?.rgb) ?: c(palette.darkVibrantSwatch?.rgb)
                        ?: DefaultArtworkColors.dark,
                )
            }.getOrDefault(DefaultArtworkColors)
        }
    }
    val spec = tween<Color>(900)
    val vibrant = animateColorAsState(target.value.vibrant, spec, label = "vibrant")
    val muted = animateColorAsState(target.value.muted, spec, label = "muted")
    val dark = animateColorAsState(target.value.dark, spec, label = "dark")
    return remember(target, vibrant, muted, dark) { ArtworkColorsState(target, vibrant, muted, dark) }
}
