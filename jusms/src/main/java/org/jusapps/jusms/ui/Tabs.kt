package org.jusapps.jusms.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/** The app's four places, along the bottom. */
object Tabs {
    data class Tab(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

    val all = listOf(
        Tab("inbox", "Messages", Icons.Outlined.Forum, Icons.Filled.Forum),
        Tab("due", "Due", Icons.Outlined.EventNote, Icons.Filled.EventNote),
        Tab("money", "Money", Icons.Outlined.AccountBalanceWallet, Icons.Filled.AccountBalanceWallet),
        Tab("settings", "Settings", Icons.Outlined.Settings, Icons.Filled.Settings),
    )
    val routes = all.map { it.route }.toSet()

    /** The bar: 42 + 16 on the golden scale. Slim enough to float, tall enough to hit. */
    val BarHeight: Dp = Space.xxl + Space.l

    /** Room a tab's list leaves at its end so its last row clears the floating bar. */
    val Clearance: Dp = BarHeight + Space.m + Space.l
}

/**
 * Extra room at the bottom of a tab's scrolling content, for the bar that
 * floats over it (0 on screens without the bar).
 */
val LocalBarClearance = compositionLocalOf { 0.dp }

/**
 * The bottom bar: a floating surface (see [Surfaces]), the same as the
 * message toolbar and menus: their colour and hairline edge, no shadow. It
 * floats over the content, which scrolls on behind it, lightly blurred. The
 * chosen place is the app's selection colour, as on a chosen filter pill,
 * with its name; it widens as you move to it, and the others are icons.
 * Tabs give under the finger and the chosen icon pops. A tick on every
 * change; Due shows how many bills need attention.
 */
@Composable
fun AppNavigationBar(
    current: String?,
    dueSoon: Int,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit,
) {
    val tap = rememberTap()
    val level = SurfaceLevel.Floating
    val shape = Surfaces.shape(level)
    val fill = Surfaces.color(level)
    val edge = Surfaces.edge(level)
    Box(
        modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = Space.xl, vertical = Space.m),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .widthIn(max = 440.dp).fillMaxWidth().height(Tabs.BarHeight)
                .clip(shape)
                // The floating colour, a touch see-through over a blur of what's behind;
                // solid where the phone can't blur.
                .hazeEffect(
                    hazeState,
                    HazeStyle(
                        backgroundColor = MaterialTheme.colorScheme.surface,
                        tint = HazeTint(fill.copy(alpha = 0.9f)),
                        blurRadius = 20.dp,
                        noiseFactor = 0f,
                        fallbackTint = HazeTint(fill),
                    ),
                )
                .then(if (edge != null) Modifier.border(edge, shape) else Modifier)
                .padding(Space.xs + Space.hair)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tabs.all.forEach { t ->
                TabItem(t, selected = current == t.route, badge = if (t.route == "due") dueSoon else 0) {
                    tap.tap(); onSelect(t.route)
                }
            }
        }
    }
}

@Composable
private fun RowScope.TabItem(t: Tabs.Tab, selected: Boolean, badge: Int, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // The chosen tab takes more room, for its name.
    val weight by animateFloatAsState(if (selected) 2f else 1f, spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow), label = "weight")
    val shown by animateFloatAsState(if (selected) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "pill")
    val press by animateFloatAsState(if (pressed) 0.92f else 1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium), label = "press")
    val ink by animateColorAsState(if (selected) Selection.content else Surfaces.mutedColor(), label = "ink")
    // The icon pops when its tab is chosen (not when the screen first shows).
    val pop = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(selected) {
        if (selected && !first) { pop.snapTo(0.8f); pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium)) }
        first = false
    }
    val chosen = Selection.container
    Box(
        Modifier.weight(weight).fillMaxHeight()
            .graphicsLayer { scaleX = press; scaleY = press }
            // The chosen tab's pill: flat, in the selection colour.
            .drawBehind {
                if (shown > 0.01f) drawRoundRect(chosen, cornerRadius = CornerRadius(size.height / 2, size.height / 2), alpha = shown)
            }
            .clip(CircleShape)
            .then(if (selected) Modifier else Modifier.semantics { contentDescription = t.label })
            .selectable(selected = selected, interactionSource = interaction, indication = ripple(), role = Role.Tab, onClick = { if (!selected) onClick() }),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BadgedBox(badge = { if (badge > 0) Badge { Text(badge.toString()) } }) {
                Icon(
                    if (selected) t.selectedIcon else t.icon, null, tint = ink,
                    modifier = Modifier.size(Space.l + Space.s).graphicsLayer { scaleX = pop.value; scaleY = pop.value },
                )
            }
            AnimatedVisibility(
                visible = selected,
                enter = fadeIn() + expandHorizontally(expandFrom = Alignment.Start),
                exit = fadeOut() + shrinkHorizontally(shrinkTowards = Alignment.Start),
            ) {
                Text(t.label, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1, modifier = Modifier.padding(start = Space.s))
            }
        }
    }
}
