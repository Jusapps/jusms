package org.jusapps.jusms.ui

import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.DateUtils
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import org.jusapps.jusms.backup.AutoBackup
import org.jusapps.jusms.backup.Backup
import org.jusapps.jusms.backup.BackupCrypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What a password is being asked for. */
private sealed interface Ask {
    data class Export(val uri: Uri) : Ask
    data class Restore(val uri: Uri) : Ask
    data class Auto(val folder: Uri) : Ask
}

/**
 * Settings > Backup: an encrypted copy to a file, restoring one, and
 * automatic backups into a folder.
 */
@Composable
internal fun BackupSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(AutoBackup.status(context)) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<Pair<String, String>?>(null) }
    // Restored settings: screens re-read them once the result is dismissed.
    var reload by remember { mutableStateOf(false) }
    var choosingEvery by remember { mutableStateOf(false) }
    var confirmOff by remember { mutableStateOf(false) }

    val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) ask = Ask.Export(uri)
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) ask = Ask.Restore(uri)
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) ask = Ask.Auto(uri)
    }

    // Picking where to save creates the file at once: if the backup isn't
    // written after all (cancelled, failed), it mustn't stay behind empty.
    fun discard(a: Ask?) {
        if (a is Ask.Export) scope.launch(Dispatchers.IO) {
            runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, a.uri) }
        }
    }

    fun run(a: Ask, password: CharArray) {
        passwordError = null
        scope.launch {
            busy = when (a) { is Ask.Restore -> "Checking the password…"; else -> "Encrypting…" }
            try {
                when (a) {
                    is Ask.Export -> {
                        val written = withContext(Dispatchers.IO) {
                            val salt = BackupCrypto.newSalt()
                            val key = BackupCrypto.deriveKey(password, salt)
                            context.contentResolver.openOutputStream(a.uri, "wt")!!.use { Backup.write(context, it, key, salt, BackupCrypto.ROUNDS) }
                        }
                        val size = withContext(Dispatchers.IO) {
                            context.contentResolver.query(a.uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
                        }
                        ask = null
                        result = "Backup saved" to "${written.messages} messages" + (size?.let { ", ${Formatter.formatShortFileSize(context, it)}" } ?: "") +
                            ". Keep the password safe: without it the backup can't be opened."
                    }
                    is Ask.Restore -> {
                        val restored = withContext(Dispatchers.IO) {
                            context.contentResolver.openInputStream(a.uri)!!.use { input ->
                                Backup.restore(context, input, password) { line -> scope.launch { busy = line } }
                            }
                        }
                        ask = null
                        reload = true
                        result = "Restored" to when {
                            restored.skippedMessages -> "Groups, rules and settings are back. To restore the messages too, make Jusms your SMS app and restore again."
                            restored.added == 0 -> "Groups, rules, pins and settings are back. All ${restored.alreadyThere} messages were already on this phone."
                            else -> "Groups, rules, pins and settings are back. ${restored.added} messages added" + (if (restored.alreadyThere > 0) "; ${restored.alreadyThere} were already here" else "") + "."
                        }
                    }
                    is Ask.Auto -> {
                        withContext(Dispatchers.IO) {
                            AutoBackup.turnOn(context, a.folder, password, status.every)
                            AutoBackup.run(context, force = true)
                        }
                        ask = null
                        status = AutoBackup.status(context)
                    }
                }
            } catch (e: BackupCrypto.WrongPassword) {
                passwordError = "Wrong password, or the file is damaged"
            } catch (e: BackupCrypto.NotABackup) {
                discard(a)
                ask = null
                result = "Can't restore this file" to (e.message ?: "It isn't a Jusms backup")
            } catch (e: Exception) {
                discard(a)
                ask = null
                result = "Something went wrong" to (e.message ?: e.javaClass.simpleName)
            } finally {
                password.fill(' ')
                busy = null
            }
        }
    }

    SectionHeader("Backup")
    Group {
        SettingRow(
            Icons.Outlined.Backup, "Back up now",
            "An encrypted copy of your messages, groups and settings, saved where you choose",
            onClick = { create.launch("Jusms-backup-$stamp${AutoBackup.EXTENSION}") },
        )
        SettingRow(
            Icons.Outlined.Restore, "Restore",
            "From a backup file. Adds what's missing; nothing on this phone is replaced.",
            onClick = { open.launch(arrayOf("*/*")) },
        )
        SettingRow(
            Icons.Outlined.Sync, "Automatic backups",
            if (!status.on) "Off" else buildString {
                append("${status.every.label} to ${status.folderName}, keeping the last ${status.keep}")
                if (status.lastAt > 0) append(". Last: ${DateUtils.getRelativeTimeSpanString(status.lastAt)}")
                status.lastResult?.let { append(" · $it") }
            },
            trailing = {
                Switch(status.on, { on -> if (on) folder.launch(null) else confirmOff = true })
            },
        )
        if (status.on) {
            SettingRow(Icons.Outlined.Schedule, "How often", status.every.label, onClick = { choosingEvery = true })
            SettingRow(
                Icons.Outlined.Backup, "Back up to the folder now", null,
                onClick = {
                    scope.launch {
                        busy = "Backing up…"
                        val line = withContext(Dispatchers.IO) { AutoBackup.run(context, force = true) }
                        busy = null
                        status = AutoBackup.status(context)
                        Toast.makeText(context, line, Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
    }

    ask?.let { a ->
        PasswordDialog(
            title = when (a) { is Ask.Restore -> "Unlock backup"; is Ask.Export -> "Protect the backup"; is Ask.Auto -> "Protect automatic backups" },
            confirm = a !is Ask.Restore,
            error = passwordError,
            onDone = { run(a, it) },
            onDismiss = { discard(a); ask = null; passwordError = null },
        )
    }
    busy?.let { line ->
        AppDialog(
            onDismissRequest = {},
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(Space.l))
                    Text(line)
                }
            },
            confirmButton = {},
        )
    }
    result?.let { (title, text) ->
        val done = {
            result = null
            if (reload) {
                reload = false
                // Rebuilds every screen (the view model stays) so restored settings show.
                generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }
                    .firstNotNullOfOrNull { it as? android.app.Activity }?.recreate()
            }
        }
        AppDialog(
            onDismissRequest = done,
            title = { Text(title) },
            text = { Text(text) },
            confirmButton = { ConfirmButton(onClick = done) { Text("OK") } },
        )
    }
    if (choosingEvery) {
        val options = AutoBackup.Every.entries
        ChoiceDialog("How often", options.map { it.label }, options.indexOf(status.every), onPick = {
            AutoBackup.setEvery(context, options[it]); status = AutoBackup.status(context); choosingEvery = false
        }, onDismiss = { choosingEvery = false })
    }
    if (confirmOff) {
        AppDialog(
            onDismissRequest = { confirmOff = false },
            title = { Text("Turn off automatic backups?") },
            text = { Text("The backups already made stay in the folder and still open with their password.") },
            confirmButton = {
                ConfirmButton(onClick = { AutoBackup.turnOff(context); status = AutoBackup.status(context); confirmOff = false }) { Text("Turn off") }
            },
            dismissButton = { TextButton(onClick = { confirmOff = false }) { Text("Cancel") } },
        )
    }
}

/**
 * Asks for a backup password; [confirm] asks twice (setting one). Nothing
 * can recover a forgotten one, and the dialog says so.
 */
@Composable
private fun PasswordDialog(title: String, confirm: Boolean, error: String?, onDone: (CharArray) -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    val tooShort = confirm && password.length < 8
    val mismatch = confirm && again.isNotEmpty() && again != password
    val ok = password.isNotEmpty() && !tooShort && (!confirm || again == password)
    val transform = if (shown) VisualTransformation.None else PasswordVisualTransformation()
    val keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
                Text(
                    if (confirm) "Anyone with the file and this password can read your messages. If you forget it, the backup can't be opened: there's no way to reset it."
                    else "Enter the password you set when this backup was made.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = password, onValueChange = { password = it }, label = { Text(if (confirm) "Password" else "Backup's password") },
                    singleLine = true, visualTransformation = transform, keyboardOptions = keyboard,
                    isError = error != null,
                    supportingText = { Text(error ?: if (confirm) "At least 8 characters" else "") },
                    trailingIcon = {
                        IconButton(onClick = { shown = !shown }) {
                            Icon(if (shown) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (shown) "Hide password" else "Show password")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (confirm) OutlinedTextField(
                    value = again, onValueChange = { again = it }, label = { Text("Password again") },
                    singleLine = true, visualTransformation = transform, keyboardOptions = keyboard,
                    isError = mismatch, supportingText = { if (mismatch) Text("Doesn't match") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { ConfirmButton(onClick = { onDone(password.toCharArray()) }, enabled = ok) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
