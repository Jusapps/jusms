package org.jusapps.jusms.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import org.jusapps.jusms.data.CategoryStore
import org.jusapps.jusms.finance.Due
import org.jusapps.jusms.finance.DueStatus
import org.jusapps.jusms.finance.Dues
import org.jusapps.jusms.finance.Money
import org.jusapps.jusms.finance.MoneyData
import org.jusapps.jusms.finance.MoneySnapshot
import org.jusapps.jusms.finance.Reminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bills found in texts (overdue, this week, later; paid ones folded away)
 * and the user's own reminders. A tap opens the text the item came from.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DueScreen(vm: AppViewModel, onOpenMessage: (threadId: Long, focus: String?) -> Unit) {
    val context = LocalContext.current
    val tick by vm.tick.collectAsState()
    val scope = rememberCoroutineScope()
    val store = remember { CategoryStore.get(context) }
    val snapshot by produceState<MoneySnapshot?>(null, tick) {
        value = withContext(Dispatchers.IO) { MoneyData.load(context, tick).also { Reminders.syncBills(context, it.dues) } }
    }
    val reminders by produceState(emptyList<CategoryStore.Reminder>(), tick) { value = withContext(Dispatchers.IO) { store.reminders() } }
    var showPaid by rememberSaveable { mutableStateOf(false) }
    var remindFor by remember { mutableStateOf<Due?>(null) }
    var editReminder by remember { mutableStateOf<CategoryStore.Reminder?>(null) }

    val today = Dues.startOfDay(System.currentTimeMillis())
    val dues = snapshot?.dues.orEmpty()
    // Overdue: unpaid and past, within the last month (older ones are history).
    val overdue = dues.filter { it.status == DueStatus.OVERDUE && it.dueAt >= today - 30 * Dues.DAY }
    val week = dues.filter { it.status == DueStatus.UPCOMING && it.dueAt < today + 7 * Dues.DAY }
    val later = dues.filter { it.status == DueStatus.UPCOMING && it.dueAt >= today + 7 * Dues.DAY }
    val paid = dues.filter { it.status == DueStatus.PAID && it.dueAt >= today - 45 * Dues.DAY }.sortedByDescending { it.dueAt }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Due") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = Space.xxl + LocalBarClearance.current)) {
            if (snapshot == null) {
                item { Box(Modifier.fillMaxWidth().padding(Space.xxxl), Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() } }
                return@LazyColumn
            }
            item { DueSummary(overdue + week + later, snapshot!!.currency) }
            if (overdue.isEmpty() && week.isEmpty() && later.isEmpty() && reminders.isEmpty()) {
                item { EmptyState("Nothing due. Bills found in your texts, and reminders you set on messages, show up here.") }
            }
            fun section(title: String, list: List<Due>) {
                if (list.isEmpty()) return
                item(key = "h:$title") { DueHeader(title, list.size) }
                items(list, key = { "d:" + it.id }) { d ->
                    DueRow(
                        d, today,
                        onOpen = { onOpenMessage(d.threadId, d.key) },
                        onPaid = { paid -> scope.launch(Dispatchers.IO) { store.setDueState(d.id, if (paid) "paid" else null); MoneyData.invalidate() } },
                        onRemind = { remindFor = d },
                        onDismiss = { scope.launch(Dispatchers.IO) { store.setDueState(d.id, "dismissed"); MoneyData.invalidate() } },
                    )
                }
            }
            section("Overdue", overdue)
            section("This week", week)
            section("Later", later)
            if (reminders.isNotEmpty()) {
                item(key = "h:reminders") { DueHeader("Your reminders", reminders.size) }
                items(reminders, key = { "r:" + it.id }) { r ->
                    ReminderRow(
                        r,
                        onOpen = { if (r.threadId > 0) onOpenMessage(r.threadId, r.msgKey) },
                        onDone = { scope.launch(Dispatchers.IO) { store.setReminderDone(r.id) } },
                        onMove = { editReminder = r },
                        onDelete = { scope.launch(Dispatchers.IO) { Reminders.delete(context, r.id) } },
                    )
                }
            }
            if (paid.isNotEmpty()) {
                item(key = "h:paid") {
                    Row(
                        Modifier.fillMaxWidth().feedbackClickable { showPaid = !showPaid }
                            .padding(start = Space.l, end = Space.m, top = Space.xl, bottom = Space.s),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Paid · ${paid.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                        Icon(if (showPaid) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (showPaid) "Hide paid" else "Show paid", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (showPaid) items(paid, key = { "p:" + it.id }) { d ->
                    DueRow(
                        d, today,
                        onOpen = { onOpenMessage(d.threadId, d.paidKey ?: d.key) },
                        onPaid = { p -> scope.launch(Dispatchers.IO) { store.setDueState(d.id, if (p) "paid" else null); MoneyData.invalidate() } },
                        onRemind = null,
                        onDismiss = { scope.launch(Dispatchers.IO) { store.setDueState(d.id, "dismissed"); MoneyData.invalidate() } },
                    )
                }
            }
        }
    }

    remindFor?.let { d ->
        ReminderDialog("${d.biller}" + (d.amount?.let { " · " + Money.format(it, d.currency) } ?: ""), onDismiss = { remindFor = null }) { at ->
            remindFor = null
            scope.launch(Dispatchers.IO) { Reminders.add(context, d.key, d.threadId, d.id, "${d.biller} bill" + (d.amount?.let { " · " + Money.format(it, d.currency) } ?: ""), at) }
        }
    }
    editReminder?.let { r ->
        ReminderDialog(
            r.title, onDismiss = { editReminder = null }, current = r.at,
            onRemove = { editReminder = null; scope.launch(Dispatchers.IO) { Reminders.delete(context, r.id) } },
        ) { at ->
            editReminder = null
            scope.launch(Dispatchers.IO) { Reminders.snooze(context, r.id, at) }
        }
    }
}

/**
 * The next 30 days at a glance, split φ to 1: the total due (the larger
 * part), and the next bill.
 */
@Composable
private fun DueSummary(open: List<Due>, currency: String) {
    val today = Dues.startOfDay(System.currentTimeMillis())
    val soon = open.filter { it.dueAt < today + 30 * Dues.DAY }
    val total = soon.filter { it.currency == currency }.sumOf { it.amount ?: 0.0 }
    val next = open.filter { it.status == DueStatus.UPCOMING }.minByOrNull { it.dueAt }
    AppSurface(SurfaceLevel.Feature, Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.m)) {
        Row(Modifier.padding(Space.l), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(Phi.major)) {
                Text("Next 30 days", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(Space.xs))
                Text(Money.format(total, currency), style = MaterialTheme.typography.displayMedium, maxLines = 1)
                Text(
                    when (soon.size) { 0 -> "No bills"; 1 -> "1 bill"; else -> "${soon.size} bills" } +
                        soon.count { it.status == DueStatus.OVERDUE }.takeIf { it > 0 }?.let { " · $it overdue" }.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (soon.any { it.status == DueStatus.OVERDUE }) AppTheme.colors.danger else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(Space.l))
            Column(Modifier.weight(Phi.minor)) {
                Text("Next", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(Space.xs))
                if (next == null) Text("—", style = MaterialTheme.typography.titleLarge)
                else {
                    Text(next.biller, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(dueWhen(next.dueAt, today), style = MaterialTheme.typography.bodyMedium, color = dueColor(next, today))
                }
            }
        }
    }
}

@Composable
private fun DueHeader(title: String, count: Int) {
    Text(
        "$title · $count", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = Space.l, end = Space.l, top = Space.xl, bottom = Space.s),
    )
}

/** "Today", "Tomorrow", "In 10 days", "3 days ago", with the date. */
private fun dueWhen(dueAt: Long, today: Long): String {
    val days = ((dueAt - today) / Dues.DAY).toInt()
    val date = android.text.format.DateFormat.format("d MMM", dueAt)
    return when {
        days == 0 -> "Today"
        days == 1 -> "Tomorrow"
        days > 1 -> "In $days days · $date"
        days == -1 -> "Yesterday"
        else -> "${-days} days ago · $date"
    }
}

@Composable
private fun dueColor(d: Due, today: Long) = when {
    d.status == DueStatus.PAID -> MaterialTheme.colorScheme.onSurfaceVariant
    d.status == DueStatus.OVERDUE -> AppTheme.colors.danger
    d.dueAt - today <= 3 * Dues.DAY -> AppTheme.colors.warning
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun DueRow(d: Due, today: Long, onOpen: () -> Unit, onPaid: (Boolean) -> Unit, onRemind: (() -> Unit)?, onDismiss: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val isPaid = d.status == DueStatus.PAID
    Row(
        Modifier.fillMaxWidth().feedbackClickable(onLongClick = { menu = true }, onLongClickLabel = "Options") { onOpen() }
            .padding(start = Space.l, end = Space.xs, top = Space.m, bottom = Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(d.biller, Space.xxl)
        Spacer(Modifier.width(Space.l))
        Column(Modifier.weight(1f)) {
            Text(d.biller, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (isPaid) "Paid · was due " + android.text.format.DateFormat.format("d MMM", d.dueAt) else dueWhen(d.dueAt, today),
                style = MaterialTheme.typography.bodyMedium, color = dueColor(d, today), maxLines = 1,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(d.amount?.let { Money.format(it, d.currency) } ?: "—", style = MaterialTheme.typography.titleMedium, maxLines = 1)
            d.minimum?.let { Text("min " + Money.format(it, d.currency), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Box {
            IconTip("Options") { IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Options", tint = MaterialTheme.colorScheme.onSurfaceVariant) } }
            AppDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (isPaid) AppMenuItem(leadingIcon = { Icon(Icons.Outlined.Undo, null) }, text = { Text("Not paid") }, onClick = { menu = false; onPaid(false) })
                else AppMenuItem(leadingIcon = { Icon(Icons.Outlined.CheckCircle, null) }, text = { Text("Mark paid") }, onClick = { menu = false; onPaid(true) })
                onRemind?.let { remind -> AppMenuItem(leadingIcon = { Icon(Icons.Outlined.Alarm, null) }, text = { Text("Remind me…") }, onClick = { menu = false; remind() }) }
                AppMenuItem(leadingIcon = { Icon(Icons.Outlined.Close, null) }, text = { Text("Not a bill") }, onClick = { menu = false; onDismiss() })
            }
        }
    }
}

@Composable
private fun ReminderRow(r: CategoryStore.Reminder, onOpen: () -> Unit, onDone: () -> Unit, onMove: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val past = r.at < System.currentTimeMillis()
    Row(
        Modifier.fillMaxWidth().feedbackClickable(onLongClick = { menu = true }, onLongClickLabel = "Options") { onOpen() }
            .padding(start = Space.l, end = Space.xs, top = Space.m, bottom = Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(Space.xxl)) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Alarm, null, tint = MaterialTheme.colorScheme.onSecondaryContainer) }
        }
        Spacer(Modifier.width(Space.l))
        Column(Modifier.weight(1f)) {
            Text(r.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(reminderTime(r.at), style = MaterialTheme.typography.bodyMedium, color = if (past) AppTheme.colors.warning else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconTip("Done") { IconButton(onClick = onDone) { Icon(Icons.Outlined.Done, "Done", tint = MaterialTheme.colorScheme.onSurfaceVariant) } }
        Box {
            IconTip("Options") { IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Options", tint = MaterialTheme.colorScheme.onSurfaceVariant) } }
            AppDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                AppMenuItem(leadingIcon = { Icon(Icons.Outlined.Alarm, null) }, text = { Text("Change time") }, onClick = { menu = false; onMove() })
                AppMenuItem(leadingIcon = { Icon(Icons.Outlined.Delete, null) }, text = { Text("Delete") }, onClick = { menu = false; onDelete() })
            }
        }
    }
}
