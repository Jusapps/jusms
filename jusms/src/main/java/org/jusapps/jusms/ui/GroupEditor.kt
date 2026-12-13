package org.jusapps.jusms.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The sender IDs in a group: untick one to take it out (it becomes its own
 * conversation again), tick another to bring it in. With none left, the
 * group goes away.
 */
@Composable
fun GroupMembersDialog(vm: AppViewModel, name: String, onDismiss: () -> Unit) {
    val members = remember(name) { vm.groupMembers(name) }
    val candidates = remember(name) { vm.senderCandidates() }
    var chosen by remember(name) { mutableStateOf(members.toSet()) }
    var filter by remember { mutableStateOf("") }
    // Members first, then the rest, newest conversation first.
    val rows = remember(members, candidates) {
        val others = candidates.filter { it.first !in members }
        members.map { it to name } + others
    }
    val shown = rows.filter { filter.isBlank() || it.first.contains(filter.trim(), ignoreCase = true) || it.second?.contains(filter.trim(), true) == true }

    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text("Senders in $name") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
                Text(
                    "Untick a sender ID to give it its own conversation again. Tick others to add them.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (rows.size > 8) {
                    OutlinedTextField(
                        filter, { filter = it }, singleLine = true,
                        leadingIcon = { Icon(Icons.Outlined.Search, null) },
                        placeholder = { Text("Find a sender ID") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(shown, key = { it.first }) { (key, group) ->
                        val on = key in chosen
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable(role = Role.Checkbox) { chosen = if (on) chosen - key else chosen + key }
                                .padding(vertical = Space.hair),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(on, null, Modifier.padding(Space.m))
                            Spacer(Modifier.width(Space.xs))
                            Column(Modifier.weight(1f)) {
                                Text(key, style = MaterialTheme.typography.bodyLarge.merge(MonoCode), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                // Ticking one that's in another group moves it here.
                                if (group != null && group != name) {
                                    Text(
                                        if (on) "Moves here from $group" else "In $group",
                                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            ConfirmButton(destructive = true, onClick = { vm.setGroupMembers(name, chosen); onDismiss() }, enabled = chosen != members.toSet()) {
                Text(if (chosen.isEmpty()) "Ungroup all" else "Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
