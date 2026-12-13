package org.jusapps.jusms.ui

import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material3.DropdownMenu
import android.app.role.RoleManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Block
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.SwipeRight
import androidx.compose.material.icons.outlined.SwipeLeft
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Rule
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import org.jusapps.jusms.BuildConfig
import org.jusapps.jusms.update.Updates
import org.jusapps.jusms.classify.AiClassifier
import org.jusapps.jusms.classify.Categorizer
import org.jusapps.jusms.classify.ClassifyWorker
import org.jusapps.jusms.classify.OtpCleanup
import org.jusapps.jusms.classify.Power
import org.jusapps.jusms.classify.RuleClassifier
import org.jusapps.jusms.data.Contacts
import org.jusapps.jusms.data.SenderRule
import org.jusapps.jusms.llm.ActiveModel
import org.jusapps.jusms.llm.LlamaEngine
import org.jusapps.jusms.llm.ModelDownloadWorker
import org.jusapps.jusms.llm.ModelFile
import org.jusapps.jusms.llm.ModelManager
import org.jusapps.jusms.llm.SharedModels
import org.jusapps.jusms.sms.NotificationActions
import org.jusapps.jusms.sms.NotificationActions.Action
import org.jusapps.jusms.classify.Snippet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SubScreen(
    title: String,
    /** Null on a tab: no back arrow. */
    onBack: (() -> Unit)?,
    fab: (@Composable () -> Unit)? = null,
    content: @Composable (Modifier) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { onBack?.let { back -> IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        floatingActionButton = { fab?.invoke() },
    ) { padding -> content(Modifier.padding(padding)) }
}

@Composable
internal fun SectionHeader(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = Space.l, end = Space.l, top = Space.xl, bottom = Space.xs),
    )
}

/** A group of rows on one rounded surface. */
@Composable
internal fun Group(content: @Composable () -> Unit) {
    AppSurface(SurfaceLevel.Card, Modifier.fillMaxWidth().padding(horizontal = Space.m)) { Column { content() } }
}

private val rowColors @Composable get() = ListItemDefaults.colors(containerColor = Color.Transparent)

@Composable
internal fun SettingRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListItem(
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
        trailingContent = trailing,
        colors = rowColors,
        modifier = if (onClick != null) Modifier.feedbackClickable(onClick = onClick) else Modifier,
    )
}

@Composable
fun SettingsScreen(
    vm: AppViewModel,
    onBack: (() -> Unit)?,
    onModels: () -> Unit,
    onCategories: () -> Unit,
    onRules: () -> Unit,
    onBin: () -> Unit = {},
) {
    val context = LocalContext.current
    val isDefault by vm.isDefault.collectAsState()
    val active by ModelManager.active.collectAsState()
    val tick by vm.tick.collectAsState()
    val queue by produceState(0, tick) { value = withContext(Dispatchers.IO) { vm.store.queueSize() } }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.refreshStatus() }
    var otpOn by remember { mutableStateOf(OtpCleanup.enabled(context)) }
    var otpHours by remember { mutableIntStateOf(OtpCleanup.hours(context)) }
    var batteryBg by remember { mutableStateOf(Power.backgroundOnBattery(context)) }
    var billsOn by remember { mutableStateOf(org.jusapps.jusms.finance.Reminders.billsOn(context)) }
    var billDays by remember { mutableIntStateOf(org.jusapps.jusms.finance.Reminders.daysBefore(context)) }
    var remindHour by remember { mutableIntStateOf(org.jusapps.jusms.finance.Reminders.hour(context)) }
    var readMode by remember { mutableStateOf(org.jusapps.jusms.llm.Insights.mode(context)) }
    var autoRemind by remember { mutableStateOf(org.jusapps.jusms.finance.Reminders.autoOn(context)) }
    var remindLead by remember { mutableIntStateOf(org.jusapps.jusms.finance.Reminders.lead(context)) }
    var confirmOtp by remember { mutableStateOf(false) }
    var notifSmart by remember { mutableStateOf(NotificationActions.smart(context)) }
    var notifCustom by remember { mutableStateOf(NotificationActions.custom(context)) }
    var copyClears by remember { mutableStateOf(NotificationActions.copyClears(context)) }
    var editButtons by remember { mutableStateOf(false) }
    var autoUpdates by remember { mutableStateOf(Updates.autoOn(context)) }
    var checking by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<Updates.Update?>(null) }
    val scope = rememberCoroutineScope()

    SubScreen("Settings", onBack) { mod ->
        LazyColumn(mod.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.xl + LocalBarClearance.current)) {
            item {
                SectionHeader("Messaging")
                Group {
                    SettingRow(
                        Icons.Outlined.Sms, "Default SMS app",
                        if (isDefault) "Jusms sends and receives your messages" else "Another app handles SMS. Jusms only organises.",
                        trailing = {
                            if (!isDefault) TextButton(onClick = {
                                roleLauncher.launch(context.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_SMS))
                            }) { Text("Set") }
                        },
                    )
                }

                SectionHeader("Organising")
                Group {
                    SettingRow(Icons.Outlined.Category, "Categories", "Add your own and choose which ones alert you", onCategories)
                    SettingRow(Icons.Outlined.Rule, "Sender rules", "Senders always filed under one category", onRules)
                    SettingRow(
                        Icons.Outlined.DeleteOutline, "Recycle bin",
                        org.jusapps.jusms.data.RecycleBin.keepDays(context).let { d -> if (d > 0) "Deleted texts are kept $d days" else "Off: deleting is immediate" },
                        onBin,
                    )
                }

                SectionHeader("On-device AI")
                Group {
                    SettingRow(
                        Icons.Outlined.AutoAwesome, "Model",
                        when (val a = active) {
                            ActiveModel.None -> "Off. Keyword rules only."
                            is ActiveModel.Ready -> a.model.name.removeSuffix(".gguf")
                        },
                        onModels,
                    )
                    var modeMenu by remember { mutableStateOf(false) }
                    Box {
                        SettingRow(
                            Icons.Outlined.AutoAwesome, "Read new messages with AI",
                            readMode.label + ": " + readMode.detail.replaceFirstChar { it.lowercase() },
                            onClick = { modeMenu = true },
                        )
                        AppDropdownMenu(expanded = modeMenu, onDismissRequest = { modeMenu = false }) {
                            org.jusapps.jusms.llm.Insights.Mode.entries.forEach { mode ->
                                AppMenuItem(text = { Text(mode.label) }, onClick = {
                                    modeMenu = false; readMode = mode
                                    org.jusapps.jusms.llm.Insights.setMode(context, mode)
                                })
                            }
                        }
                    }
                    SettingRow(
                        Icons.Outlined.BatteryChargingFull, "Run on battery in the background",
                        if (batteryBg) "The model may run any time." else "Runs while charging, or while Jusms is open. New messages still notify at once.",
                        trailing = { Switch(batteryBg, { batteryBg = it; Power.setBackgroundOnBattery(context, it) }) },
                    )
                    SettingRow(
                        Icons.Outlined.CheckCircle,
                        if (queue > 0) "$queue messages waiting for the model" else "Up to date",
                        "The last ${Categorizer.AUTO_AI_DAYS} days are checked automatically.",
                    )
                    SettingRow(
                        Icons.Outlined.AutoAwesome, "Re-check everything with AI",
                        "Every message, however old. Can take a while.",
                        onClick = if (active is ActiveModel.Ready) ({ vm.recategorizeAll() }) else null,
                        trailing = {
                            if (queue > 0) TextButton(onClick = { ClassifyWorker.cancel(context); scope.launch(Dispatchers.IO) { vm.store.clearQueue() } }) { Text("Stop") }
                        },
                    )
                }

                SectionHeader("Due & reminders")
                Group {
                    SettingRow(
                        Icons.Outlined.Alarm, "Remind me of times in texts",
                        if (autoRemind) "A text that names a time (\"at 4:30 pm\") sets a reminder by itself; remove it from the notification or the bell"
                        else "Off: tap a message's bell to set one",
                        trailing = { Switch(autoRemind, { autoRemind = it; org.jusapps.jusms.finance.Reminders.setAuto(context, it) }) },
                    )
                    var leadMenu by remember { mutableStateOf(false) }
                    Box {
                        SettingRow(
                            Icons.Outlined.Schedule, "How early",
                            org.jusapps.jusms.finance.ReminderSuggest.leadLabel(remindLead).replaceFirstChar { it.uppercase() } + ", for a time in a text",
                            onClick = { leadMenu = true },
                        )
                        AppDropdownMenu(expanded = leadMenu, onDismissRequest = { leadMenu = false }) {
                            org.jusapps.jusms.finance.ReminderSuggest.LEADS.forEach { m ->
                                AppMenuItem(text = { Text(org.jusapps.jusms.finance.ReminderSuggest.leadLabel(m)) }, onClick = {
                                    leadMenu = false; remindLead = m
                                    org.jusapps.jusms.finance.Reminders.setLead(context, m)
                                })
                            }
                        }
                    }
                    SettingRow(
                        Icons.Outlined.Alarm, "Remind me about bills",
                        if (billsOn) "Bills found in your texts remind you before they're due" else "Off: bills still show in Due",
                        trailing = { Switch(billsOn, { billsOn = it; org.jusapps.jusms.finance.Reminders.setBills(context, it); org.jusapps.jusms.finance.Reminders.refresh(context) }) },
                    )
                    if (billsOn) {
                        var daysMenu by remember { mutableStateOf(false) }
                        Box {
                            SettingRow(Icons.Outlined.DateRange, "Days before", if (billDays == 1) "1 day before, and on the day" else "$billDays days before, and on the day", onClick = { daysMenu = true })
                            AppDropdownMenu(expanded = daysMenu, onDismissRequest = { daysMenu = false }) {
                                listOf(1, 2, 3, 5, 7).forEach { d ->
                                    AppMenuItem(text = { Text(if (d == 1) "1 day" else "$d days") }, onClick = {
                                        daysMenu = false; billDays = d
                                        org.jusapps.jusms.finance.Reminders.setDaysBefore(context, d); org.jusapps.jusms.finance.Reminders.refresh(context)
                                    })
                                }
                            }
                        }
                    }
                    var hourMenu by remember { mutableStateOf(false) }
                    Box {
                        SettingRow(Icons.Outlined.Schedule, "Reminder time", "Bills and \"morning\" reminders at " + hourLabel(remindHour), onClick = { hourMenu = true })
                        AppDropdownMenu(expanded = hourMenu, onDismissRequest = { hourMenu = false }) {
                            listOf(7, 8, 9, 10, 12, 18, 20).forEach { h ->
                                AppMenuItem(text = { Text(hourLabel(h)) }, onClick = {
                                    hourMenu = false; remindHour = h
                                    org.jusapps.jusms.finance.Reminders.setHour(context, h); org.jusapps.jusms.finance.Reminders.refresh(context)
                                })
                            }
                        }
                    }
                }

                SectionHeader("Notifications")
                Group {
                    SettingRow(
                        Icons.Outlined.Notifications, "Notification buttons",
                        if (notifSmart) "Smart: picked for each message" else "Custom: " + notifCustom.joinToString(" · ") { it.title },
                        onClick = { editButtons = true },
                    )
                    SettingRow(
                        Icons.Outlined.ContentCopy, "Copying clears the notification",
                        "Also marks the conversation as read",
                        trailing = { Switch(copyClears, { copyClears = it; NotificationActions.setCopyClears(context, it) }) },
                    )
                }

                SectionHeader("Swipe actions")
                Group {
                    val swipe = remember { SwipePrefs.load(context) }
                    // Which picker is open: "conv_right", "conv_left", "msg_right" or "msg_left".
                    var picking by remember { mutableStateOf<String?>(null) }
                    SettingRow(Icons.Outlined.SwipeRight, "Swipe a conversation right", swipe.convRight.label, onClick = { picking = "conv_right" })
                    SettingRow(Icons.Outlined.SwipeLeft, "Swipe a conversation left", swipe.convLeft.label, onClick = { picking = "conv_left" })
                    SettingRow(Icons.Outlined.SwipeRight, "Swipe a message right", swipe.messageRight.label, onClick = { picking = "msg_right" })
                    SettingRow(Icons.Outlined.SwipeLeft, "Swipe a message left", swipe.messageLeft.label, onClick = { picking = "msg_left" })
                    picking?.let { which ->
                        val right = which.endsWith("right")
                        if (which.startsWith("conv")) {
                            ChoiceDialog(
                                if (right) "Swipe a conversation right" else "Swipe a conversation left",
                                ConvSwipe.entries.map { it.label }, (if (right) swipe.convRight else swipe.convLeft).ordinal,
                                onPick = { swipe.setConv(context, right, ConvSwipe.entries[it]); picking = null },
                                onDismiss = { picking = null },
                            )
                        } else {
                            ChoiceDialog(
                                if (right) "Swipe a message right" else "Swipe a message left",
                                MessageSwipe.entries.map { it.label }, (if (right) swipe.messageRight else swipe.messageLeft).ordinal,
                                onPick = { swipe.setMessage(context, right, MessageSwipe.entries[it]); picking = null },
                                onDismiss = { picking = null },
                            )
                        }
                    }
                }

                SectionHeader("Appearance")
                Group {
                    val theme = remember { org.jusapps.jusms.ui.ThemePrefs.load(context) }
                    SettingRow(
                        Icons.Outlined.DarkMode, "Pure black",
                        "In dark mode. Saves battery on OLED screens.",
                        trailing = { Switch(theme.pureBlack, { org.jusapps.jusms.ui.ThemePrefs.setPureBlack(context, it) }) },
                    )
                    if (org.jusapps.jusms.ui.ThemePrefs.wallpaperColorsSupported) SettingRow(
                        Icons.Outlined.Palette, "Colours from wallpaper",
                        "Use your wallpaper's colours instead of the app's",
                        trailing = { Switch(theme.wallpaperColors, { org.jusapps.jusms.ui.ThemePrefs.setWallpaperColors(context, it) }) },
                    )
                }
                BackupSettings()
                SectionHeader("Conversations")
                Group {
                    var smartReplies by remember { mutableStateOf(org.jusapps.jusms.search.ConversationPrefs.smartReplies(context)) }
                    var linkPreviews by remember { mutableStateOf(org.jusapps.jusms.search.ConversationPrefs.linkPreviews(context)) }
                    SettingRow(
                        Icons.Outlined.AutoAwesome, "Suggested replies",
                        "Made on this phone by the model, for messages from people",
                        trailing = { Switch(smartReplies, { smartReplies = it; org.jusapps.jusms.search.ConversationPrefs.setSmartReplies(context, it) }) },
                    )
                    SettingRow(
                        Icons.Outlined.Link, "Link previews",
                        "For links people send. Business and spam links are never opened.",
                        trailing = { Switch(linkPreviews, { linkPreviews = it; org.jusapps.jusms.search.ConversationPrefs.setLinkPreviews(context, it) }) },
                    )
                    var confirmLinks by remember { mutableStateOf(org.jusapps.jusms.search.ConversationPrefs.confirmLinks(context)) }
                    SettingRow(
                        Icons.Outlined.Policy, "Check links before opening",
                        "Shows where a link really goes. Links with warning signs are always checked.",
                        trailing = { Switch(confirmLinks, { confirmLinks = it; org.jusapps.jusms.search.ConversationPrefs.setConfirmLinks(context, it) }) },
                    )
                }

                SectionHeader("Codes")
                Group {
                    SettingRow(
                        Icons.Outlined.DeleteSweep, "Delete OTPs automatically",
                        if (!isDefault) "Needs Jusms as your SMS app" else "One-time codes are deleted once they're old enough",
                        trailing = {
                            Switch(otpOn, enabled = isDefault, onCheckedChange = {
                                if (it) confirmOtp = true else { otpOn = false; OtpCleanup.set(context, false) }
                            })
                        },
                    )
                    if (otpOn) {
                        androidx.compose.foundation.layout.Row(
                            Modifier.padding(start = Space.xxxl, end = Space.l, bottom = Space.m),
                            horizontalArrangement = Arrangement.spacedBy(Space.m),
                        ) {
                            OtpCleanup.CHOICES.forEach { h ->
                                FilterChip(
                                    selected = otpHours == h,
                                    onClick = { otpHours = h; OtpCleanup.set(context, true, h); scope.launch(Dispatchers.IO) { OtpCleanup.run(context) } },
                                    label = { Text(if (h < 24) "After $h hour" else if (h == 24) "After 24 hours" else "After ${h / 24} days") },
                                )
                            }
                        }
                    }
                }

                SectionHeader("Updates")
                Group {
                    SettingRow(
                        Icons.Outlined.SystemUpdate, "Check for updates", "Installed: ${Updates.installedLabel}",
                        onClick = {
                            if (!checking) {
                                checking = true
                                android.widget.Toast.makeText(context, "Checking for updates…", android.widget.Toast.LENGTH_SHORT).show()
                                scope.launch {
                                    val found = runCatching { Updates.fetch() }.getOrNull()
                                    checking = false
                                    when {
                                        found == null -> android.widget.Toast.makeText(context, "Couldn't check for updates right now", android.widget.Toast.LENGTH_LONG).show()
                                        !found.isNewer -> android.widget.Toast.makeText(context, "You have the latest version: ${Updates.installedLabel}", android.widget.Toast.LENGTH_LONG).show()
                                        else -> update = found
                                    }
                                }
                            }
                        },
                    )
                    SettingRow(
                        Icons.Outlined.Update, "Check automatically", "Once a day, when the phone is online",
                        trailing = { Switch(autoUpdates, { autoUpdates = it; Updates.setAuto(context, it) }) },
                    )
                }

                SectionHeader("Privacy")
                Group {
                    SettingRow(
                        Icons.Outlined.Lock, "Everything stays on this phone",
                        "Messages, categories and the model never leave it. The internet is used only to download a model you choose, " +
                            "to load previews of links people send you (if link previews are on) and to check for updates.",
                    )
                    if (BuildConfig.PRIVACY_POLICY_URL.isNotBlank()) {
                        SettingRow(
                            Icons.Outlined.Policy, "Privacy policy", null,
                            onClick = {
                                runCatching {
                                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(BuildConfig.PRIVACY_POLICY_URL)))
                                }
                            },
                        )
                    }
                    var licences by remember { mutableStateOf(false) }
                    SettingRow(Icons.Outlined.Description, "Open-source licences", "llama.cpp, Inter, AndroidX, Haze", onClick = { licences = true })
                    if (licences) LicencesDialog { licences = false }
                }
                Text(
                    "Jusms ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(Space.l),
                )
            }
        }
    }

    update?.let { u ->
        AppDialog(
            onDismissRequest = { update = null },
            title = { Text("Update available") },
            text = {
                Text(buildString {
                    append("Jusms ").append(u.label).append(" is available.\nInstalled: ").append(Updates.installedLabel)
                    u.notes?.let { append("\n\n").append(it) }
                })
            },
            confirmButton = {
                ConfirmButton(onClick = {
                    update = null
                    u.downloadUrl?.let { url ->
                        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
                            .onFailure { android.widget.Toast.makeText(context, "No app on this phone can open the link", android.widget.Toast.LENGTH_SHORT).show() }
                    }
                }) { Text("Download") }
            },
            dismissButton = { TextButton(onClick = { update = null }) { Text("Later") } },
        )
    }

    if (editButtons) {
        NotificationButtonsDialog(
            smart = notifSmart, custom = notifCustom,
            onSave = { smart, custom ->
                notifSmart = smart; notifCustom = custom
                NotificationActions.setSmart(context, smart)
                NotificationActions.setCustom(context, custom)
                editButtons = false
            },
            onDismiss = { editButtons = false },
        )
    }

    if (confirmOtp) {
        AppDialog(
            onDismissRequest = { confirmOtp = false },
            title = { Text("Delete OTPs automatically?") },
            text = { Text("Messages filed as OTP are deleted from this phone ${if (otpHours == 24) "24 hours" else if (otpHours < 24) "$otpHours hour" else "${otpHours / 24} days"} after they arrive, including the OTPs already here. This can't be undone.") },
            confirmButton = {
                ConfirmButton(onClick = {
                    confirmOtp = false
                    otpOn = true
                    OtpCleanup.set(context, true, otpHours)
                    scope.launch(Dispatchers.IO) { OtpCleanup.run(context) }
                }) { Text("Turn on") }
            },
            dismissButton = { TextButton(onClick = { confirmOtp = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun ModelsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val active by ModelManager.active.collectAsState()
    val downloads by remember { ModelDownloadWorker.infoFlow(context) }.collectAsState(initial = emptyList())
    var refresh by remember { mutableIntStateOf(0) }
    val folder by produceState<String?>(null, refresh) { value = withContext(Dispatchers.IO) { SharedModels.folderLabel(context) } }
    val inFolder by produceState(emptyList<ModelFile>(), refresh, active, downloads.map { it.state }) {
        value = withContext(Dispatchers.IO) { SharedModels.list(context) }
    }
    var importProgress by remember { mutableStateOf<Float?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val activeName = (active as? ActiveModel.Ready)?.model?.name

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.data?.let { tree ->
            SharedModels.setFolder(context, tree)
            ModelManager.refresh(context)
            refresh++
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            importProgress = 0f
            val result = ModelManager.import(context, uri) { importProgress = it }
            importProgress = null
            result.onSuccess { message = "Added ${it.name} to the shared folder."; vm.queueUncertain() }
                .onFailure { message = it.message ?: "Import failed" }
            refresh++
        }
    }

    fun use(model: ModelFile?) {
        scope.launch {
            LlamaEngine.unload()
            ModelManager.setActive(context, model)
            if (model == null) {
                ClassifyWorker.cancel(context)
                withContext(Dispatchers.IO) { vm.store.clearQueue() }
            } else {
                vm.queueUncertain()
            }
        }
    }

    val running = downloads.firstOrNull { !it.state.isFinished }
    val failed = downloads.firstOrNull { it.state == WorkInfo.State.FAILED }?.outputData?.getString(ModelDownloadWorker.KEY_ERROR)

    SubScreen("On-device AI", onBack) { mod ->
        LazyColumn(mod.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.xxl), verticalArrangement = Arrangement.spacedBy(Space.hair)) {
            item {
                Text(
                    "Messages the keyword rules aren't sure about go to a small language model that runs on this phone. Nothing is sent anywhere.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Space.l, vertical = Space.m),
                )
                SectionHeader("Shared model folder")
                Group {
                    SettingRow(
                        Icons.Outlined.Folder, folder ?: "Not chosen",
                        if (folder == null) "Pick or create ${SharedModels.SUGGESTED}. Your other apps can use the same models from there, so each model is downloaded once."
                        else "Shared with your other apps that use this folder.",
                        trailing = { TextButton(onClick = { folderPicker.launch(SharedModels.pickIntent()) }) { Text(if (folder == null) "Choose" else "Change") } },
                    )
                }
                message?.let { Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(Space.l, Space.m)) }
                if (running == null) failed?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(Space.l, Space.m)) }
                SectionHeader("Model")
            }
            item {
                Group {
                    ModelChoice("Off", "Keyword rules only. Instant, no download.", activeName == null, enabled = true) { use(null) }
                }
            }
            items(ModelManager.catalog, key = { it.id }) { m ->
                val file = inFolder.firstOrNull { it.name == m.fileName }
                val downloading = running?.takeIf { ModelDownloadWorker.modelOf(it) == m.id }
                Group {
                    ModelChoice(m.displayName, "${m.sizeMb} MB · ${m.note}", activeName == m.fileName, enabled = file != null) { use(file) }
                    when {
                        downloading != null -> Column(Modifier.padding(start = Space.xxxl, end = Space.l, bottom = Space.m)) {
                            val p = downloading.progress.getFloat(ModelDownloadWorker.KEY_PROGRESS, 0f)
                            val phase = downloading.progress.getString(ModelDownloadWorker.KEY_PHASE) ?: "download"
                            Text(
                                (if (phase == "verify") "Verifying " else "Downloading ") + "${(p * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(vertical = Space.s))
                            TextButton(onClick = { ModelDownloadWorker.cancel(context) }) { Text("Cancel") }
                        }
                        file != null -> androidx.compose.foundation.layout.Row(Modifier.padding(start = Space.xxl, bottom = Space.m)) {
                            if (activeName != m.fileName) TextButton(onClick = { use(file) }) { Text("Use") }
                            TextButton(onClick = { scope.launch { ModelManager.delete(context, file); refresh++ } }) { Text("Delete from folder") }
                        }
                        else -> androidx.compose.foundation.layout.Row(Modifier.padding(start = Space.xxl, bottom = Space.m)) {
                            TextButton(enabled = running == null && folder != null, onClick = { message = null; ModelDownloadWorker.start(context, m) }) {
                                Text("Download")
                            }
                        }
                    }
                }
            }
            val others = inFolder.filter { f -> ModelManager.catalog.none { it.fileName == f.name } }
            items(others, key = { it.id }) { f ->
                Group {
                    ModelChoice(f.name.removeSuffix(".gguf"), "In the shared folder · ${f.size / (1024 * 1024)} MB", activeName == f.name, true) { use(f) }
                }
            }
            item {
                Column(Modifier.padding(horizontal = Space.l, vertical = Space.m)) {
                    OutlinedButton(enabled = importProgress == null && folder != null, onClick = { importer.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(Space.m))
                        Text("Add a GGUF model from this phone")
                    }
                    importProgress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(vertical = Space.m)) }
                }
                SectionHeader("Try a message")
                TryIt()
            }
        }
    }
}

@Composable
private fun ModelChoice(title: String, subtitle: String, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    ListItem(
        leadingContent = { RadioButton(selected = selected, enabled = enabled, onClick = onSelect) },
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        colors = rowColors,
        modifier = if (enabled) Modifier.clickable(onClick = onSelect) else Modifier,
    )
}

/** Categorise a typed message with the rules and the model, with timing. */
@Composable
private fun TryIt() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sender by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Group {
        Column(Modifier.padding(Space.l), verticalArrangement = Arrangement.spacedBy(Space.m)) {
            OutlinedTextField(
                sender, { sender = it }, label = { Text("Sender") }, placeholder = { Text("AX-HDFCBK or +14155550123") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            )
            OutlinedTextField(body, { body = it }, label = { Text("Message") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            Button(enabled = body.isNotBlank() && !busy, onClick = {
                busy = true
                result = null
                scope.launch {
                    val rules = withContext(Dispatchers.IO) { RuleClassifier.classify(sender, body, Contacts.isContact(context, sender), false, Categorizer.homeDialCode(context)) }
                    val ai = AiClassifier.tryMessage(context, sender, body)
                    result = buildString {
                        append("Rules: ${rules.category} (${(rules.confidence * 100).toInt()}% sure)")
                        if (ai == null) append("\nModel: off")
                        else append("\nModel: ${ai.category ?: "no answer"} in ${ai.millis} ms")
                    }
                    busy = false
                }
            }) { Text(if (busy) "Thinking…" else "Categorise") }
            result?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

/** A checkbox row: the whole row toggles it. */
@Composable
private fun DisplayCheck(title: String, detail: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .toggleable(checked, enabled = enabled, role = androidx.compose.ui.semantics.Role.Checkbox, onValueChange = onChange)
            .padding(vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Checkbox(checked && enabled, onCheckedChange = null, enabled = enabled)
        Spacer(Modifier.width(Space.m))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CategoriesScreen(vm: AppViewModel, onBack: () -> Unit) {
    val categories by vm.categories.collectAsState()
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var colouring by remember { mutableStateOf<org.jusapps.jusms.data.Category?>(null) }
    val scope = rememberCoroutineScope()
    val tones = AppTheme.colors.categoryTones

    SubScreen("Categories", onBack, fab = {
        androidx.compose.material3.ExtendedFloatingActionButton(
            onClick = { adding = true },
            icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("Add category") },
            containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
        )
    }) { mod ->
        LazyColumn(mod.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Text(
                    "The on-device model reads these descriptions to decide. Switch alerts off to receive a category silently. Tap one to give it a colour.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Space.l, vertical = Space.m),
                )
            }
            item {
                Group {
                    categories.forEach { c ->
                        val tone = c.color?.let { tones.getOrNull(it) }
                        ListItem(
                            // Its colour, if it has one, behind its icon.
                            leadingContent = {
                                Box(
                                    Modifier.size(36.dp).background(tone?.container ?: androidx.compose.ui.graphics.Color.Transparent, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) { Icon(categoryIcon(c.name), null, tint = tone?.onContainer ?: MaterialTheme.colorScheme.onSurfaceVariant) }
                            },
                            headlineContent = { Text(c.name) },
                            supportingContent = { Text(c.description, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                            trailingContent = {
                                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (!c.builtin) IconButton(onClick = { deleting = c.name }) { Icon(Icons.Outlined.Delete, "Delete ${c.name}") }
                                    Switch(c.notify, { on -> scope.launch(Dispatchers.IO) { vm.store.updateCategory(c.name, notify = on) } })
                                }
                            },
                            colors = rowColors,
                            modifier = Modifier.clickable(onClickLabel = "Colour, label and border") { colouring = c },
                        )
                    }
                }
            }
        }
    }

    colouring?.let { picked ->
        // Live, so each change shows at once while the dialog stays open.
        val c = categories.firstOrNull { it.name == picked.name } ?: picked
        AppDialog(
            onDismissRequest = { colouring = null },
            title = { Text(c.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
                    Text("Colour", style = MaterialTheme.typography.titleSmall)
                    // None first, then the colours, wrapping to fit the dialog.
                    val choices = listOf<Int?>(null) + tones.indices
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Space.m),
                        verticalArrangement = Arrangement.spacedBy(Space.m),
                    ) {
                            choices.forEach { i ->
                                val t = i?.let { tones[it] }
                                val chosen = c.color == i
                                Box(
                                    Modifier.size(40.dp).clip(CircleShape)
                                        .background(t?.strong ?: MaterialTheme.colorScheme.surfaceContainerHighest)
                                        .then(if (chosen) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                        .clickable(onClickLabel = t?.name ?: "No colour") {
                                            scope.launch(Dispatchers.IO) { vm.store.setCategoryColor(c.name, i) }
                                        }
                                        .semantics { contentDescription = (t?.name ?: "No colour") + if (chosen) ", chosen" else "" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (t == null) Icon(Icons.Outlined.Block, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    else if (chosen) Icon(Icons.Outlined.Check, null, Modifier.size(20.dp), tint = t.onStrong)
                                }
                        }
                    }
                    Text("When showing All", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = Space.xs))
                    DisplayCheck("Label", "Its name on conversations in the inbox", c.showLabel) {
                        scope.launch(Dispatchers.IO) { vm.store.setCategoryDisplay(c.name, label = it) }
                    }
                    DisplayCheck(
                        "Coloured border",
                        if (c.color == null) "Pick a colour first" else "Around its conversations in the inbox",
                        c.showBorder, enabled = c.color != null,
                    ) { scope.launch(Dispatchers.IO) { vm.store.setCategoryDisplay(c.name, border = it) } }
                }
            },
            confirmButton = { ConfirmButton(onClick = { colouring = null }) { Text("Done") } },
        )
    }

    if (adding) {
        var name by remember { mutableStateOf("") }
        var description by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        AppDialog(
            onDismissRequest = { adding = false },
            title = { Text("New category") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, placeholder = { Text("Work") }, singleLine = true)
                    OutlinedTextField(
                        description, { description = it }, minLines = 2,
                        label = { Text("What belongs here") },
                        placeholder = { Text("Messages from my office, HR and payroll systems") },
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                ConfirmButton(onClick = {
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { vm.store.addCategory(name, description) }
                        if (ok) { adding = false; vm.queueUncertain() } else error = "Pick a different name."
                    }
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } },
        )
    }
    deleting?.let { name ->
        AppDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete $name?") },
            text = { Text("Its messages and sender rules go back to the other categories.") },
            confirmButton = {
                ConfirmButton(destructive = true, onClick = {
                    deleting = null
                    scope.launch(Dispatchers.IO) { vm.store.deleteCategory(name) { "Updates" to 0f }; vm.queueUncertain() }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun RulesScreen(vm: AppViewModel, onBack: () -> Unit) {
    val tick by vm.tick.collectAsState()
    val rules by produceState(emptyList<SenderRule>(), tick) { value = withContext(Dispatchers.IO) { vm.store.senderRules() } }
    val scope = rememberCoroutineScope()
    SubScreen("Sender rules", onBack) { mod ->
        LazyColumn(mod.fillMaxSize()) {
            if (rules.isEmpty()) item { EmptyState("No sender rules yet") }
            if (rules.isEmpty()) item {
                Text(
                    "Long-press a conversation and choose \"Always file this sender as…\", or tick \"every message from this sender\" when you change a message's category.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Space.xl),
                )
            }
            if (rules.isNotEmpty()) item {
                Spacer(Modifier.height(Space.m))
                Group {
                    rules.forEach { r ->
                        ListItem(
                            leadingContent = { Icon(categoryIcon(r.category), null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                            headlineContent = { Text(r.address) },
                            supportingContent = { Text(r.category, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                            trailingContent = {
                                IconButton(onClick = { scope.launch(Dispatchers.IO) { vm.store.deleteSenderRule(r.address); vm.queueUncertain() } }) {
                                    Icon(Icons.Outlined.Delete, "Delete rule for ${r.address}")
                                }
                            },
                            colors = rowColors,
                        )
                    }
                }
            }
        }
    }
}

/** Smart or custom notification buttons, with a preview on three sample messages. */
@Composable
private fun NotificationButtonsDialog(
    smart: Boolean,
    custom: List<Action>,
    onSave: (Boolean, List<Action>) -> Unit,
    onDismiss: () -> Unit,
) {
    var isSmart by remember { mutableStateOf(smart) }
    var chosen by remember { mutableStateOf(custom) }
    val samples = listOf(
        Triple("Bank OTP", "OTP", Snippet("Code", "482913", Snippet.Kind.CODE)),
        Triple("Train booking", "Deliveries", Snippet("PNR", "4521367890", Snippet.Kind.REFERENCE)),
        Triple("A friend", "Personal", null),
    )
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text("Notification buttons") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                item {
                    ModeOption("Smart", "Copy for codes, IDs and links, Reply for people, Delete first for spam.", isSmart) { isSmart = true }
                    ModeOption("Custom", "Your own buttons, in your order. Up to ${NotificationActions.MAX}.", !isSmart) { isSmart = false }
                }
                if (!isSmart) item {
                    Column(Modifier.padding(start = Space.m, top = Space.xs)) {
                        Action.entries.forEach { a ->
                            val index = chosen.indexOf(a)
                            val full = chosen.size >= NotificationActions.MAX && index < 0
                            ListItem(
                                leadingContent = {
                                    androidx.compose.material3.Checkbox(
                                        checked = index >= 0, enabled = !full,
                                        onCheckedChange = { on -> chosen = if (on) chosen + a else chosen - a },
                                    )
                                },
                                headlineContent = { Text(a.title) },
                                supportingContent = {
                                    Text(
                                        when (a) {
                                            Action.COPY -> "The code, ID or link in the message"
                                            Action.REPLY -> "Type a reply without opening the app"
                                            Action.MARK_READ -> "Clears the notification"
                                            Action.DELETE -> "Deletes the messages shown, not the conversation"
                                        },
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                trailingContent = { if (index >= 0) Text("${index + 1}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) },
                                colors = rowColors,
                                modifier = Modifier.clickable(enabled = !full) { chosen = if (index >= 0) chosen - a else chosen + a },
                            )
                        }
                    }
                }
                item {
                    Text(
                        "Preview", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = Space.l, bottom = Space.xs),
                    )
                }
                items(samples) { (who, category, copy) ->
                    val buttons = NotificationActions.choose(isSmart, chosen, category, person = copy == null, copy = copy, canReply = copy == null, canWrite = true)
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(horizontal = Space.l, vertical = Space.m)) {
                            Text(who, style = MaterialTheme.typography.labelLarge)
                            Text(
                                buttons.joinToString("   ") { if (it == Action.COPY) NotificationActions.copyLabel(copy!!) else it.title }.ifEmpty { "No buttons" }.uppercase(),
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = Space.xs),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { ConfirmButton(enabled = isSmart || chosen.isNotEmpty(), onClick = { onSave(isSmart, chosen) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ModeOption(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.padding(start = Space.xs)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The licences of what ships inside the app, read from assets/licenses. */
@Composable
private fun LicencesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val texts = remember {
        listOf(
            "llama.cpp (MIT)" to "licenses/llama.cpp-LICENSE.txt",
            "Inter typeface (SIL Open Font License 1.1)" to "licenses/Inter-OFL.txt",
            "AndroidX, Jetpack Compose, Haze, Kotlin, kotlinx.coroutines (Apache License 2.0)" to "licenses/Apache-2.0.txt",
        ).map { (name, path) -> name to runCatching { context.assets.open(path).bufferedReader().use { it.readText() } }.getOrDefault("") }
    }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open-source licences") },
        text = {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 480.dp)) {
                texts.forEach { (name, text) ->
                    item {
                        Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = Space.m, bottom = Space.xs))
                        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { ConfirmButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** A short list of choices with radio buttons; picking one closes it. */
@Composable
internal fun ChoiceDialog(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEachIndexed { i, label ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable(role = androidx.compose.ui.semantics.Role.RadioButton) { onPick(i) }
                            .padding(vertical = Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(i == selected, null, Modifier.padding(Space.m))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { ConfirmButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** "9:00 am" in the phone's own clock style. */
@Composable
private fun hourLabel(hour: Int): String {
    val c = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, hour); set(java.util.Calendar.MINUTE, 0) }
    return android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(c.time)
}
