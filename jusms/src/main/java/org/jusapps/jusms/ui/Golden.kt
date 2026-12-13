package org.jusapps.jusms.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * The app's proportions, from the golden ratio φ ≈ 1.618, so every screen
 * shares one rhythm. Screens take sizes from here, never their own numbers.
 *
 * - Space: the φ series around 16 dp (… 6, 10, 16, 26, 42 …): each step is
 *   φ times the one before.
 * - Type (in Theme.kt): steps of φ^¼ around 16 sp (12.6, 14.2, 16, 20.4,
 *   25.9, 33, 42); every fourth step is φ times larger. Line height is about
 *   1.5 × size for reading text: golden-ratio typography's rule for narrow
 *   (phone-width) columns, which brings φ's 1.618 down a little.
 * - Splits: a whole divided φ to 1 gives 61.8% and 38.2% ([Phi.major],
 *   [Phi.minor]), used for side-by-side cards and chart proportions.
 */
object Phi {
    const val RATIO = 1.618034f
    /** The larger part of a golden split: 61.8%. */
    const val major = 0.618034f
    /** The smaller part: 38.2%. */
    const val minor = 0.381966f
}

/** Spacing: the φ series. Hairlines (1–3 dp) are optical, not steps. */
object Space {
    val hair: Dp = 2.dp
    val xs: Dp = 4.dp
    val s: Dp = 6.dp
    val m: Dp = 10.dp
    val l: Dp = 16.dp
    val xl: Dp = 26.dp
    val xxl: Dp = 42.dp
    val xxxl: Dp = 68.dp
}
