package com.nada.music.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.AutoAwesome
import android.widget.Toast
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.nada.music.playback.PlaybackStatus
import com.nada.music.playback.SmartShuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.nada.music.data.Song
import com.nada.music.data.formatDuration
import com.nada.music.ui.LocalPlayer
import com.nada.music.ui.LocalRepository
import com.nada.music.ui.components.MenuAction
import com.nada.music.ui.components.SongRow
import com.nada.music.audio.AppVolume
import com.nada.music.audio.AudioSettingsStore
import com.nada.music.ui.glass.ArtworkBackdrop
import com.nada.music.ui.glass.ArtworkColorsState
import com.nada.music.ui.glass.GlassDarkTheme
import com.nada.music.ui.glass.glass
import com.nada.music.ui.motion.MorphSheetState
import com.nada.music.ui.motion.Motion
import com.nada.music.ui.motion.PlayPauseIcon
import com.nada.music.ui.motion.OutlineShape
import com.nada.music.ui.motion.ramp
import com.nada.music.ui.motion.rememberPressBounce
import com.nada.music.ui.motion.sheetDrag
import com.nada.music.ui.sleep.SleepButton
import com.nada.music.ui.sleep.SleepSheetState
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.Tune
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class PlayerPanel { Artwork, Lyrics, Queue }

/**
 * Layar pemutar: isi dari mini player yang memuai. Selalu tersusun selama ada lagu dan hanya
 * dipotong sampai habis saat tertutup, jadi pembukaannya tidak menunggu layar ini disusun dulu.
 *
 * Sampulnya tidak digambar di sini, melainkan oleh [TravellingCover] di atasnya; layar ini hanya
 * menyediakan tempatnya dan memberi tahu lewat [onCoverShowing] kalau panel lirik/antrean menutupinya.
 *
 * [covered] benar saat layar lain menutupinya, supaya pembaca layar tidak membaca keduanya.
 */
@Composable
fun PlayerScreen(
    song: Song,
    forward: Boolean,
    colors: ArtworkColorsState,
    sheet: MorphSheetState,
    covered: Boolean,
    screenHeight: Float,
    beat: () -> Float,
    sleep: SleepSheetState,
    onCoverShowing: (Float) -> Unit,
    onOpenEffects: () -> Unit,
) {
    GlassDarkTheme(colors) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (sheet.isOpen && !covered) Modifier else Modifier.clearAndSetSemantics {})
                .graphicsLayer {
                    clip = true
                    shape = OutlineShape(sheet.outline(size, sheet.radius(27.dp.toPx(), 44.dp.toPx())))
                }
                .sheetDrag(sheet, screenHeight),
        ) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = ramp(0.02f, 0.4f, sheet.progress) }) {
                ArtworkBackdrop(song.thumbnailUrl, colors)
            }
            PlayerContent(song, forward, sheet, beat, sleep, onCoverShowing, onOpenEffects)
        }
    }
}

/** Isi layar pemutar naik dan muncul setelah lembarnya separuh terbuka. */
private fun Modifier.enterWith(sheet: MorphSheetState, rise: Dp) = graphicsLayer {
    alpha = ramp(0.35f, 0.95f, sheet.progress)
    translationY = (1 - sheet.progress) * rise.toPx()
}

@Composable
private fun PlayerContent(
    song: Song,
    forward: Boolean,
    sheet: MorphSheetState,
    beat: () -> Float,
    sleep: SleepSheetState,
    onCoverShowing: (Float) -> Unit,
    onOpenEffects: () -> Unit,
) {
    var panel by rememberSaveable { mutableStateOf(PlayerPanel.Artwork) }
    val cover by animateFloatAsState(if (panel == PlayerPanel.Artwork) 1f else 0f, Motion.Settle, label = "cover")
    LaunchedEffect(Unit) { snapshotFlow { cover }.collect(onCoverShowing) }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            Modifier.enterWith(sheet, 0.dp).fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { sheet.close() }) { Icon(Icons.Rounded.KeyboardArrowDown, "Tutup") }
            Text(
                when (panel) {
                    PlayerPanel.Artwork -> "Sedang diputar"
                    PlayerPanel.Lyrics -> "Lirik"
                    PlayerPanel.Queue -> "Antrean"
                },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TempoChip(onClick = onOpenEffects)
            SleepButton(sleep)
            IconButton(onClick = onOpenEffects) { Icon(Icons.Rounded.Tune, "Efek audio") }
        }

        // HP mendatar: sampul di kiri, tombol di kanan. Bertumpuk tidak muat.
        val window = LocalConfiguration.current
        if (window.screenWidthDp > window.screenHeightDp) {
            Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                PlayerStage(song, sheet, panel, Modifier.weight(0.8f).fillMaxHeight())
                PlayerControls(
                    song, forward, sheet, beat, panel, { panel = it },
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                )
            }
        } else {
            PlayerStage(song, sheet, panel, Modifier.weight(1f).fillMaxWidth())
            PlayerControls(song, forward, sheet, beat, panel, { panel = it }, Modifier)
        }
    }
}

/** Tempat sampul, atau lirik/antrean yang menggantikannya. */
@Composable
private fun PlayerStage(song: Song, sheet: MorphSheetState, panel: PlayerPanel, modifier: Modifier) {
    val player = LocalPlayer.current
    Box(modifier) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .aspectRatio(1f)
                    .fillMaxSize()
                    .onGloballyPositioned { sheet.largeImage = it.boundsInRoot() }
                    .swipeSongs(enabled = panel == PlayerPanel.Artwork, player::previous, player::next),
            )
        }
        AnimatedContent(
            panel,
            Modifier.enterWith(sheet, 0.dp),
            transitionSpec = {
                (fadeIn(tween(200)) + scaleIn(Motion.Settle, initialScale = 0.94f)) togetherWith fadeOut(tween(110))
            },
            label = "panel",
        ) { shown ->
            when (shown) {
                PlayerPanel.Artwork -> Spacer(Modifier.fillMaxSize())
                PlayerPanel.Lyrics -> Box(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp).glass(),
                ) { LyricsView(song) }
                PlayerPanel.Queue -> Box(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp).glass(),
                ) { QueueView() }
            }
        }
    }
}

@Composable
private fun PlayerControls(
    song: Song,
    forward: Boolean,
    sheet: MorphSheetState,
    beat: () -> Float,
    panel: PlayerPanel,
    onPanel: (PlayerPanel) -> Unit,
    modifier: Modifier,
) {
    Column(modifier.enterWith(sheet, 70.dp)) {
        SongInfo(song, forward)
        SeekBar(song, sheet, beat, onSeek = LocalPlayer.current::seekTo)
        Controls(beat)
        AppVolumeRow()

        Row(
            Modifier
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .fillMaxWidth()
                .glass(radius = 28.dp)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            PanelToggle(Icons.Rounded.Lyrics, "Lirik", panel == PlayerPanel.Lyrics) {
                onPanel(if (panel == PlayerPanel.Lyrics) PlayerPanel.Artwork else PlayerPanel.Lyrics)
            }
            PanelToggle(Icons.AutoMirrored.Rounded.QueueMusic, "Antrean", panel == PlayerPanel.Queue) {
                onPanel(if (panel == PlayerPanel.Queue) PlayerPanel.Artwork else PlayerPanel.Queue)
            }
        }
    }
}

/** Geser sampul ke kiri untuk lagu berikutnya, ke kanan untuk sebelumnya. */
@Composable
private fun Modifier.swipeSongs(enabled: Boolean, previous: () -> Unit, next: () -> Unit): Modifier {
    if (!enabled) return this
    return pointerInput(Unit) {
        var moved = 0f
        detectHorizontalDragGestures(
            onDragStart = { moved = 0f },
            onDragEnd = {
                if (moved < -48.dp.toPx()) next() else if (moved > 48.dp.toPx()) previous()
            },
        ) { change, amount ->
            change.consume()
            moved += amount
        }
    }
}

@Composable
private fun SongInfo(song: Song, forward: Boolean) {
    val repository = LocalRepository.current
    val scope = rememberCoroutineScope()
    val liked by remember(song.id) { repository.isLiked(song.id) }.collectAsState(initial = false)

    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SongTextTransition(song, forward, Modifier.weight(1f)) { shown ->
            Column(Modifier.fillMaxWidth()) {
                Text(
                    shown.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    shown.artist,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = { scope.launch { repository.setLiked(song, !liked) } }) {
            Icon(
                if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = if (liked) "Hapus dari favorit" else "Tambah ke favorit",
                tint = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun SeekBar(song: Song, sheet: MorphSheetState, beat: () -> Float, onSeek: (Long) -> Unit) {
    val visible by remember(sheet) { derivedStateOf { sheet.progress > 0f } }
    val playback by rememberPlaybackPosition(active = visible)
    val isPlaying by LocalPlayer.current.isPlaying.collectAsState()
    var dragging by remember(song.id) { mutableStateOf<Float?>(null) }
    val duration = playback.duration

    Column(Modifier.padding(horizontal = 24.dp)) {
        BeatSeekBar(
            fraction = { dragging ?: playback.fraction },
            beat = beat,
            playing = isPlaying,
            enabled = duration > 0,
            seed = song.id.hashCode(),
            onScrub = { dragging = it },
            onScrubEnd = {
                dragging?.let { onSeek((it * duration).toLong()) }
                dragging = null
            },
            onScrubCancel = { dragging = null },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val shown = dragging?.let { (it * duration).toLong() } ?: playback.position
            Text(formatDuration(shown / 1000), style = MaterialTheme.typography.bodySmall)
            Text(
                if (duration > 0) formatDuration(duration / 1000) else "--:--",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Controls(beat: () -> Float) {
    val player = LocalPlayer.current
    val isPlaying by player.isPlaying.collectAsState()
    val isBuffering by player.isBuffering.collectAsState()
    val shuffle by player.shuffle.collectAsState()
    val smart by SmartShuffle.enabled.collectAsState()
    val context = LocalContext.current
    val repeatMode by player.repeatMode.collectAsState()
    val error by player.error.collectAsState()
    val waitingForNetwork by PlaybackStatus.waitingForNetwork.collectAsState()
    val skipped by PlaybackStatus.skipped.collectAsState()

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Ketuk berulang: acak mati → acak antrean → acak pintar → acak mati.
        IconButton(onClick = {
            val message = when {
                smart -> {
                    SmartShuffle.set(context, false)
                    player.setShuffle(false)
                    "Acak mati"
                }
                shuffle -> {
                    player.setShuffle(false)
                    SmartShuffle.set(context, true)
                    "Acak pintar: lagu berikutnya campuran riwayat, favorit & lagu terkait"
                }
                else -> {
                    player.setShuffle(true)
                    "Acak antrean"
                }
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }) {
            Icon(
                if (smart) Icons.Rounded.AutoAwesome else Icons.Rounded.Shuffle,
                when {
                    smart -> "Acak pintar"
                    shuffle -> "Acak antrean"
                    else -> "Acak mati"
                },
                tint = if (shuffle || smart) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = player::previous, Modifier.size(56.dp)) {
            Icon(Icons.Rounded.SkipPrevious, "Sebelumnya", Modifier.size(36.dp))
        }
        PlayButton(isPlaying, isBuffering && !isPlaying, beat, onClick = player::togglePlayPause)
        IconButton(onClick = player::next, Modifier.size(56.dp)) {
            Icon(Icons.Rounded.SkipNext, "Berikutnya", Modifier.size(36.dp))
        }
        IconButton(onClick = player::cycleRepeat) {
            Icon(
                if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                "Ulangi",
                tint = if (repeatMode != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    error?.let {
        Text(
            "$it — ketuk tombol putar untuk mencoba lagi.",
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
    }
    val status = if (waitingForNetwork && isBuffering) {
        "Menunggu koneksi internet…"
    } else {
        skipped
    }
    status?.let {
        Text(
            it,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        )
    }
}

/** Tombol kaca yang berdenyut bersama bass dan memancarkan cincin cahaya saat ditekan. */
@Composable
private fun PlayButton(playing: Boolean, loading: Boolean, beat: () -> Float, onClick: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ring = remember { Animatable(1f) }
    val bounce = rememberPressBounce()
    val accent = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .size(76.dp)
            .drawBehind {
                val t = ring.value
                if (t >= 1f) return@drawBehind
                for (delay in floatArrayOf(0f, 0.16f)) {
                    val k = (t - delay) / (1 - delay)
                    if (k <= 0f) continue
                    drawCircle(
                        accent,
                        radius = (38 + k * 118).dp.toPx(),
                        alpha = (1 - k) * 0.7f,
                        style = Stroke((1 + 9 * (1 - k)).dp.toPx()),
                    )
                }
            }
            .graphicsLayer {
                val scale = 1 + 0.05f * beat() + 0.03f * bounce.value
                scaleX = scale
                scaleY = scale
            }
            .glass(radius = 38.dp, tint = 0.15f, glow = { 0.28f * beat() })
            .clickable(remember { MutableInteractionSource() }, indication = null) {
                bounce.kick()
                scope.launch {
                    ring.snapTo(0f)
                    ring.animateTo(1f, tween(1000, easing = LinearOutSlowInEasing))
                }
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(
                Modifier.size(32.dp),
                color = MaterialTheme.colorScheme.onSurface,
                strokeWidth = 3.dp,
            )
        } else {
            PlayPauseIcon(playing, MaterialTheme.colorScheme.onSurface, Modifier.size(42.dp))
        }
    }
}

/** Volume khusus Nautify. Tidak mengubah volume media HP, dan tombol volume HP tidak menggesernya. */
@Composable
private fun AppVolumeRow() {
    val level by AppVolume.level.collectAsState()
    val percent = (level * 100).roundToInt()
    // Ketuk ikon: senyap, ketuk lagi: kembali ke volume sebelumnya.
    var beforeMute by rememberSaveable { mutableFloatStateOf(1f) }

    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = {
            if (level > 0f) {
                beforeMute = level
                AppVolume.set(0f)
            } else {
                AppVolume.set(beforeMute)
            }
        }) {
            Icon(
                if (percent == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                if (percent == 0) "Bunyikan Nautify" else "Senyapkan Nautify",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Volume aplikasi", style = MaterialTheme.typography.labelMedium)
                Text("$percent%", style = MaterialTheme.typography.labelMedium)
            }
            Slider(
                value = level,
                onValueChange = AppVolume::set,
                modifier = Modifier.height(32.dp).semantics { contentDescription = "Volume aplikasi" },
            )
        }
    }
}

@Composable
private fun PanelToggle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick) {
        Icon(
            icon,
            label,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun QueueView() {
    val player = LocalPlayer.current
    val queue by player.queue.collectAsState()
    val currentIndex by player.currentIndex.collectAsState()
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) {
        if (currentIndex > 0) listState.scrollToItem(currentIndex)
    }

    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        itemsIndexed(queue, key = { index, song -> "$index-${song.id}" }) { index, song ->
            SongRow(
                song = song,
                isCurrent = index == currentIndex,
                onClick = { player.skipTo(index) },
                extraMenu = listOf(
                    MenuAction("Hapus dari antrean", Icons.Rounded.Close) { player.removeFromQueue(index) },
                ),
            )
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

/** Menampilkan kecepatan/nada yang sedang aktif, misalnya "0.85x · −3". */
@Composable
private fun TempoChip(onClick: () -> Unit) {
    val settings by AudioSettingsStore.settings.collectAsState()
    if (!settings.isTempoModified) return
    val pitch = settings.pitchSemitones
    val label = buildString {
        append("%.2fx".format(settings.speed))
        if (pitch != 0f) append(" · ").append(if (pitch > 0) "+" else "−").append("%.1f".format(kotlin.math.abs(pitch)).removeSuffix(".0"))
    }
    Text(
        label,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier
            .glass(radius = 12.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}
