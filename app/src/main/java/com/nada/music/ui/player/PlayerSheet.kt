package com.nada.music.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.imageLoader
import coil.request.ImageRequest
import com.nada.music.data.Song
import com.nada.music.ui.LocalPlayer
import com.nada.music.ui.components.Artwork
import com.nada.music.ui.motion.FlipTransition
import com.nada.music.ui.motion.MorphSheetState
import com.nada.music.ui.motion.lerp
import com.nada.music.ui.motion.placeIf

/** Lagu berikutnya datang dari kanan, lagu sebelumnya dari kiri. */
@Composable
fun rememberSongDirection(song: Song?, index: Int): Boolean {
    val last = remember { arrayOf<Any?>(song?.id, index, true) }
    if (last[0] != song?.id) {
        last[2] = index != (last[1] as Int) - 1
        last[0] = song?.id
    }
    last[1] = index
    return last[2] as Boolean
}

/** Judul & artis yang bergeser searah sampulnya saat lagu berganti. */
@Composable
fun SongTextTransition(song: Song, forward: Boolean, modifier: Modifier = Modifier, content: @Composable (Song) -> Unit) {
    val shift = with(LocalDensity.current) { 34.dp.roundToPx() } * if (forward) 1 else -1
    AnimatedContent(
        song,
        modifier,
        transitionSpec = {
            val move = spring<IntOffset>(dampingRatio = 0.8f, stiffness = 220f)
            (fadeIn(tween(220, delayMillis = 90)) + slideInHorizontally(move) { shift }) togetherWith
                (fadeOut(tween(120)) + slideOutHorizontally(move) { -shift }) using
                SizeTransform(clip = false) { _, _ -> spring<IntSize>(stiffness = 1500f) }
        },
        contentKey = { it.id },
        label = "songText",
    ) { content(it) }
}

/** Sampul lagu sebelum dan sesudahnya dimuat lebih dulu, supaya langsung tampil saat berganti. */
@Composable
private fun PreloadNeighbours(sizePx: Int) {
    val context = LocalContext.current
    val player = LocalPlayer.current
    val queue by player.queue.collectAsState()
    val index by player.currentIndex.collectAsState()
    val urls = listOf(index + 1, index - 1).mapNotNull { queue.getOrNull(it)?.thumbnailUrl }
    LaunchedEffect(urls, sizePx) {
        urls.forEach { context.imageLoader.execute(ImageRequest.Builder(context).data(it).size(sizePx).build()) }
    }
}

/**
 * Sampul yang terbang dari mini player ke tempatnya di layar pemutar. Selalu diukur sebesar
 * ukuran akhirnya lalu dikecilkan, jadi gambarnya tidak dimuat ulang di tengah jalan.
 */
@Composable
fun TravellingCover(sheet: MorphSheetState, song: Song, forward: Boolean, showing: () -> Float, beat: () -> Float) {
    val density = LocalDensity.current
    val slot = sheet.largeImage
    if (slot.isEmpty) return
    PreloadNeighbours(slot.width.toInt())
    Box(Modifier.fillMaxSize().placeIf { sheet.progress > 0f }) {
        FlipTransition(
            song,
            forward,
            Modifier
                .size(with(density) { slot.width.toDp() }, with(density) { slot.height.toDp() })
                .graphicsLayer {
                    val p = sheet.progress
                    val from = sheet.smallImage
                    val scale = lerp(from.width / slot.width, 1f, p)
                    transformOrigin = TransformOrigin(0f, 0f)
                    // Denyut membesar dari tengah sampul.
                    val pulse = 1 + 0.022f * beat()
                    translationX = lerp(from.left, slot.left, p) - slot.width * scale * (pulse - 1) / 2
                    translationY = lerp(from.top, slot.top, p) - slot.height * scale * (pulse - 1) / 2
                    scaleX = scale * pulse
                    scaleY = scale * pulse
                    alpha = lerp(1f, showing(), p.coerceIn(0f, 1f))
                },
            id = { it.id },
        ) { shown ->
            Artwork(
                shown.thumbnailUrl,
                Modifier.fillMaxSize().graphicsLayer {
                    val p = sheet.progress.coerceIn(0f, 1f)
                    val scale = lerp(sheet.smallImage.width / slot.width, 1f, p)
                    shape = RoundedCornerShape(lerp(12.dp.toPx(), 20.dp.toPx(), p) / scale)
                    clip = true
                    shadowElevation = 22.dp.toPx() * p
                },
                size = null,
                corner = 0.dp,
            )
        }
    }
}
