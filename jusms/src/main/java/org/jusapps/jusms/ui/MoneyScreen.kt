package org.jusapps.jusms.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.LocalGroceryStore
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.outlined.Work
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import org.jusapps.jusms.data.CategoryStore
import org.jusapps.jusms.finance.Direction
import org.jusapps.jusms.finance.DueStatus
import org.jusapps.jusms.finance.Dues
import org.jusapps.jusms.finance.Money
import org.jusapps.jusms.finance.MoneyData
import org.jusapps.jusms.finance.MoneySnapshot
import org.jusapps.jusms.finance.SpendCategories
import org.jusapps.jusms.finance.Txn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

/** A month as one number (year × 12 + month index), for keys and arithmetic. */
private fun monthOf(at: Long): Int = Calendar.getInstance().apply { timeInMillis = at }.let { it.get(Calendar.YEAR) * 12 + it.get(Calendar.MONTH) }
private fun monthLabel(month: Int, short: Boolean = false): String {
    val c = Calendar.getInstance().apply { clear(); set(month / 12, month % 12, 1) }
    return android.text.format.DateFormat.format(if (short) "MMM" else "MMMM yyyy", c).toString()
}

/** What the ledger shows: any of these narrows it. */
private data class LedgerFilter(
    val direction: Direction? = null,
    val account: String? = null,
    val category: String? = null,
    val merchant: String? = null,
) {
    fun matches(t: Txn) = (direction == null || t.direction == direction) &&
        (account == null || accountKey(t) == account) &&
        (category == null || t.category == category) &&
        (merchant == null || t.merchant == merchant)
    val active get() = direction != null || account != null || category != null || merchant != null
}

private fun accountKey(t: Txn) = t.bank + (t.account?.let { " ••$it" } ?: "")

/**
 * Money read from bank, card and wallet texts: the month's spending and
 * income, a six-month trend, where it went (categories, merchants), each
 * account and card, bills coming up; and the full ledger, filterable.
 * Everything is worked out on the phone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoneyScreen(vm: AppViewModel, onOpenMessage: (threadId: Long, focus: String?) -> Unit, onOpenDue: () -> Unit) {
    val context = LocalContext.current
    val tick by vm.tick.collectAsState()
    val snapshot by produceState<MoneySnapshot?>(null, tick) { value = withContext(Dispatchers.IO) { MoneyData.load(context, tick) } }
    var tab by rememberSaveable { mutableStateOf("overview") }
    var month by rememberSaveable { mutableIntStateOf(monthOf(System.currentTimeMillis())) }
    var filter by remember { mutableStateOf(LedgerFilter()) }
    var editing by remember { mutableStateOf<Txn?>(null) }
    val scope = rememberCoroutineScope()
    val store = remember { CategoryStore.get(context) }
    val threadOf by produceState(emptyMap<String, Long>(), snapshot) {
        // Which chat each entry's text is in, for opening it.
        val keys = snapshot?.txns?.map { it.key }.orEmpty()
        value = withContext(Dispatchers.IO) {
            val ids = keys.mapNotNull { it.removePrefix("sms:").toLongOrNull() }
            org.jusapps.jusms.data.SmsRepository(context).smsByIds(ids).mapKeys { "sms:${it.key}" }.mapValues { it.value.threadId }
        }
    }
    fun open(t: Txn) { threadOf[t.key]?.let { onOpenMessage(it, t.key) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Money") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        val snap = snapshot
        Column(Modifier.padding(padding).fillMaxSize()) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s)) {
                listOf("overview" to "Overview", "ledger" to "Ledger").forEachIndexed { i, (key, label) ->
                    SegmentedButton(
                        selected = tab == key, onClick = { tab = key },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                    ) { Text(label) }
                }
            }
            if (snap == null) {
                Box(Modifier.fillMaxWidth().padding(Space.xxxl), Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
                return@Column
            }
            if (snap.txns.isEmpty()) {
                EmptyState("No transactions yet. Debits and credits from your bank, card and wallet texts are listed here, worked out on this phone.")
                return@Column
            }
            val cur = snap.currency
            val inCur = remember(snap) { snap.txns.filter { it.currency == cur } }
            when (tab) {
                "overview" -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.xxl + LocalBarClearance.current)) {
                    overview(
                        inCur, snap, cur, month,
                        onMonth = { month = it },
                        onLedger = { f -> filter = f; tab = "ledger" },
                        onOpenDue = onOpenDue,
                    )
                }
                else -> Ledger(
                    inCur, cur, month, filter,
                    onMonth = { month = it },
                    onFilter = { filter = it },
                    onOpen = ::open,
                    onEdit = { editing = it },
                )
            }
        }
    }

    editing?.let { t ->
        EntryDialog(
            t,
            onDismiss = { editing = null },
            onCategory = { c ->
                editing = null
                t.merchant?.let { m -> scope.launch(Dispatchers.IO) { store.setMerchantCategory(m, c); MoneyData.invalidate() } }
            },
            onExclude = {
                editing = null
                scope.launch(Dispatchers.IO) { store.setExcludedFromLedger(t.key, true); MoneyData.invalidate() }
            },
            onOpen = { editing = null; open(t) },
        )
    }
}

// ---- Overview ----

private fun LazyListScope.overview(
    txns: List<Txn>, snap: MoneySnapshot, cur: String, month: Int,
    onMonth: (Int) -> Unit, onLedger: (LedgerFilter) -> Unit, onOpenDue: () -> Unit,
) {
    val thisMonth = txns.filter { monthOf(it.at) == month }
    val lastMonth = txns.filter { monthOf(it.at) == month - 1 }
    val spent = thisMonth.filter { it.direction == Direction.DEBIT }.sumOf { it.amount }
    val received = thisMonth.filter { it.direction == Direction.CREDIT }.sumOf { it.amount }
    val spentBefore = lastMonth.filter { it.direction == Direction.DEBIT }.sumOf { it.amount }

    item { MonthBar(month, txns, onMonth) }
    item { Hero(spent, received, spentBefore, cur, thisMonth.size) }
    item { Trend(txns, month, cur, onMonth) }
    val byCategory = thisMonth.filter { it.direction == Direction.DEBIT }.groupBy { it.category }
        .mapValues { (_, l) -> l.sumOf { it.amount } }.entries.sortedByDescending { it.value }
    if (byCategory.isNotEmpty()) item {
        Section("Where it went") {
            CategoryBar(byCategory.map { it.key to it.value })
            Spacer(Modifier.height(Space.m))
            byCategory.forEach { (c, v) ->
                BreakdownRow(spendIcon(c), spendColor(c), c, v, spent, cur) { onLedger(LedgerFilter(direction = Direction.DEBIT, category = c)) }
            }
        }
    }
    val accounts = thisMonth.groupBy { accountKey(it) }.entries.sortedByDescending { (_, l) -> l.sumOf { it.amount } }
    if (accounts.isNotEmpty()) item {
        Section("Accounts and cards") {
            accounts.forEach { (key, list) ->
                // Its latest stated balance or limit, from any month.
                val latest = txns.filter { accountKey(it) == key && it.balance != null }.maxByOrNull { it.at }
                AccountRow(key, list, latest, cur) { onLedger(LedgerFilter(account = key)) }
            }
        }
    }
    val merchants = thisMonth.filter { it.direction == Direction.DEBIT && it.merchant != null }.groupBy { it.merchant!! }
        .entries.sortedByDescending { (_, l) -> l.sumOf { it.amount } }.take(6)
    if (merchants.isNotEmpty()) item {
        Section("Top merchants") {
            merchants.forEach { (m, l) ->
                BreakdownRow(spendIcon(l.first().category), spendColor(l.first().category), m, l.sumOf { it.amount }, spent, cur, count = l.size) {
                    onLedger(LedgerFilter(merchant = m))
                }
            }
        }
    }
    val today = Dues.startOfDay(System.currentTimeMillis())
    val upcoming = snap.dues.filter { it.status != DueStatus.PAID && it.dueAt >= today - 7 * Dues.DAY && it.dueAt < today + 30 * Dues.DAY }.take(3)
    if (upcoming.isNotEmpty()) item {
        Section("Coming up", action = "All bills" to onOpenDue) {
            upcoming.forEach { d ->
                Row(Modifier.fillMaxWidth().feedbackClickable(onClick = onOpenDue).padding(vertical = Space.s), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Receipt, null, tint = if (d.status == DueStatus.OVERDUE) AppTheme.colors.danger else MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(Space.m))
                    Column(Modifier.weight(1f)) {
                        Text(d.biller, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            android.text.format.DateFormat.format("EEE d MMM", d.dueAt).toString() + if (d.status == DueStatus.OVERDUE) " · overdue" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (d.status == DueStatus.OVERDUE) AppTheme.colors.danger else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(d.amount?.let { Money.format(it, d.currency) } ?: "—", style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}

@Composable
private fun MonthBar(month: Int, txns: List<Txn>, onMonth: (Int) -> Unit) {
    val first = txns.minOfOrNull { monthOf(it.at) } ?: month
    val current = monthOf(System.currentTimeMillis())
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.s), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onMonth(month - 1) }, enabled = month > first) { Icon(Icons.Outlined.ChevronLeft, "Previous month") }
        Text(monthLabel(month), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        IconButton(onClick = { onMonth(month + 1) }, enabled = month < current) { Icon(Icons.Outlined.ChevronRight, "Next month") }
    }
}

/** The month in two figures, split φ to 1: spent (the larger part), received. */
@Composable
private fun Hero(spent: Double, received: Double, spentBefore: Double, cur: String, count: Int) {
    val credit = creditColor()
    AppSurface(SurfaceLevel.Feature, Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s)) {
        Row(Modifier.padding(Space.l), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(Phi.major)) {
                Text("Spent", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(Space.xs))
                Text(Money.format(spent, cur), style = MaterialTheme.typography.displayMedium, maxLines = 1)
                if (spentBefore > 0) {
                    val change = (spent - spentBefore) / spentBefore * 100
                    Text(
                        "%s%.0f%% vs last month".format(if (change >= 0) "+" else "−", kotlin.math.abs(change)),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (change > 10) AppTheme.colors.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else Text("$count entries", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(Space.l))
            Column(Modifier.weight(Phi.minor)) {
                Text("Received", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(Space.xs))
                Text(Money.format(received, cur), style = MaterialTheme.typography.titleLarge, color = credit, maxLines = 1)
                val net = received - spent
                Text("Net " + Money.format(net, cur, signed = true, direction = if (net >= 0) Direction.CREDIT else Direction.DEBIT), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

/**
 * Six months of spent and received, as pairs of bars. A golden rectangle on
 * its side: as tall as 0.382 of its width. A tap picks the month.
 */
@Composable
private fun Trend(txns: List<Txn>, month: Int, cur: String, onMonth: (Int) -> Unit) {
    val months = (month - 5..month).toList()
    val spent = months.map { m -> txns.filter { monthOf(it.at) == m && it.direction == Direction.DEBIT }.sumOf { it.amount } }
    val got = months.map { m -> txns.filter { monthOf(it.at) == m && it.direction == Direction.CREDIT }.sumOf { it.amount } }
    val top = (spent + got).maxOrNull()?.takeIf { it > 0 } ?: return
    val debitColor = MaterialTheme.colorScheme.primary
    val creditColor = creditColor()
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Section("Six months", trailing = { Legend(debitColor, "Spent"); Spacer(Modifier.width(Space.m)); Legend(creditColor, "Received") }) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val h = maxWidth * Phi.minor
            Canvas(Modifier.fillMaxWidth().height(h)) {
                val slot = size.width / months.size
                val bar = slot * Phi.minor / 2
                val r = CornerRadius(bar / 2, bar / 2)
                months.indices.forEach { i ->
                    val x = slot * i + (slot - bar * 2 - bar * 0.25f) / 2
                    fun drawBar(dx: Float, v: Double, c: Color) {
                        val bh = (v / top * size.height).toFloat().coerceAtLeast(if (v > 0) bar / 2 else 0f)
                        drawRoundRect(track, Offset(x + dx, 0f), Size(bar, size.height), r, alpha = if (months[i] == month) 0.6f else 0.3f)
                        drawRoundRect(c, Offset(x + dx, size.height - bh), Size(bar, bh), r)
                    }
                    drawBar(0f, spent[i], debitColor)
                    drawBar(bar * 1.25f, got[i], creditColor)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = Space.s)) {
            months.forEach { m ->
                Text(
                    monthLabel(m, short = true), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                    color = if (m == month) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).clip(MaterialTheme.shapes.small).feedbackClickable { onMonth(m) }.padding(vertical = Space.xs),
                )
            }
        }
        Text(
            "Highest: " + Money.short(top, cur), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Space.xs),
        )
    }
}

@Composable
private fun Legend(color: Color, label: String) {
    Box(Modifier.size(Space.m).clip(CircleShape).background(color))
    Spacer(Modifier.width(Space.xs))
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Each category's share of the month's spending, as one bar of segments. */
@Composable
private fun CategoryBar(parts: List<Pair<String, Double>>) {
    val total = parts.sumOf { it.second }.takeIf { it > 0 } ?: return
    val colors = parts.map { spendColor(it.first) }
    Canvas(Modifier.fillMaxWidth().height(Space.m).clip(CircleShape)) {
        var x = 0f
        parts.forEachIndexed { i, (_, v) ->
            val w = (v / total * size.width).toFloat()
            drawRect(colors[i], Offset(x, 0f), Size(w, size.height))
            x += w
        }
    }
}

@Composable
private fun BreakdownRow(icon: ImageVector, color: Color, title: String, value: Double, total: Double, cur: String, count: Int = 0, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).feedbackClickable(onClick = onClick).padding(vertical = Space.s), verticalAlignment = Alignment.CenterVertically) {
        IconDot(icon, color)
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "%.0f%%".format(if (total > 0) value / total * 100 else 0.0) + if (count > 0) " · $count" else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(Money.format(value, cur), style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun AccountRow(key: String, list: List<Txn>, latest: Txn?, cur: String, onClick: () -> Unit) {
    val out = list.filter { it.direction == Direction.DEBIT }.sumOf { it.amount }
    val got = list.filter { it.direction == Direction.CREDIT }.sumOf { it.amount }
    val card = list.any { it.mode == "Card" } || latest?.balanceIsLimit == true
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).feedbackClickable(onClick = onClick).padding(vertical = Space.s), verticalAlignment = Alignment.CenterVertically) {
        IconDot(if (card) Icons.Outlined.CreditCard else Icons.Outlined.AccountBalance, MaterialTheme.colorScheme.secondary)
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f)) {
            Text(key, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            latest?.balance?.let { b ->
                Text(
                    (if (latest.balanceIsLimit) "Limit " else "Balance ") + Money.format(b, latest.currency) + " · " + android.text.format.DateFormat.format("d MMM", latest.at),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            if (out > 0) Text(Money.format(out, cur, signed = true), style = MaterialTheme.typography.titleSmall)
            if (got > 0) Text(Money.format(got, cur, signed = true, direction = Direction.CREDIT), style = MaterialTheme.typography.bodySmall, color = creditColor())
        }
    }
}

/** A card with a heading, on the φ spacing. */
@Composable
private fun Section(
    title: String,
    action: Pair<String, () -> Unit>? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    AppSurface(SurfaceLevel.Card, Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s)) {
        Column(Modifier.padding(horizontal = Space.l, vertical = Space.m)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = Space.s)) {
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                trailing?.invoke()
                action?.let { (label, run) -> TextButton(onClick = run) { Text(label) } }
            }
            content()
        }
    }
}

// ---- Ledger ----

@Composable
private fun Ledger(
    txns: List<Txn>, cur: String, month: Int, filter: LedgerFilter,
    onMonth: (Int) -> Unit, onFilter: (LedgerFilter) -> Unit, onOpen: (Txn) -> Unit, onEdit: (Txn) -> Unit,
) {
    // A filter from the overview (account, category, merchant) shows every month;
    // otherwise the chosen month.
    val wholeHistory = filter.account != null || filter.category != null || filter.merchant != null
    val shown = remember(txns, month, filter) {
        txns.filter { filter.matches(it) && (wholeHistory || monthOf(it.at) == month) }.sortedByDescending { it.at }
    }
    val accounts = remember(txns) { txns.groupingBy { accountKey(it) }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    Column(Modifier.fillMaxSize()) {
        if (!wholeHistory) MonthBar(month, txns, onMonth)
        LazyRow(
            contentPadding = PaddingValues(horizontal = Space.l),
            horizontalArrangement = Arrangement.spacedBy(PillDefaults.Spacing),
            modifier = Modifier.padding(vertical = Space.xs),
        ) {
            item { Pill("All", tone = if (filter.direction == null && !filter.active) PillTone.Selected else PillTone.Neutral, onClick = { onFilter(LedgerFilter()) }) }
            item { Pill("Spent", tone = if (filter.direction == Direction.DEBIT) PillTone.Selected else PillTone.Neutral, onClick = { onFilter(filter.copy(direction = if (filter.direction == Direction.DEBIT) null else Direction.DEBIT)) }) }
            item { Pill("Received", tone = if (filter.direction == Direction.CREDIT) PillTone.Selected else PillTone.Neutral, onClick = { onFilter(filter.copy(direction = if (filter.direction == Direction.CREDIT) null else Direction.CREDIT)) }) }
            listOfNotNull(filter.category, filter.merchant).forEach { f ->
                item { Pill(f, tone = PillTone.Selected, trailingIcon = Icons.Outlined.Close, description = "Remove filter $f", onClick = { onFilter(filter.copy(category = filter.category.takeIf { it != f }, merchant = filter.merchant.takeIf { it != f })) }) }
            }
            items(accounts) { a ->
                Pill(a, tone = if (filter.account == a) PillTone.Selected else PillTone.Neutral, onClick = { onFilter(filter.copy(account = if (filter.account == a) null else a)) })
            }
        }
        val out = shown.filter { it.direction == Direction.DEBIT }.sumOf { it.amount }
        val got = shown.filter { it.direction == Direction.CREDIT }.sumOf { it.amount }
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s)) {
            Text("${shown.size} entries", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(Money.format(out, cur, signed = true), style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(Space.m))
            Text(Money.format(got, cur, signed = true, direction = Direction.CREDIT), style = MaterialTheme.typography.labelLarge, color = creditColor())
        }
        if (shown.isEmpty()) { EmptyState("Nothing here."); return@Column }
        val byDay = remember(shown) { shown.groupBy { Dues.startOfDay(it.at) } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.xxl + LocalBarClearance.current)) {
            byDay.forEach { (day, list) ->
                item(key = "day:$day") {
                    Row(Modifier.fillMaxWidth().padding(start = Space.l, end = Space.l, top = Space.l, bottom = Space.xs)) {
                        Text(dayLabel(day), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                        val dayOut = list.filter { it.direction == Direction.DEBIT }.sumOf { it.amount }
                        if (dayOut > 0) Text(Money.format(dayOut, cur, signed = true), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(list, key = { it.key }) { t -> LedgerRow(t, onClick = { onOpen(t) }, onLongClick = { onEdit(t) }) }
            }
        }
    }
}

@Composable
private fun LedgerRow(t: Txn, onClick: () -> Unit, onLongClick: () -> Unit) {
    val credit = t.direction == Direction.CREDIT
    Row(
        Modifier.fillMaxWidth().feedbackClickable(onLongClick = onLongClick, onLongClickLabel = "Change") { onClick() }
            .padding(horizontal = Space.l, vertical = Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconDot(spendIcon(t.category), spendColor(t.category), size = Space.xxl)
        Spacer(Modifier.width(Space.l))
        Column(Modifier.weight(1f)) {
            Text(
                t.merchant ?: if (credit) "Received" else "Payment",
                style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(accountKey(t), t.mode, clockTime(t.at)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(Space.m))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                Money.format(t.amount, t.currency, signed = true, direction = t.direction),
                style = MaterialTheme.typography.titleSmall, color = if (credit) creditColor() else MaterialTheme.colorScheme.onSurface,
            )
            Text(t.category, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** An entry's options: its spending category (for every entry at that merchant), not a transaction, open the text. */
@Composable
private fun EntryDialog(t: Txn, onDismiss: () -> Unit, onCategory: (String?) -> Unit, onExclude: () -> Unit, onOpen: () -> Unit) {
    val choices = if (t.direction == Direction.DEBIT) SpendCategories.spending else SpendCategories.income
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t.merchant ?: Money.format(t.amount, t.currency)) },
        text = {
            LazyColumn {
                item {
                    Text(
                        if (t.merchant != null) "Category for every entry from ${t.merchant}" else "Category",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = Space.s),
                    )
                }
                items(choices) { c ->
                    ListItem(
                        leadingContent = { IconDot(spendIcon(c), spendColor(c)) },
                        headlineContent = { Text(c) },
                        trailingContent = { if (c == t.category) Icon(androidx.compose.material.icons.Icons.Outlined.Done, "Chosen") },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.feedbackClickable(enabled = t.merchant != null) { onCategory(c) },
                    )
                }
                item {
                    ListItem(
                        leadingContent = { Icon(Icons.Outlined.OpenInNew, null) }, headlineContent = { Text("Open the text") },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent), modifier = Modifier.feedbackClickable(onClick = onOpen),
                    )
                }
                item {
                    ListItem(
                        leadingContent = { Icon(Icons.Outlined.Block, null, tint = AppTheme.colors.danger) },
                        headlineContent = { Text("Not a transaction") },
                        supportingContent = { Text("Leave it out of Money") },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent), modifier = Modifier.feedbackClickable(onClick = onExclude),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun IconDot(icon: ImageVector, color: Color, size: androidx.compose.ui.unit.Dp = Space.xl + Space.s) {
    Box(Modifier.size(size).clip(CircleShape).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = color, modifier = Modifier.size(size * Phi.major))
    }
}

@Composable
private fun creditColor(): Color = AppTheme.colors.categoryTones.first { it.name == "Green" }.strong

/** Each spending category's colour, from the app's category tones. */
@Composable
private fun spendColor(category: String): Color {
    val tones = AppTheme.colors.categoryTones
    val name = when (category) {
        SpendCategories.FOOD -> "Orange"; SpendCategories.GROCERIES -> "Green"; SpendCategories.SHOPPING -> "Pink"
        SpendCategories.TRAVEL -> "Cyan"; SpendCategories.FUEL -> "Amber"; SpendCategories.BILLS -> "Blue"
        SpendCategories.ENTERTAINMENT -> "Purple"; SpendCategories.HEALTH -> "Red"; SpendCategories.INVESTMENTS -> "Teal"
        SpendCategories.EMI -> "Indigo"; SpendCategories.CASH -> "Amber"; SpendCategories.TRANSFERS -> "Blue"
        SpendCategories.SALARY -> "Green"; SpendCategories.REFUNDS -> "Teal"; SpendCategories.INTEREST -> "Green"
        else -> null
    }
    return tones.firstOrNull { it.name == name }?.strong ?: MaterialTheme.colorScheme.outline
}

private fun spendIcon(category: String): ImageVector = when (category) {
    SpendCategories.FOOD -> Icons.Outlined.Restaurant
    SpendCategories.GROCERIES -> Icons.Outlined.LocalGroceryStore
    SpendCategories.SHOPPING -> Icons.Outlined.ShoppingBag
    SpendCategories.TRAVEL -> Icons.Outlined.Flight
    SpendCategories.FUEL -> Icons.Outlined.LocalGasStation
    SpendCategories.BILLS -> Icons.Outlined.Receipt
    SpendCategories.ENTERTAINMENT -> Icons.Outlined.Movie
    SpendCategories.HEALTH -> Icons.Outlined.LocalHospital
    SpendCategories.INVESTMENTS -> Icons.AutoMirrored.Outlined.TrendingUp
    SpendCategories.EMI -> Icons.Outlined.AccountBalance
    SpendCategories.CASH -> Icons.Outlined.Payments
    SpendCategories.TRANSFERS -> Icons.Outlined.SwapHoriz
    SpendCategories.SALARY -> Icons.Outlined.Work
    SpendCategories.REFUNDS -> Icons.Outlined.Undo
    SpendCategories.INTEREST -> Icons.Outlined.Savings
    else -> Icons.Outlined.MoreHoriz
}
