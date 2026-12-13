package org.jusapps.jusms.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/** One action of a [FloatingToolbar]. [labelled]: shows its name beside the icon (the main action). */
class ToolAction(
    val icon: ImageVector,
    val label: String,
    val labelled: Boolean = false,
    val destructive: Boolean = false,
    val run: () -> Unit,
)

/**
 * A floating pill of actions, shaped like Android's own text-selection
 * toolbar but in the app's colours: the main action named, the rest as
 * icons, and a ⋮ that turns the pill into a list of the less common ones.
 * Place it in a box covering what it acts on (a message): it sits above or
 * below that, never over it. Dismissed by a tap outside or Back.
 */
@Composable
fun FloatingToolbar(
    actions: List<ToolAction>,
    onDismiss: () -> Unit,
    overflow: List<ToolAction> = emptyList(),
    /** Shown at the top of the overflow list (who a message is from...). */
    header: (@Composable () -> Unit)? = null,
) {
    val gap = with(LocalDensity.current) { 12.dp.roundToPx() }
    val margin = with(LocalDensity.current) { 8.dp.roundToPx() }
    val position = remember(gap, margin) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                // Centred on the anchor (the whole message), never over it:
                // above it if there's room under the app bar, else below it;
                // only a message taller than the screen gets covered.
                val x = (anchorBounds.center.x - popupContentSize.width / 2)
                    .coerceIn(margin, (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin))
                val above = anchorBounds.top - popupContentSize.height - gap
                val below = anchorBounds.bottom + gap
                val top = margin * 14
                val y = when {
                    above >= top -> above
                    below + popupContentSize.height <= windowSize.height - margin * 6 -> below
                    else -> top
                }
                return IntOffset(x, y)
            }
        }
    }
    var more by remember { mutableStateOf(false) }
    val container = AppTheme.colors.toolbar
    val content = AppTheme.colors.onToolbar
    val danger = AppTheme.colors.danger

    Popup(popupPositionProvider = position, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        // The pill's corners and size ease into the list, not jump.
        val corner by androidx.compose.animation.core.animateDpAsState(if (more) 16.dp else AppSize.bar / 2, tween(240), label = "corner")
        // A floating surface (see Surfaces): its colour and hairline edge, no shadow.
        Surface(
            shape = RoundedCornerShape(corner),
            color = Surfaces.color(SurfaceLevel.Floating),
            contentColor = Surfaces.contentColor(SurfaceLevel.Floating),
            border = Surfaces.edge(SurfaceLevel.Floating),
            shadowElevation = 0.dp,
            tonalElevation = 0.dp,
        ) {
            AnimatedContent(
                more,
                transitionSpec = {
                    (fadeIn(tween(180, delayMillis = 70)) togetherWith fadeOut(tween(90)))
                        .using(androidx.compose.animation.SizeTransform(clip = true) { _, _ -> tween(260, easing = androidx.compose.animation.core.FastOutSlowInEasing) })
                },
                label = "toolbar",
            ) { expanded ->
                if (!expanded) {
                    Row(Modifier.height(AppSize.bar).padding(horizontal = Space.hair), verticalAlignment = Alignment.CenterVertically) {
                        actions.forEach { a -> PillItem(a, if (a.destructive) danger else content) { onDismiss(); a.run() } }
                        if (overflow.isNotEmpty() || header != null) {
                            IconTip("More") {
                                Box(
                                    Modifier.size(AppSize.item).clip(RoundedCornerShape(AppSize.item / 2)).clickable(onClickLabel = "More") { more = true },
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Outlined.MoreVert, "More", Modifier.size(AppSize.icon)) }
                            }
                        }
                    }
                } else {
                    Column(Modifier.widthIn(min = 200.dp, max = 300.dp).heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(vertical = Space.xs)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = Space.xs, end = Space.m)) {
                            Box(
                                Modifier.size(AppSize.item).clip(RoundedCornerShape(AppSize.item / 2)).clickable(onClickLabel = "Back") { more = false },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", Modifier.size(AppSize.icon)) }
                            if (header != null) Box(Modifier.weight(1f)) { CompositionLocalProvider(LocalContentColor provides content) { header() } }
                        }
                        HorizontalDivider(color = content.copy(alpha = 0.12f))
                        overflow.forEach { a ->
                            Row(
                                Modifier.clickable { onDismiss(); a.run() }.padding(horizontal = Space.l).heightIn(min = AppSize.item).widthIn(min = 200.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val tint = if (a.destructive) danger else content
                                Icon(a.icon, null, Modifier.size(AppSize.icon), tint = tint)
                                Spacer(Modifier.width(AppSize.iconGap + Space.xs))
                                Text(a.label, color = tint, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PillItem(a: ToolAction, tint: Color, onClick: () -> Unit) {
    val body = @Composable {
        Row(
            Modifier.clip(RoundedCornerShape(AppSize.item / 2)).clickable(onClickLabel = a.label, onClick = onClick)
                .heightIn(min = AppSize.item).padding(horizontal = if (a.labelled) Space.m else Space.m)
                .semantics { contentDescription = a.label },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The main action's icon in the accent colour, as the system does.
            val accent = AppTheme.colors.toolbarAccent
            Icon(a.icon, null, Modifier.size(AppSize.icon), tint = if (a.labelled && !a.destructive) accent else tint)
            if (a.labelled) {
                Spacer(Modifier.width(AppSize.iconGap - Space.hair))
                Text(a.label, style = MaterialTheme.typography.labelLarge, color = tint, maxLines = 1)
            }
        }
    }
    if (a.labelled) body() else IconTip(a.label) { body() }
}
