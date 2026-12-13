package org.jusapps.jusms.ui

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.vector.ImageVector
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.jusapps.jusms.classify.Snippet
import java.util.Calendar

fun copyText(context: Context, label: String, value: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(sensitiveClip(label, value))
    // Android 13+ shows its own confirmation.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, "Copied $label", Toast.LENGTH_SHORT).show()
    }
}

/** A category as an icon and its name, in a quiet tone. */
@Composable
fun CategoryLabel(name: String?, modifier: Modifier = Modifier) {
    if (name == null) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(categoryIcon(name), null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(Space.xs))
        Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Every conversation gets its initial (the card already shows the category).
 * The colour comes from the name, so a sender keeps the same one; numbers
 * with no letter get a person icon.
 */
@Composable
fun Avatar(title: String, size: Dp = 44.dp) {
    val tones = AppTheme.colors.avatars
    val (bg, fg) = tones[Math.floorMod(title.trim().lowercase().hashCode(), tones.size)]
    Box(
        Modifier.size(size).clip(CircleShape).background(bg),
        contentAlignment = Alignment.Center,
    ) {
        val letter = title.firstOrNull { it.isLetter() }?.uppercase()
        if (letter != null) {
            Text(letter, style = if (size >= 40.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall, color = fg)
        } else {
            Icon(Icons.Outlined.Person, null, Modifier.size(size * 0.5f), tint = fg)
        }
    }
}

/** How a pill stands out: chosen, an action worth noticing, plain, or set into a card. */
enum class PillTone { Selected, Accent, Neutral, Inset, Info }

/**
 * Every pill in the app: filters, copy buttons, "understood as" chips. One
 * height (32dp, with a 48dp touch area when tappable), one padding, one icon
 * size, one text style, so they line up wherever they sit together.
 */
object PillDefaults {
    /** The real height: no hidden touch padding, so gaps between pills are exactly [Spacing]. */
    val Height = 36.dp
    val Spacing = 8.dp
    val IconSize = 16.dp
}

@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: PillTone = PillTone.Neutral,
    count: Int = 0,
    mono: Boolean = false,
    description: String? = null,
    /** Show the whole text, wrapping onto more lines (copyable values: never cut a code or link short). */
    wrap: Boolean = false,
    /** Background and text colours, in place of [tone]'s (a category's colour). */
    custom: Pair<androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color>? = null,
    /** After the text, e.g. a drop-down arrow. */
    trailingIcon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val (bg, fg) = custom ?: when (tone) {
        PillTone.Selected -> Selection.container to Selection.content
        PillTone.Accent -> colors.primaryContainer to colors.onPrimaryContainer
        PillTone.Neutral -> colors.surfaceContainerHigh to colors.onSurface
        PillTone.Inset -> colors.surfaceContainerLowest to colors.onSurface
        PillTone.Info -> colors.secondaryContainer to colors.onSecondaryContainer
    }
    val content: @Composable () -> Unit = {
        Row(
            Modifier.heightIn(min = PillDefaults.Height)
                .padding(start = if (icon != null) Space.m else Space.l, end = Space.l, top = if (wrap) Space.m else 0.dp, bottom = if (wrap) Space.m else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s),
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(PillDefaults.IconSize))
            Text(
                text, maxLines = if (wrap) 4 else 1, overflow = TextOverflow.Ellipsis,
                style = if (mono) MaterialTheme.typography.labelLarge.merge(MonoCode) else MaterialTheme.typography.labelLarge,
                // Filters stay one line; wrapped values may take the row's full width.
                modifier = if (wrap) Modifier.weight(1f, fill = false) else Modifier.widthIn(max = 240.dp),
            )
            if (count > 0) Text(count.toString(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            if (trailingIcon != null) Icon(trailingIcon, null, Modifier.size(PillDefaults.IconSize).padding(end = 0.dp))
        }
    }
    val semantics = Modifier.semantics(mergeDescendants = true) {
        contentDescription = description ?: (text + if (count > 0) ", $count unread" else "")
    }
    // Half the height as the corner radius: a full pill on one line, a rounded card when a value wraps.
    val shape = RoundedCornerShape(PillDefaults.Height / 2)
    // No invisible 48dp touch padding: it made gaps between pills uneven. 36dp stays an easy target.
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalMinimumInteractiveComponentSize provides androidx.compose.ui.unit.Dp.Unspecified,
    ) {
        if (onClick != null) {
            // Every tappable pill ticks (Feedback.kt).
            val tap = rememberTap()
            Surface(onClick = { tap.tap(); onClick() }, shape = shape, color = bg, contentColor = fg, modifier = modifier.then(semantics)) { content() }
        } else {
            Surface(shape = shape, color = bg, contentColor = fg, modifier = modifier.then(semantics)) { content() }
        }
    }
}

@Composable
fun shortTime(millis: Long): String {
    val context = LocalContext.current
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = millis }
    return when {
        DateUtils.isToday(millis) -> DateFormat.getTimeFormat(context).format(millis)
        now.get(Calendar.YEAR) == then.get(Calendar.YEAR) ->
            DateUtils.formatDateTime(context, millis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR)
        else -> DateFormat.getDateFormat(context).format(millis)
    }
}

@Composable
fun clockTime(millis: Long): String = DateFormat.getTimeFormat(LocalContext.current).format(millis)

/** "Today", "Yesterday", "Mon, 3 Dec", or with the year when it isn't this one. */
@Composable
fun dayLabel(millis: Long): String {
    val context = LocalContext.current
    if (DateUtils.isToday(millis)) return "Today"
    if (DateUtils.isToday(millis + DateUtils.DAY_IN_MILLIS)) return "Yesterday"
    val sameYear = Calendar.getInstance().get(Calendar.YEAR) == Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.YEAR)
    var flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL
    if (sameYear) flags = flags or DateUtils.FORMAT_NO_YEAR else flags = flags or DateUtils.FORMAT_SHOW_YEAR
    return DateUtils.formatDateTime(context, millis, flags)
}

// One calendar per thread: making one per call is slow over thousands of messages.
private val dayCalendar = ThreadLocal.withInitial { Calendar.getInstance() }

fun dayKey(millis: Long): Int {
    val c = dayCalendar.get()!!
    c.timeZone = java.util.TimeZone.getDefault()
    c.timeInMillis = millis
    return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
}


/**
 * An icon action's name, shown in a small tooltip on long-press: icons
 * save space, the tooltip keeps them understandable.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun IconTip(label: String, content: @Composable () -> Unit) {
    androidx.compose.material3.TooltipBox(
        positionProvider = androidx.compose.material3.TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = androidx.compose.material3.rememberTooltipState(),
    ) { content() }
}

/**
 * A menu row at the app's compact size (36dp, 18dp icon, 14sp label), the
 * same as the floating toolbar's list. Use it for every dropdown menu.
 */
@Composable
fun AppMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    androidx.compose.material3.DropdownMenuItem(
        text = text, onClick = onClick, enabled = enabled,
        modifier = modifier.then(Modifier.height(AppSize.item + 4.dp)),
        leadingIcon = leadingIcon?.let { icon -> { Box(Modifier.size(AppSize.icon), contentAlignment = Alignment.Center) { icon() } } },
        trailingIcon = trailingIcon,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Space.l),
    )
}

/**
 * A clip for [value]; codes and passwords are marked sensitive, so Android
 * (13+) doesn't show them in its clipboard preview or to other apps' previews.
 */
fun sensitiveClip(label: String, value: String): ClipData = ClipData.newPlainText(label, value).apply {
    if (Regex("(?i)code|otp|pin|password|passcode").containsMatchIn(label)) {
        description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    }
}

/**
 * A message's or chat's category, small: in its colour as a tag when the
 * user gave the category one, otherwise plain muted text as always.
 */
@Composable
fun CategoryTag(category: String, muted: androidx.compose.ui.graphics.Color, style: androidx.compose.ui.text.TextStyle, iconSize: Dp = 12.dp) {
    val tone = categoryTone(category)
    Row(
        Modifier.then(
            if (tone != null) Modifier.background(tone.container, RoundedCornerShape(6.dp)).padding(horizontal = Space.s, vertical = 1.dp)
            else Modifier,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(categoryIcon(category), null, Modifier.size(iconSize), tint = tone?.onContainer ?: muted)
        Spacer(Modifier.width(Space.xs))
        Text(category, style = style, color = tone?.onContainer ?: muted, maxLines = 1)
    }
}

/** Where deleted messages go, for delete confirmations: the recycle bin, or gone. */
@Composable
fun deleteNote(): String {
    val days = org.jusapps.jusms.data.RecycleBin.keepDays(LocalContext.current)
    return if (days > 0) "Texts go to the recycle bin for $days days (picture messages are deleted at once)."
    else "They can't be brought back."
}
