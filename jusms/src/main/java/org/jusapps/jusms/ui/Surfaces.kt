package org.jusapps.jusms.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/**
 * What a container is, which decides how it looks. Every surface in the app
 * picks one of these instead of choosing its own colour, edge and shadow,
 * so the app reads as one piece and a theme change reaches everything.
 */
enum class SurfaceLevel {
    /** Grouped content on a page: settings groups, Money's sections. */
    Card,
    /** The card that leads its page: the month's figures, the bills summary. */
    Feature,
    /** Over content: the bottom bar, the message toolbar, menus, a bubble's bell. */
    Floating,
    /** Dialogs, over a scrim. */
    Dialog,
}

/**
 * The app's surfaces in one place. No drop shadows: a surface stands out by
 * its tone (the higher the level, the stronger the tint), and one that floats
 * over content gets a hairline edge so it stays distinct on any background,
 * in light and dark alike.
 */
object Surfaces {
    val Hairline = 1.dp

    @Composable @ReadOnlyComposable
    fun color(level: SurfaceLevel): Color = when (level) {
        SurfaceLevel.Card -> MaterialTheme.colorScheme.surfaceContainerLow
        SurfaceLevel.Feature -> MaterialTheme.colorScheme.surfaceContainer
        SurfaceLevel.Floating -> AppTheme.colors.toolbar
        SurfaceLevel.Dialog -> MaterialTheme.colorScheme.surfaceContainerHigh
    }

    @Composable @ReadOnlyComposable
    fun contentColor(level: SurfaceLevel): Color = when (level) {
        SurfaceLevel.Floating -> AppTheme.colors.onToolbar
        else -> MaterialTheme.colorScheme.onSurface
    }

    /** Quieter content on a surface: unchosen icons, secondary lines. */
    @Composable @ReadOnlyComposable
    fun mutedColor(): Color = MaterialTheme.colorScheme.onSurfaceVariant

    /** The edge: a hairline on floating surfaces, none on the rest. */
    @Composable @ReadOnlyComposable
    fun edge(level: SurfaceLevel): BorderStroke? = when (level) {
        SurfaceLevel.Floating -> BorderStroke(Hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
        else -> null
    }

    @Composable @ReadOnlyComposable
    fun shape(level: SurfaceLevel): Shape = when (level) {
        SurfaceLevel.Card, SurfaceLevel.Feature -> MaterialTheme.shapes.large
        SurfaceLevel.Floating -> CircleShape
        SurfaceLevel.Dialog -> MaterialTheme.shapes.extraLarge
    }
}

/**
 * What's chosen, everywhere it shows: a filter pill, the current tab, a
 * picked option. One colour pair, the theme's accent.
 */
object Selection {
    val container: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
    val content: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimary
}

/** A surface of one [level]: its colour, edge and shape, never a shadow. */
@Composable
fun AppSurface(
    level: SurfaceLevel,
    modifier: Modifier = Modifier,
    shape: Shape = Surfaces.shape(level),
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = Surfaces.color(level),
        contentColor = Surfaces.contentColor(level),
        border = Surfaces.edge(level),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        content = content,
    )
}

/** Every drop-down menu: a floating surface, like the toolbar and the bottom bar. */
@Composable
fun AppDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        offset = offset,
        shape = MaterialTheme.shapes.large,
        containerColor = Surfaces.color(SurfaceLevel.Floating),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = Surfaces.edge(SurfaceLevel.Floating),
        content = content,
    )
}
