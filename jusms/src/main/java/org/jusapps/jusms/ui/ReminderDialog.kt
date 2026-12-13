package org.jusapps.jusms.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.ui.platform.LocalContext
import java.util.Calendar
import java.util.TimeZone

/**
 * When to be reminded: a time read from the message (for an event with a
 * time, how long before it: at the time, 15 or 30 minutes, an hour...),
 * quick choices (later today, tomorrow morning, in two days, next week),
 * or a date and time of one's own. [onPick] gets the time. With [current]
 * (a reminder already set) it also offers [onRemove].
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReminderDialog(
    title: String,
    onDismiss: () -> Unit,
    /** A time read from the message (a bill's due date, an event), shown first. */
    suggestion: org.jusapps.jusms.finance.ReminderSuggest.Suggestion? = null,
    /** Still reading the message for one (the local model can take a moment). */
    finding: Boolean = false,
    /** When the reminder already set on it comes, if one is. */
    current: Long? = null,
    /** Removes the reminder already set. */
    onRemove: (() -> Unit)? = null,
    onPick: (Long) -> Unit,
) {
    val context = LocalContext.current
    val hour = remember { org.jusapps.jusms.finance.Reminders.hour(context) }
    var custom by remember { mutableStateOf(false) }
    var pickedDay by remember { mutableStateOf<Long?>(null) }
    val now = remember { System.currentTimeMillis() }
    fun at(days: Int, h: Int) = Calendar.getInstance().apply {
        timeInMillis = now
        add(Calendar.DAY_OF_MONTH, days)
        set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val choices = buildList {
        val evening = at(0, 18)
        if (evening - now > 30 * 60_000L) add(Triple(Icons.Outlined.WbTwilight, "Later today", evening))
        else add(Triple(Icons.Outlined.NightsStay, "In 3 hours", now + 3 * 3_600_000L))
        add(Triple(Icons.Outlined.LightMode, "Tomorrow morning", at(1, hour)))
        add(Triple(Icons.Outlined.DateRange, "In 2 days", at(2, hour)))
        add(Triple(Icons.Outlined.CalendarMonth, "Next week", at(7, hour)))
    }

    when {
        pickedDay != null -> {
            val time = rememberTimePickerState(initialHour = hour, initialMinute = 0)
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text("Time") },
                text = { TimePicker(time) },
                confirmButton = {
                    TextButton(onClick = {
                        // The date picker gives UTC midnight; make it local, at the chosen time.
                        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = pickedDay!! }
                        val local = Calendar.getInstance().apply {
                            clear()
                            set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH), time.hour, time.minute)
                        }
                        onPick(local.timeInMillis)
                    }) { Text("Set") }
                },
                dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
            )
        }
        custom -> {
            val date = rememberDatePickerState(
                initialSelectedDateMillis = System.currentTimeMillis(),
                selectableDates = object : androidx.compose.material3.SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= now - 86_400_000L
                },
            )
            DatePickerDialog(
                onDismissRequest = onDismiss,
                confirmButton = { TextButton(onClick = { pickedDay = date.selectedDateMillis }, enabled = date.selectedDateMillis != null) { Text("Next") } },
                dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
            ) { DatePicker(date) }
        }
        else -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(if (current != null) "Reminder" else "Remind me") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    current?.let { at ->
                        Spacer(Modifier.height(Space.s))
                        Text("Set for " + reminderTime(at), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(Space.m))
                    if (finding) {
                        androidx.compose.foundation.layout.Row(Modifier.padding(horizontal = Space.l, vertical = Space.m), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            androidx.compose.material3.CircularProgressIndicator(Modifier.height(Space.l).width(Space.l), strokeWidth = Space.hair)
                            Spacer(Modifier.width(Space.m))
                            Text("Finding a time in the message…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val start = suggestion?.start
                    if (suggestion != null && start != null) {
                        // An event with a time: when it is, and how long before to be told.
                        val leads = org.jusapps.jusms.finance.ReminderSuggest.LEADS.filter { start - it * 60_000L > now }
                        androidx.compose.material3.Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Column(Modifier.padding(Space.l)) {
                                androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(Space.l + Space.xs))
                                    Spacer(Modifier.width(Space.m))
                                    Column {
                                        Text("In the message", style = MaterialTheme.typography.labelMedium)
                                        Text(reminderTime(start), style = MaterialTheme.typography.titleMedium)
                                    }
                                }
                                Spacer(Modifier.height(Space.m))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(PillDefaults.Spacing),
                                    verticalArrangement = Arrangement.spacedBy(PillDefaults.Spacing),
                                ) {
                                    leads.forEach { lead ->
                                        val at = start - lead * 60_000L
                                        Pill(
                                            org.jusapps.jusms.finance.ReminderSuggest.leadLabel(lead),
                                            tone = if (at == (current ?: suggestion.at)) PillTone.Selected else PillTone.Inset,
                                            onClick = { onPick(at) },
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(Space.xs))
                    } else suggestion?.let { sug ->
                        ListItem(
                            leadingContent = { Icon(androidx.compose.material.icons.Icons.Outlined.AutoAwesome, null, tint = MaterialTheme.colorScheme.onSecondaryContainer) },
                            headlineContent = { Text(sug.why) },
                            supportingContent = { Text(reminderTime(sug.at)) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer, headlineColor = MaterialTheme.colorScheme.onSecondaryContainer, supportingColor = MaterialTheme.colorScheme.onSecondaryContainer),
                            modifier = Modifier.clip(MaterialTheme.shapes.medium).feedbackClickable { onPick(sug.at) },
                        )
                        Spacer(Modifier.height(Space.xs))
                    }
                    choices.forEach { (icon, label, time) ->
                        ListItem(
                            leadingContent = { Icon(icon, null) },
                            headlineContent = { Text(label) },
                            supportingContent = { Text(reminderTime(time), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                            modifier = Modifier.feedbackClickable { onPick(time) },
                        )
                    }
                    ListItem(
                        leadingContent = { Icon(Icons.Outlined.CalendarMonth, null) },
                        headlineContent = { Text("Pick date & time") },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        modifier = Modifier.feedbackClickable { custom = true }.padding(top = Space.hair),
                    )
                }
            },
            confirmButton = {
                onRemove?.let { remove ->
                    TextButton(onClick = remove) { Text("Remove reminder", color = MaterialTheme.colorScheme.error) }
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        )
    }
}

/** "Today, 6:00 pm", "Tomorrow, 9:00 am", "Mon 22 Dec, 9:00 am". */
@Composable
fun reminderTime(at: Long): String {
    val context = LocalContext.current
    val time = android.text.format.DateFormat.getTimeFormat(context).format(at)
    val day = when (val d = ((org.jusapps.jusms.finance.Dues.startOfDay(at) - org.jusapps.jusms.finance.Dues.startOfDay(System.currentTimeMillis())) / 86_400_000L).toInt()) {
        0 -> "Today"
        1 -> "Tomorrow"
        -1 -> "Yesterday"
        else -> android.text.format.DateFormat.format(if (d in -6..6) "EEE d MMM" else "EEE d MMM yyyy", at).toString()
    }
    return "$day, $time"
}
