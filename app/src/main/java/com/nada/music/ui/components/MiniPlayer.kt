package com.nada.music.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nada.music.data.Song
import com.nada.music.ui.LocalPlayer
import com.nada.music.ui.motion.FlipTransition
import com.nada.music.ui.motion.MorphSheetState
import com.nada.music.ui.motion.PlayPauseIcon
import com.nada.music.ui.motion.PressBounce
import com.nada.music.ui.motion.ramp
import com.nada.music.ui.motion.sheetDrag
import com.nada.music.ui.player.SongTextTransition
import com.nada.music.ui.player.rememberPlaybackPosition

/**
 * Isi mini player. Kacanya digambar terpisah oleh dock, karena kaca itu juga yang memuai
 * menjadi layar pemutar. Ketuk atau tarik ke atas untuk membuka.
 */
@Composable
fun MiniPlayer(song: Song, forward: Boolean, sheet: MorphSheetState, bounce: PressBounce, screenHeight: Float) {
    val player = LocalPlayer.current
    val isPlaying by player.isPlaying.collectAsState()
    val isBuffering by player.isBuffering.collectAsState()
    val playback = rememberPlaybackPosition()
    val accent = MaterialTheme.colorScheme.primary
    val cover = RoundedCornerShape(12.dp)

    Box(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .onGloballyPositioned { sheet.bar = it.boundsInRoot() }
            .sheetDrag(sheet, screenHeight)
            .pointerInput(bounce) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    bounce.kick()
                }
            }
            .clickable(remember { MutableInteractionSource() }, indication = null) { sheet.open() }
            .semantics { onClick("Buka pemutar") { sheet.open(); true } }
            .graphicsLayer {
                val p = sheet.progress
                alpha = 1 - ramp(0f, 0.3f, p)
                translationY = sheet.lift * 0.5f
            }
            .drawBehind {
                // Garis progres tipis di bagian bawah kapsul.
                val y = size.height - 2.dp.toPx()
                val inset = 24.dp.toPx()
                drawLine(
                    accent,
                    start = Offset(inset, y),
                    end = Offset(inset + (size.width - 2 * inset) * playback.value.fraction, y),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FlipTransition(
                song,
                forward,
                Modifier
                    .size(44.dp)
                    .onGloballyPositioned { if (sheet.progress == 0f) sheet.smallImage = it.boundsInRoot() }
                    // Begitu dibuka, sampul besar yang terbang mengambil alih dari titik yang sama.
                    .graphicsLayer { alpha = if (sheet.progress > 0f && !sheet.largeImage.isEmpty) 0f else 1f }
                    .clip(cover),
                id = { it.id },
            ) { Artwork(it.thumbnailUrl, size = 44.dp, corner = 12.dp) }
            Spacer(Modifier.width(12.dp))
            SongTextTransition(song, forward, Modifier.weight(1f)) { shown ->
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        shown.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        shown.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = player::togglePlayPause) {
                if (isBuffering && !isPlaying) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    PlayPauseIcon(isPlaying, MaterialTheme.colorScheme.onSurface, Modifier.size(26.dp))
                }
            }
            IconButton(onClick = player::next) {
                Icon(Icons.Rounded.SkipNext, "Berikutnya")
            }
        }
    }
}
