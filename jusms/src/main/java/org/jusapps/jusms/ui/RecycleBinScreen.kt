package org.jusapps.jusms.ui

import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jusapps.jusms.data.RecycleBin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Deleted texts, kept for the days the user chose: restore them, delete
 * them for good, or empty the bin. Tap to pick; the bar then acts on the
 * picked ones.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecycleBinScreen(vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bin = remember { RecycleBin.get(context) }
    var items by remember { mutableStateOf<List<RecycleBin.Item>?>(null) }
    var picked by remember { mutableStateOf(setOf<Long>()) }
    var days by remember { mutableStateOf(RecycleBin.keepDays(context)) }
    var choosingDays by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) } // "forever" or "empty"
    // A shorter time (or off) that would delete some at once: asked first.
    var shortening by remember { mutableStateOf<Pair<Int, Int>?>(null) } // days to how many would go
    val isDefault = remember { org.jusapps.jusms.sms.isDefaultSmsApp(context) }

    fun reload() = scope.launch { items = withContext(Dispatchers.IO) { bin.purge(); bin.items() } }
    LaunchedEffect(Unit) { reload() }
    BackHandler(enabled = picked.isNotEmpty()) { picked = emptySet() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (picked.isEmpty()) "Recycle bin" else "${picked.size} selected") },
                navigationIcon = {
                    if (picked.isEmpty()) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    else IconButton(onClick = { picked = emptySet() }) { Icon(Icons.Outlined.Close, "Clear selection") }
                },
                actions = {
                    if (picked.isNotEmpty()) {
                        IconTip("Restore") {
                            IconButton(onClick = {
                                if (!isDefault) {
                                    Toast.makeText(context, "Make Jusms your SMS app to restore messages", Toast.LENGTH_LONG).show()
                                } else scope.launch {
                                    val n = withContext(Dispatchers.IO) { bin.restore(picked) }
                                    picked = emptySet(); reload(); vm.bump()
                                    Toast.makeText(context, if (n == 1) "Restored 1 message" else "Restored $n messages", Toast.LENGTH_SHORT).show()
                                }
                            }) { Icon(Icons.Outlined.RestoreFromTrash, "Restore") }
                        }
                        IconTip("Delete forever") { IconButton(onClick = { confirm = "forever" }) { Icon(Icons.Outlined.DeleteForever, "Delete forever") } }
                    } else if (!items.isNullOrEmpty()) {
                        IconTip("Empty bin") { IconButton(onClick = { confirm = "empty" }) { Icon(Icons.Outlined.DeleteSweep, "Empty bin") } }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (picked.isEmpty()) MaterialTheme.colorScheme.surface else AppTheme.colors.selectionBar,
                ),
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = Space.xl)) {
            item {
                Group {
                    SettingRow(
                        Icons.Outlined.DeleteSweep, "Keep deleted texts",
                        if (days > 0) "$days days, then deleted for good" else "Off: deleting is immediate",
                        onClick = { choosingDays = true },
                    )
                }
            }
            val list = items
            if (list != null && list.isEmpty()) item {
                Text(
                    "Nothing here. Deleted texts wait here before they're gone for good.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(Space.xl),
                )
            }
            items(list.orEmpty(), key = { it.id }) { item ->
                val on = item.id in picked
                val left = days - ((System.currentTimeMillis() - item.deletedAt) / DateUtils.DAY_IN_MILLIS).toInt()
                Row(
                    Modifier.fillMaxWidth()
                        .then(if (on) Modifier.background(AppTheme.colors.pickedTint) else Modifier)
                        .feedbackClickable(onClickLabel = if (on) "Unselect" else "Select") { picked = if (on) picked - item.id else picked + item.id }
                        .padding(horizontal = Space.l, vertical = Space.m),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(item.address, size = 40.dp)
                    Column(Modifier.padding(start = Space.l).weight(1f), verticalArrangement = Arrangement.spacedBy(Space.hair)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                (if (item.outgoing) "To " else "") + item.address, style = MaterialTheme.typography.titleSmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                            )
                            item.category?.let {
                                Text(" · ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                CategoryTag(it, MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.typography.labelMedium)
                            }
                        }
                        Text(item.body, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            "Deleted ${DateUtils.getRelativeTimeSpanString(item.deletedAt)}" +
                                if (days > 0) " · gone in ${left.coerceAtLeast(0)} ${if (left == 1) "day" else "days"}" else "",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (choosingDays) {
        ChoiceDialog(
            "Keep deleted texts", RecycleBin.CHOICES.map { if (it == 0) "Off (delete immediately)" else "$it days" },
            RecycleBin.CHOICES.indexOf(days).coerceAtLeast(0),
            onPick = { i ->
                val d = RecycleBin.CHOICES[i]
                choosingDays = false
                val now = System.currentTimeMillis()
                val wouldGo = items.orEmpty().count { d == 0 || now - it.deletedAt > d * DateUtils.DAY_IN_MILLIS }
                if (wouldGo > 0) shortening = d to wouldGo
                else scope.launch { withContext(Dispatchers.IO) { RecycleBin.setKeepDays(context, d) }; days = d; reload() }
            },
            onDismiss = { choosingDays = false },
        )
    }
    shortening?.let { (d, n) ->
        AppDialog(
            onDismissRequest = { shortening = null },
            title = { Text(if (d == 0) "Turn the bin off?" else "Keep for $d days?") },
            text = { Text("$n ${if (n == 1) "message is" else "messages are"} already older than that and will be deleted for good now.") },
            confirmButton = {
                ConfirmButton(destructive = true, onClick = {
                    shortening = null
                    scope.launch { withContext(Dispatchers.IO) { RecycleBin.setKeepDays(context, d) }; days = d; reload() }
                }) { Text("Delete $n") }
            },
            dismissButton = { TextButton(onClick = { shortening = null }) { Text("Cancel") } },
        )
    }
    confirm?.let { what ->
        val all = what == "empty"
        AppDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (all) "Empty the bin?" else "Delete forever?") },
            text = { Text(if (all) "All ${items?.size ?: 0} messages in the bin will be gone for good." else "${picked.size} messages will be gone for good.") },
            confirmButton = {
                ConfirmButton(destructive = true, onClick = {
                    val ids = picked
                    confirm = null
                    scope.launch {
                        withContext(Dispatchers.IO) { if (all) bin.empty() else bin.deleteForever(ids) }
                        picked = emptySet(); reload()
                    }
                }) { Text(if (all) "Empty" else "Delete") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}
