package org.jusapps.jusms.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.launch

/*
 * The app's touch feedback, in one place so every screen feels the same. Two
 * kinds only:
 *
 * - Tap: the standard ripple and a light haptic tick; a long-press gets a
 *   stronger tick ([rememberTap], [feedbackClickable]).
 * - Beat: whatever a jump lands on (a fact, a pin, a search or list result, the
 *   first unread) hops up a little, twice, and settles ([rememberBeat]). Only
 *   that item moves (no scaling, which on a tall message reads as the whole
 *   screen zooming) and no colour, so it looks the same on every theme.
 */

/** Haptic ticks for taps and long-presses. */
class Tap internal constructor(private val haptics: HapticFeedback) {
    fun tap() = haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
    fun longPress() = haptics.performHapticFeedback(HapticFeedbackType.LongPress)
}

@Composable
fun rememberTap(): Tap {
    val haptics = LocalHapticFeedback.current
    return remember(haptics) { Tap(haptics) }
}

/** Clickable with the app's tap feedback: ripple and a tick (a stronger one on long-press). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.feedbackClickable(
    onClickLabel: String? = null,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    onClick: () -> Unit,
): Modifier {
    val tap = rememberTap()
    return combinedClickable(
        enabled = enabled,
        onClickLabel = onClickLabel,
        onLongClick = onLongClick?.let { long -> { tap.longPress(); long() } },
        onLongClickLabel = onLongClickLabel,
        onClick = { tap.tap(); onClick() },
    )
}

/** A beat's progress: [lift] is how far up the item is, in dp. */
@Stable
class Beat internal constructor() {
    internal val liftAnim = Animatable(0f)
    val lift: Float get() = liftAnim.value

    internal suspend fun play() {
        liftAnim.animateTo(-7f, tween(110))
        liftAnim.animateTo(0f, tween(120))
        liftAnim.animateTo(-4f, tween(90))
        liftAnim.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 700f))
    }
}

/**
 * Plays a beat when [trigger] becomes a new non-null value, and calls [onPlayed]
 * so the caller can retire the trigger: an item scrolled away and back (composed
 * again) then doesn't hop a second time. Give a token that changes on every
 * jump, so landing on the same item again replays it.
 */
@Composable
fun rememberBeat(trigger: Any?, onPlayed: () -> Unit = {}): Beat {
    val beat = remember { Beat() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(trigger) {
        if (trigger == null) return@LaunchedEffect
        onPlayed()
        // Outside this effect, so the trigger going back to null doesn't cut it short.
        scope.launch { beat.play() }
    }
    return beat
}

/** The beat's hop (drawn only: nothing around the item moves). */
fun Modifier.beat(beat: Beat): Modifier = graphicsLayer { translationY = beat.lift * density }
