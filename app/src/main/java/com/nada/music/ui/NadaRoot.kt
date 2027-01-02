package com.nada.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.nada.music.ui.components.MiniPlayer
import com.nada.music.ui.effects.EffectsScreen
import com.nada.music.ui.glass.AmbientBackground
import com.nada.music.ui.glass.GlassBackdrop
import com.nada.music.ui.glass.glassBackdrop
import com.nada.music.ui.glass.rememberArtworkColors
import com.nada.music.ui.glass.rememberGlassBackdrop
import com.nada.music.ui.home.HomeScreen
import com.nada.music.ui.library.LibraryScreen
import com.nada.music.ui.library.PlaylistScreen
import com.nada.music.ui.motion.MorphSheetState
import com.nada.music.ui.motion.Motion
import com.nada.music.ui.motion.placeIf
import com.nada.music.ui.motion.rememberMorphSheetState
import com.nada.music.ui.player.PlayerScreen
import com.nada.music.ui.player.TravellingCover
import com.nada.music.ui.player.rememberBeat
import com.nada.music.ui.player.rememberSongDirection
import com.nada.music.ui.search.SearchScreen
import com.nada.music.ui.sleep.SleepScreen
import com.nada.music.ui.sleep.SleepSheetState

private object Routes {
    const val HOME = "home"
    const val SEARCH = "search"
    const val LIBRARY = "library"
    const val PLAYLIST = "playlist/{id}"
    fun playlist(id: Long) = "playlist/$id"
}

private val tabs = listOf(
    Tab(Routes.HOME, "Beranda", Icons.Rounded.Home),
    Tab(Routes.SEARCH, "Cari", Icons.Rounded.Search),
    Tab(Routes.LIBRARY, "Pustaka", Icons.Rounded.LibraryMusic),
)

@Composable
fun NadaRoot(openPlayerRequest: MutableState<Boolean>) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val player = LocalPlayer.current
    val currentSong by player.currentSong.collectAsState()
    val currentIndex by player.currentIndex.collectAsState()
    val forward = rememberSongDirection(currentSong, currentIndex)
    val artworkColors = rememberArtworkColors(currentSong?.thumbnailUrl)
    val density = LocalDensity.current
    var dockHeightPx by remember { mutableIntStateOf(0) }
    var screenHeightPx by remember { mutableIntStateOf(1) }

    val sheet = rememberMorphSheetState()
    val dock = rememberDockState(sheet)
    val backdrop = rememberGlassBackdrop()
    var effectsOpen by remember { mutableStateOf(false) }
    val sleep = remember { SleepSheetState() }
    // Dibuka lagi setelah layar diputar, begitu lagunya diketahui.
    var reopenPlayer by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(openPlayerRequest.value, currentSong != null) {
        if (openPlayerRequest.value && currentSong != null) {
            openPlayerRequest.value = false
            sheet.open()
        }
    }
    LaunchedEffect(currentSong != null) {
        dock.hasMini = currentSong != null
        if (currentSong == null) {
            effectsOpen = false
            sleep.close()
            sheet.reset()
        } else {
            if (reopenPlayer) sheet.open()
            snapshotFlow { sheet.isOpen }.collect { reopenPlayer = it }
        }
    }

    // Keyboard layar Cari tidak boleh ikut menutupi pemutar.
    val focus = LocalFocusManager.current
    LaunchedEffect(sheet.isOpen) { if (sheet.isOpen) focus.clearFocus() }

    // Link yang dibagikan dari aplikasi lain dibuka di layar Cari.
    val sharedLink by SharedLink.pending.collectAsState()
    LaunchedEffect(sharedLink) {
        if (sharedLink == null) return@LaunchedEffect
        effectsOpen = false
        sleep.close()
        if (sheet.isOpen) sheet.close()
        if (nav.currentDestination?.route != Routes.SEARCH) nav.switchTab(Routes.SEARCH)
    }

    // Daftar lagu bisa digulir sampai ke bawah dock, tapi item terakhir tidak tertutup.
    val listPadding = PaddingValues(bottom = with(density) { dockHeightPx.toDp() } + 8.dp)
    val selectedTab = tabs.indexOfFirst { tab ->
        backStack?.destination?.hierarchy?.any { it.route == tab.route } == true
    }.takeIf { it >= 0 } ?: if (route == Routes.PLAYLIST) 2 else 0

    // Urutan tumpukan: isi layar → kaca → isi pemutar → kilau kaca → ikon dock → sampul → efek → timer tidur.
    Box(Modifier.fillMaxSize().onSizeChanged { screenHeightPx = it.height }) {
        BehindSheet(sheet, backdrop) {
            AmbientBackground(artworkColors)
            NavHost(
                navController = nav,
                startDestination = Routes.HOME,
                modifier = Modifier.fillMaxSize(),
                enterTransition = { fadeIn(tween(200)) + scaleIn(Motion.Settle, initialScale = 0.94f) },
                exitTransition = { fadeOut(tween(110)) },
            ) {
                composable(Routes.HOME) {
                    HomeScreen(onOpenSearch = { nav.switchTab(Routes.SEARCH) }, contentPadding = listPadding)
                }
                composable(Routes.SEARCH) { SearchScreen(contentPadding = listPadding) }
                composable(Routes.LIBRARY) {
                    LibraryScreen(
                        onOpenPlaylist = { nav.navigate(Routes.playlist(it)) },
                        contentPadding = listPadding,
                    )
                }
                composable(
                    Routes.PLAYLIST,
                    arguments = listOf(navArgument("id") { type = NavType.LongType }),
                ) { entry ->
                    PlaylistScreen(
                        playlistId = entry.arguments?.getLong("id") ?: return@composable,
                        onBack = { nav.popBackStack() },
                        contentPadding = listPadding,
                    )
                }
            }
        }

        DockBackdrop(dock, backdrop)
        val isPlaying by player.isPlaying.collectAsState()
        val beat = rememberBeat(active = sheet.isOpen && !effectsOpen && !sleep.covers && currentSong != null, playing = isPlaying)
        val coverShowing = remember { mutableFloatStateOf(1f) }
        currentSong?.let { song ->
            Box(Modifier.placeIf { !sleep.covers }) {
                PlayerScreen(
                    song = song,
                    forward = forward,
                    colors = artworkColors,
                    sheet = sheet,
                    covered = effectsOpen || sleep.isOpen,
                    screenHeight = screenHeightPx.toFloat(),
                    beat = beat::floatValue,
                    sleep = sleep,
                    onCoverShowing = { coverShowing.floatValue = it },
                    onOpenEffects = { effectsOpen = true },
                )
            }
        }
        DockLight(dock, selectedTab)
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .onSizeChanged { dockHeightPx = it.height }
                // Selebihnya sudah pudar: jangan sampai menghalangi tombol layar pemutar.
                .placeIf { sheet.progress < 0.6f },
        ) {
            currentSong?.let { song ->
                MiniPlayer(song, forward, sheet, dock.miniBounce, screenHeightPx.toFloat())
                Spacer(Modifier.height(10.dp))
            }
            DockTabs(dock, tabs, selectedTab) { nav.switchTab(it.route) }
        }
        currentSong?.let {
            Box(Modifier.placeIf { !sleep.covers }) {
                TravellingCover(sheet, it, forward, coverShowing::floatValue, beat::floatValue)
            }
        }

        // Baru didaftarkan saat terbuka, supaya menang atas tombol kembali milik layar di baliknya.
        if (sheet.isOpen) BackHandler { sheet.close() }
        AnimatedVisibility(
            visible = effectsOpen,
            // Sentuhan di sela-sela kartu tidak boleh tembus ke layar pemutar.
            modifier = Modifier.pointerInput(Unit) {},
            enter = slideInVertically(spring(dampingRatio = 0.9f, stiffness = 260f)) { it },
            exit = slideOutVertically(spring(stiffness = 300f)) { it },
        ) {
            BackHandler { effectsOpen = false }
            EffectsScreen(colors = artworkColors, onClose = { effectsOpen = false })
        }
        SleepScreen(sleep, artworkColors)
    }
}

/**
 * Isi utama di balik kaca. Mengecil dan meredup saat pemutar dibuka, lalu tidak digambar sama
 * sekali setelah tertutup penuh. Selama tertutup, isinya juga disembunyikan dari pembaca layar.
 */
@Composable
private fun BehindSheet(sheet: MorphSheetState, backdrop: GlassBackdrop, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().glassBackdrop(backdrop) { sheet.progress < 1f }) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (sheet.isOpen) Modifier.clearAndSetSemantics {} else Modifier)
                .drawWithContent {
                    drawContent()
                    val dim = 0.4f * sheet.progress.coerceIn(0f, 1f)
                    if (dim > 0f) drawRect(Color.Black, alpha = dim)
                }
                .graphicsLayer {
                    val scale = 1 - 0.05f * sheet.progress.coerceIn(0f, 1f)
                    scaleX = scale
                    scaleY = scale
                },
            content = content,
        )
    }
}

private fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
