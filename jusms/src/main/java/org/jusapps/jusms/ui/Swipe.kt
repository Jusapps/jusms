package org.jusapps.jusms.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** What a swipe on a conversation in the list does. */
enum class ConvSwipe(val label: String, val icon: ImageVector?) {
    Archive("Archive", Icons.Outlined.Archive),
    Delete("Delete", Icons.Outlined.Delete),
    Read("Mark as read", Icons.Outlined.DoneAll),
    Pin("Pin or unpin", Icons.Outlined.PushPin),
    Block("Block", Icons.Outlined.Block),
    None("Nothing", null),
}

/** What a swipe on one message card in a conversation does. */
enum class MessageSwipe(val label: String, val icon: ImageVector?) {
    Star("Star or unstar", Icons.Outlined.StarOutline),
    Copy("Copy text", Icons.Outlined.ContentCopy),
    Share("Share", Icons.Outlined.Share),
    Category("Change category", Icons.Outlined.Label),
    Delete("Delete", Icons.Outlined.Delete),
    None("Nothing", null),
}

/**
 * The swipe settings, as Compose state so a change in Settings shows at
 * once. Right means a swipe from left to right (mirrored in right-to-left
 * languages, as the gesture follows the reading direction).
 */
object SwipePrefs {
    private var loaded = false
    var convRight by mutableStateOf(ConvSwipe.Archive); private set
    var convLeft by mutableStateOf(ConvSwipe.Archive); private set
    var messageRight by mutableStateOf(MessageSwipe.Star); private set
    var messageLeft by mutableStateOf(MessageSwipe.Copy); private set

    private fun prefs(context: Context) = context.getSharedPreferences("swipe", Context.MODE_PRIVATE)

    fun load(context: Context): SwipePrefs {
        if (loaded) return this
        val p = prefs(context)
        convRight = runCatching { ConvSwipe.valueOf(p.getString("conv_right", null)!!) }.getOrDefault(ConvSwipe.Archive)
        convLeft = runCatching { ConvSwipe.valueOf(p.getString("conv_left", null)!!) }.getOrDefault(ConvSwipe.Archive)
        messageRight = runCatching { MessageSwipe.valueOf(p.getString("msg_right", null)!!) }.getOrDefault(MessageSwipe.Star)
        messageLeft = runCatching { MessageSwipe.valueOf(p.getString("msg_left", null)!!) }.getOrDefault(MessageSwipe.Copy)
        loaded = true
        return this
    }

    fun setConv(context: Context, right: Boolean, action: ConvSwipe) {
        if (right) convRight = action else convLeft = action
        prefs(context).edit().putString(if (right) "conv_right" else "conv_left", action.name).apply()
    }

    fun setMessage(context: Context, right: Boolean, action: MessageSwipe) {
        if (right) messageRight = action else messageLeft = action
        prefs(context).edit().putString(if (right) "msg_right" else "msg_left", action.name).apply()
    }
}

/** How one direction of a swipe looks and what it does. */
class SwipeSide(val label: String, val icon: ImageVector, val destructive: Boolean = false, val run: () -> Unit)

/**
 * A row that runs an action when dragged at least [Reach] of its width,
 * showing what it will do underneath, then springs back. Speed doesn't
 * count, only distance: a quick flick while scrolling never fires it. A
 * tick of haptics says the action is armed; dragging back disarms it.
 * A null side can't be swiped that way.
 */
@Composable
fun SwipeActions(
    right: SwipeSide?,
    left: SwipeSide?,
    enabled: Boolean = true,
    background: Color = MaterialTheme.colorScheme.surface,
    content: @Composable () -> Unit,
) {
    if (right == null && left == null) { content(); return }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var width by remember { mutableIntStateOf(0) }
    var dx by remember { mutableFloatStateOf(0f) }
    val armed = width > 0 && abs(dx) >= width * Reach
    var wasArmed by remember { mutableStateOf(false) }
    if (armed != wasArmed) {
        wasArmed = armed
        if (armed) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }
    val drag = rememberDraggableState { delta ->
        // Past the trigger point the row drags heavier.
        val next = dx + if (width > 0 && abs(dx) >= width * Reach) delta * 0.35f else delta
        dx = next.coerceIn(if (left != null) -width.toFloat() else 0f, if (right != null) width.toFloat() else 0f)
    }
    Box(Modifier.onSizeChanged { width = it.width }.clipToBounds()) {
        val side = if (dx > 0) right else if (dx < 0) left else null
        if (side != null) {
            val toEnd = dx > 0
            val bg = when {
                !armed -> AppTheme.colors.swipeIdle
                side.destructive -> AppTheme.colors.swipeDanger
                else -> AppTheme.colors.swipeArmed
            }
            val fg = when {
                !armed -> AppTheme.colors.onSwipeIdle
                side.destructive -> AppTheme.colors.onSwipeDanger
                else -> AppTheme.colors.onSwipeArmed
            }
            Row(
                Modifier.matchParentSize().background(bg).padding(horizontal = Space.xl),
                horizontalArrangement = if (toEnd) Arrangement.Start else Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(side.icon, null, tint = fg)
                Spacer(Modifier.width(Space.m))
                Text(side.label, style = MaterialTheme.typography.labelLarge, color = fg)
            }
        }
        Box(
            Modifier
                .offset { IntOffset(dx.roundToInt(), 0) }
                .draggable(
                    drag, Orientation.Horizontal, enabled = enabled,
                    onDragStopped = {
                        // Read now, not at the last recomposition.
                        val fire = if (width > 0 && abs(dx) >= width * Reach) (if (dx > 0) right else left) else null
                        scope.launch { animate(dx, 0f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { v, _ -> dx = v } }
                        fire?.run?.invoke()
                    },
                )
                .background(background),
        ) { content() }
    }
}

/** How far, as a share of the row's width, a swipe must go to act. */
private const val Reach = 0.45f
