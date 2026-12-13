package org.jusapps.jusms.ui

import android.provider.ContactsContract
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.jusapps.jusms.data.Contacts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ContactHit(val name: String, val number: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewMessageScreen(vm: AppViewModel, onBack: () -> Unit, onOpenThread: (Long) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    val hits by produceState(emptyList<ContactHit>(), query) {
        value = withContext(Dispatchers.IO) {
            if (query.isBlank() || !Contacts.canRead(context)) return@withContext emptyList()
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI.buildUpon()
                .appendPath(query).build()
            runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ),
                    null, null, null,
                )?.use { c ->
                    buildList { while (c.moveToNext() && size < 50) add(ContactHit(c.getString(0) ?: "", c.getString(1) ?: "")) }
                }.orEmpty().distinctBy { it.number.filter(Char::isDigit) }
            }.getOrDefault(emptyList())
        }
    }

    fun open(number: String) {
        scope.launch {
            vm.threadFor(number)?.let(onOpenThread)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("New message") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                label = { Text("To: name or number") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                modifier = Modifier.fillMaxWidth().padding(Space.l),
            )
            LazyColumn {
                if (query.count { it.isDigit() } >= 3) {
                    item {
                        ListItem(
                            headlineContent = { Text("Send to $query") },
                            modifier = Modifier.clickable { open(query.trim()) },
                        )
                    }
                }
                items(hits) { h ->
                    ListItem(
                        headlineContent = { Text(h.name) },
                        supportingContent = { Text(h.number, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        modifier = Modifier.clickable { open(h.number) },
                    )
                }
            }
        }
    }
}
