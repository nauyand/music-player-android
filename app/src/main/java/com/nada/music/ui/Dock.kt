package com.nada.music.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nada.music.ui.glass.GlassBackdrop
import com.nada.music.ui.glass.GlassLightAngle
import com.nada.music.ui.glass.GlassPane
import com.nada.music.ui.glass.rememberGlassPainter
import com.nada.music.ui.motion.MorphSheetState
import com.nada.music.ui.motion.Motion
import com.nada.music.ui.motion.OnChange
import com.nada.music.ui.motion.PressBounce
import com.nada.music.ui.motion.ramp
import com.nada.music.ui.motion.rememberPressBounce

data class Tab(val route: String, val label: String, val icon: ImageVector)

/** Letak dan gerakan bilah kaca di bawah layar: mini player dan bilah tab. */
@Stable
class DockState internal constructor(
    val sheet: MorphSheetState,
    val miniBounce: PressBounce,
    val barBounce: PressBounce,
    internal val pop: Animatable<Float, AnimationVector1D>,
) {
    internal var bar by mutableStateOf(Rect.Zero)
    internal var selectedTab by mutableStateOf(Rect.Zero)
    var hasMini by mutableStateOf(false)

    /** Bilah tab turun keluar layar saat pemutar dibuka. */
    internal fun Density.drop(): Float = ramp(0f, 0.6f, sheet.progress) * 170.dp.toPx()

    /** Mini player, yang memuai menjadi layar pemutar. */
    internal fun DrawScope.miniPane(): GlassPane? {
        if (!hasMini || sheet.bar.isEmpty) return null
        val p = sheet.progress
        val stretch = miniBounce.value.dp.toPx() * (1 - p.coerceIn(0f, 1f))
        val rect = sheet.rect(size)
        return GlassPane(
            Rect(rect.left - stretch, rect.top - stretch * 0.6f, rect.right + stretch, rect.bottom + stretch * 0.6f),
            sheet.radius(27.dp.toPx(), 44.dp.toPx()),
            amount = 1 - ramp(0.55f, 0.95f, p),
        )
    }

    internal fun DrawScope.barPane(): GlassPane? {
        if (bar.isEmpty) return null
        val amount = 1 - ramp(0.3f, 0.7f, sheet.progress)
        if (amount <= 0f) return null
        val stretch = barBounce.value.dp.toPx()
        val y = drop()
        return GlassPane(
            Rect(bar.left - stretch, bar.top + y - stretch * 0.6f, bar.right + stretch, bar.bottom + y + stretch * 0.6f),
            32.dp.toPx(),
            amount,
        )
    }

    /** Sesaat setelah disentuh, mini player dan bilah tab menyatu seperti dua tetes air. */
    internal fun DrawScope.merge(): Float {
        val p = sheet.progress
        return 70.dp.toPx() * ramp(0f, 0.12f, p) * (1 - ramp(0.35f, 0.6f, p))
    }
}

@Composable
fun rememberDockState(sheet: MorphSheetState): DockState {
    val mini = rememberPressBounce()
    val bar = rememberPressBounce()
    return remember(sheet) { DockState(sheet, mini, bar, Animatable(1f)) }
}

/** Latar kaca yang membiaskan isi layar. Diletakkan di bawah isi pemutar. */
@Composable
fun DockBackdrop(dock: DockState, backdrop: GlassBackdrop) {
    val painter = rememberGlassPainter(refracts = true)
    Canvas(Modifier.fillMaxSize()) {
        // Setelah 0,45 isi pemutar sudah menutupi kacanya, jadi pembiasan tidak perlu dihitung.
        if (dock.sheet.progress >= 0.45f) return@Canvas
        with(dock) {
            val mini = miniPane()
            val bar = barPane()
            with(painter) { drawBackdrop(backdrop, mini ?: bar ?: return@Canvas, bar.takeIf { mini != null }, merge()) }
        }
    }
}

/** Kilau, bayangan, dan penanda tab. Diletakkan di atas isi pemutar. */
@Composable
fun DockLight(dock: DockState, tabIndex: Int) {
    val glass = rememberGlassPainter()
    val marker = rememberGlassPainter()
    // Arah cahaya ikut bergeser sedikit saat berpindah tab atau membuka pemutar, jadi kilaunya hidup.
    val sway by animateFloatAsState(tabIndex * 0.22f, Motion.Settle, label = "sway")
    Canvas(Modifier.fillMaxSize()) {
        if (dock.sheet.progress >= 1f) return@Canvas
        with(dock) {
            val mini = miniPane()
            val bar = barPane()
            // Sudah pudar seluruhnya: hemat satu lapis shader selayar penuh.
            if (bar == null && (mini == null || mini.amount <= 0f)) return@Canvas
            val angle = GlassLightAngle + sway + sheet.progress * 0.5f
            with(glass) { drawLight(mini ?: bar ?: return@Canvas, bar.takeIf { mini != null }, merge(), angle = angle) }
            if (bar != null && !selectedTab.isEmpty) {
                val scale = pop.value
                val slot = selectedTab
                val half = Size(slot.width / 2 * scale, slot.height / 2 * scale)
                val center = slot.center.copy(y = slot.center.y + drop())
                // Pantulannya tidak pernah keluar dari bilah.
                val rect = Rect(
                    maxOf(center.x - half.width, bar.rect.left + 3.dp.toPx()),
                    maxOf(center.y - half.height, bar.rect.top + 3.dp.toPx()),
                    minOf(center.x + half.width, bar.rect.right - 3.dp.toPx()),
                    minOf(center.y + half.height, bar.rect.bottom - 3.dp.toPx()),
                )
                val amount = (scale * 1.4f).coerceIn(0f, 1f) * bar.amount
                with(marker) { drawLight(GlassPane(rect, 26.dp.toPx(), amount * 0.8f), tint = 0.17f, angle = angle) }
            }
        }
    }
}

/** Ikon tab. Penandanya muncul membal di tab baru, dan ikonnya melompat. */
@Composable
fun DockTabs(dock: DockState, tabs: List<Tab>, selected: Int, onSelect: (Tab) -> Unit) {
    OnChange(selected) {
        dock.pop.snapTo(0.2f)
        dock.pop.animateTo(1f, Motion.Pop)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .onGloballyPositioned { dock.bar = it.boundsInRoot() }
            .pointerInput(dock) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    dock.barBounce.kick()
                }
            }
            .padding(6.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEachIndexed { index, tab ->
            DockTab(dock, tab, index == selected, Modifier.weight(1f)) { onSelect(tab) }
        }
    }
}

@Composable
private fun DockTab(dock: DockState, tab: Tab, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val density = LocalDensity.current
    val jump = remember { Animatable(0f) }
    OnChange(selected) {
        if (selected) jump.animateTo(0f, Motion.Jump, initialVelocity = with(density) { -190.dp.toPx() })
    }
    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
    Box(
        modifier
            .fillMaxHeight()
            .then(if (selected) Modifier.onGloballyPositioned { dock.selectedTab = it.boundsInRoot() } else Modifier)
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .semantics {
                role = Role.Tab
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.graphicsLayer {
                translationY = with(dock) { drop() }
                alpha = 1 - ramp(0.2f, 0.6f, dock.sheet.progress)
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(tab.icon, null, Modifier.graphicsLayer { translationY = jump.value }, tint = color)
            Text(
                tab.label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = color,
            )
        }
    }
}
