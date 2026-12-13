package org.jusapps.jusms.ui

import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.AddToHomeScreen
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jusapps.jusms.classify.SpamSignals
import org.jusapps.jusms.data.SenderGroups
import org.jusapps.jusms.data.Conversation
import org.jusapps.jusms.data.DeliveryState
import org.jusapps.jusms.data.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.outlined.SimCard
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.withContext

private sealed interface Row_ {
    data class Day(val millis: Long) : Row_
    data class Msg(val m: Message, val firstOfRun: Boolean, val lastOfRun: Boolean) : Row_
    /** [count] look-alike messages folded under (or, [open], shown above) the next one. */
    data class Stack(val key: String, val count: Int, val open: Boolean) : Row_
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationScreen(
    vm: AppViewModel,
    threadId: Long,
    initialDraft: String,
    onBack: () -> Unit,
    groupKey: String? = null,
    /** A message to scroll to and highlight ("sms:123"), e.g. from search. */
    focus: String? = null,
    /** Open showing only this category's messages (from a filtered inbox); "All" shows the rest. */
    category: String? = null,
    /** Opened at [focus] from a notification: everything it showed is read, not just that one. */
    readAll: Boolean = false,
) {
    val context = LocalContext.current
    val tick by vm.tick.collectAsState()
    val isDefault by vm.isDefault.collectAsState()
    val conversations by vm.conversations.collectAsState()
    // Known on the first frame from the inbox list in memory, so the right
    // messages (and the cached ones) show at once; then kept up to date.
    val conversation by produceState(
        remember(threadId, groupKey) {
            if (groupKey != null) vm.mergedConversation(groupKey) else conversations.firstOrNull { it.threadId == threadId }
        },
        threadId, groupKey, tick, conversations,
    ) {
        value = if (groupKey != null) vm.mergedConversation(groupKey) else vm.conversation(threadId)
    }
    val threadIds = conversation?.threadIds ?: if (groupKey == null) listOf(threadId) else emptyList()
    // Shown at once from memory when the chat was read lately; null while a
    // first read is under way (the page then fades in, rather than popping).
    val loadedMessages by produceState(vm.cachedMessages(threadIds), threadIds, tick) { value = vm.messages(threadIds) }
    val messages = loadedMessages.orEmpty()
    var expanded by rememberSaveable { mutableStateOf(setOf<String>()) }
    var filter by rememberSaveable { mutableStateOf(category) }
    // A saved draft comes back when you return to the thread.
    var draft by rememberSaveable { mutableStateOf(initialDraft.ifEmpty { if (threadId > 0) org.jusapps.jusms.data.Drafts.get(context, threadId) else "" }) }
    val latestDraft by androidx.compose.runtime.rememberUpdatedState(draft)
    androidx.compose.runtime.DisposableEffect(threadId) {
        onDispose { if (threadId > 0) org.jusapps.jusms.data.Drafts.set(context, threadId, latestDraft) }
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var pickRule by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var grouping by remember { mutableStateOf(false) }
    var editingMembers by remember { mutableStateOf(false) }
    var deletingMessage by remember { mutableStateOf<Message?>(null) }
    // Messages picked by long-press, by "kind:id"; the top bar acts on them.
    var picked by remember(threadId, groupKey) { mutableStateOf(setOf<String>()) }
    var deletingPicked by remember { mutableStateOf(false) }
    var summarising by remember { mutableStateOf(false) }
    // A message whose sender is being replied to from the sheet.
    var replyingTo by remember { mutableStateOf<Message?>(null) }
    val modelReady = remember { org.jusapps.jusms.llm.Assist.available(context) }
    val tap = rememberTap()
    val selecting = picked.isNotEmpty()
    androidx.activity.compose.BackHandler(enabled = selecting) { picked = emptySet() }
    val swipe = remember { SwipePrefs.load(context) }
    var scheduling by remember { mutableStateOf(false) }
    val starred by vm.starred.collectAsState()
    val pinnedMessages by vm.pinnedMessages.collectAsState()
    val simNames by vm.simNames.collectAsState()
    val scheduled by produceState(emptyList<org.jusapps.jusms.data.CategoryStore.Scheduled>(), threadIds, tick) { value = vm.scheduled(threadIds) }
    // Dual SIM: reply from the SIM the conversation last used, switchable.
    val sims = remember { org.jusapps.jusms.sms.Sims.active(context) }
    var sim by rememberSaveable(threadId) { mutableStateOf<Int?>(null) }
    val threadSim = messages.lastOrNull { it.subId >= 0 }?.subId
    val chosenSim = sim ?: threadSim?.takeIf { id -> sims.any { it.id == id } } ?: sims.firstOrNull()?.id
    // Reply suggestions for the last message from a person, made on this phone.
    val replies by produceState(emptyList<String>(), messages.lastOrNull()?.id, conversation?.person) {
        value = emptyList()
        val last = messages.lastOrNull()
        if (conversation?.person == true && last != null && !last.outgoing &&
            System.currentTimeMillis() - last.date < 2 * 86_400_000L && org.jusapps.jusms.search.ConversationPrefs.smartReplies(context)
        ) {
            value = org.jusapps.jusms.search.SmartReplies.cached(last)
                ?: withContext(Dispatchers.IO) { org.jusapps.jusms.search.SmartReplies.suggest(context, messages) }
        }
    }
    val previews = conversation?.person == true && remember { org.jusapps.jusms.search.ConversationPrefs.linkPreviews(context) }
    var recategorise by remember { mutableStateOf<Message?>(null) }
    // A message to set a reminder about (from its menu).
    var remindAbout by remember { mutableStateOf<Message?>(null) }
    // Messages with a reminder set: their bells show filled, and a tap changes or removes it.
    val reminded by produceState(emptyMap<String, org.jusapps.jusms.data.CategoryStore.Reminder>(), tick) {
        value = withContext(Dispatchers.IO) {
            org.jusapps.jusms.data.CategoryStore.get(context).reminders().filter { it.msgKey != null }.associateBy { it.msgKey!! }
        }
    }
    remindAbout?.let { m ->
        val what = "${conversation?.title ?: m.address}: " + m.body.replace('\n', ' ').take(80)
        // A time read from the message, by rules or the local model, offered first.
        var finding by remember(m.id) { mutableStateOf(true) }
        val suggestion by produceState<org.jusapps.jusms.finance.ReminderSuggest.Suggestion?>(null, m.id) {
            value = withContext(Dispatchers.IO) {
                org.jusapps.jusms.finance.ReminderSuggest.suggest(context, m.body, m.date, m.address, useModel = true, msgKey = "${m.kind.key}:${m.id}")
            }
            finding = false
        }
        val key = "${m.kind.key}:${m.id}"
        val existing = reminded[key]
        ReminderDialog(
            what, onDismiss = { remindAbout = null }, suggestion = suggestion, finding = finding,
            current = existing?.at,
            onRemove = existing?.let { r ->
                {
                    remindAbout = null
                    scope.launch(Dispatchers.IO) { org.jusapps.jusms.finance.Reminders.delete(context, r.id) }
                    android.widget.Toast.makeText(context, "Reminder removed", android.widget.Toast.LENGTH_SHORT).show()
                }
            },
        ) { at ->
            remindAbout = null
            scope.launch(Dispatchers.IO) {
                // One reminder per message: a set one moves, rather than a second being added.
                if (existing != null) org.jusapps.jusms.finance.Reminders.snooze(context, existing.id, at)
                else org.jusapps.jusms.finance.Reminders.add(context, key, m.threadId, null, what, at)
            }
            android.widget.Toast.makeText(context, if (existing != null) "Reminder moved" else "Reminder set", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    // What was unread when the chat opened (before it's marked read): what "Catch up" reads.
    var unreadAtOpen by remember(threadIds) { mutableStateOf<List<Message>?>(null) }
    LaunchedEffect(threadIds, messages.size) {
        if (unreadAtOpen == null && messages.isNotEmpty()) unreadAtOpen = messages.filter { !it.read && !it.outgoing }
        if (focus != null && !readAll) {
            // Opened at one message (Unread, a category, search): that one is read.
            messages.firstOrNull { "${it.kind.key}:${it.id}" == focus && !it.read && !it.outgoing }?.let { vm.markMessageRead(it) }
        } else if (messages.any { !it.read && !it.outgoing } || conversation?.unread == true) {
            vm.markRead(threadIds)
        }
    }
    // Catch up: people's chats with 5+ unread (one thread, one topic). Business
    // chats mix unrelated messages; they get quick facts instead.
    val catchUp = unreadAtOpen.orEmpty().takeLast(15)
    val canCatchUp = modelReady && conversation?.person == true && (unreadAtOpen?.size ?: 0) >= 5

    val title = conversation?.title ?: ""
    val merged = conversation?.merged == true
    val address = conversation?.addresses?.singleOrNull()
    // Sender IDs can't receive texts; no composer for them.
    val canReply = !merged && address != null && address.none { it.isLetter() }
    val showSender = merged
    val business = conversation != null && !conversation!!.person
    // Everything below over all the messages is remembered (typing recomposes
    // this screen) and the heavy parts run off the main thread: a big merged
    // group has thousands of messages.
    val counts = remember(messages) { messages.filter { !it.outgoing && it.category != null }.groupingBy { it.category!! }.eachCount() }
    // Filtering only hides other messages; the thread itself is untouched.
    val shown = remember(messages, filter) { if (filter == null) messages else messages.filter { !it.outgoing && it.category == filter } }
    val facts by produceState(emptyList<org.jusapps.jusms.classify.QuickFacts.Fact>(), messages, business) {
        value = if (!business) emptyList() else withContext(Dispatchers.Default) {
            org.jusapps.jusms.classify.QuickFacts.find(
                messages.map { org.jusapps.jusms.classify.QuickFacts.Msg("${it.kind.key}:${it.id}", it.body, it.date, it.outgoing, it.category) },
                System.currentTimeMillis(),
            ) { m -> org.jusapps.jusms.classify.Snippets.find(m.body, m.category).firstOrNull { it.kind == org.jusapps.jusms.classify.Snippet.Kind.CODE }?.value }
        }
    }
    // A searched-for message must be visible: unfold the stack that holds it.
    // A fact chip's message to jump to, else the search result's. Each tap is
    // a new jump (seq), so tapping the same chip again scrolls and outlines again.
    var jump by remember { mutableStateOf<Pair<String, Int>?>(null) }
    // Which chip was tapped (two facts can come from one message).
    var tappedFact by remember { mutableStateOf<org.jusapps.jusms.classify.QuickFacts.Kind?>(null) }
    // Opened as usual with unread messages: start at the first one, and flash it.
    val firstUnread = unreadAtOpen?.minByOrNull { it.date }?.let { "${it.kind.key}:${it.id}" }
    val want = jump?.first ?: focus ?: firstUnread
    var highlight by remember(jump, focus, firstUnread) { mutableStateOf(want) }
    // Null until first built; a rebuild (filter, unfold) keeps the old rows on
    // screen until the new ones are ready, so nothing blanks.
    val builtRows by produceState<List<Row_>?>(null, shown, expanded, business, want) {
        value = withContext(Dispatchers.Default) {
            val built = buildRows(shown, stack = business, expanded = expanded)
            if (want == null || built.any { it is Row_.Msg && "${it.m.kind.key}:${it.m.id}" == want }) built
            else buildRows(shown, stack = false)
        }
    }
    val rows = builtRows.orEmpty()
    val reversedRows = remember(rows) { rows.asReversed() }
    // Ready while the screen is still fading in: shown at once (the screen's
    // own fade covers it). A slow first read fades in instead of popping.
    val opened = remember { android.os.SystemClock.uptimeMillis() }
    val contentAlpha = remember { androidx.compose.animation.core.Animatable(0f) }
    val ready = loadedMessages != null && builtRows != null
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        if (android.os.SystemClock.uptimeMillis() - opened < 300) contentAlpha.snapTo(1f)
        else contentAlpha.animateTo(1f, androidx.compose.animation.core.tween(180))
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var scrolled by remember(jump, focus, firstUnread) { mutableStateOf(false) }
    // Counts jumps that have landed: the target's beat replays on each, even on
    // the same message (a fact pill tapped again).
    var beatSeq by remember { mutableStateOf(0) }
    // The last jump whose beat has played: each plays once.
    var playedSeq by remember { mutableStateOf(0) }
    LaunchedEffect(rows, jump, focus, firstUnread) {
        if (want == null || scrolled) return@LaunchedEffect
        val index = reversedRows.indexOfFirst { it is Row_.Msg && "${it.m.kind.key}:${it.m.id}" == want }
        if (index >= 0) {
            if (jump != null) listState.animateScrollToItem(index) else listState.scrollToItem(index)
            scrolled = true
            highlight = want
            beatSeq++
        }
    }
    // Its own timer: a reload (e.g. the message just marked read) restarts the
    // effect above, which must not keep the highlight on for good.
    LaunchedEffect(scrolled, want) {
        if (scrolled && want != null) {
            kotlinx.coroutines.delay(2000)
            highlight = null
        }
    }

    Scaffold(
        topBar = {
            if (selecting) {
                val chosen = messages.filter { "${it.kind.key}:${it.id}" in picked }.sortedBy { it.date }
                val allStarred = chosen.isNotEmpty() && chosen.all { "${it.kind.key}:${it.id}" in starred }
                val joined = chosen.joinToString("\n\n") { it.body }
                TopAppBar(
                    navigationIcon = { IconTip("Done") { IconButton(onClick = { picked = emptySet() }) { Icon(Icons.Outlined.Close, "Done") } } },
                    title = { Text("${picked.size} selected") },
                    actions = {
                        IconTip("Copy") { IconButton(onClick = { copyText(context, "Messages", joined); picked = emptySet() }) { Icon(Icons.Outlined.ContentCopy, "Copy") } }
                        IconTip("Share") {
                            IconButton(onClick = {
                                runCatching {
                                    context.startActivity(android.content.Intent.createChooser(
                                        android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, joined), null))
                                }
                                picked = emptySet()
                            }) { Icon(Icons.Outlined.Share, "Share") }
                        }
                        IconTip(if (allStarred) "Unstar" else "Star") {
                            IconButton(onClick = { chosen.forEach { vm.setStarred(it, !allStarred) }; picked = emptySet() }) {
                                Icon(if (allStarred) Icons.Filled.Star else Icons.Outlined.StarOutline, if (allStarred) "Unstar" else "Star")
                            }
                        }
                        IconTip("Delete") { IconButton(onClick = { deletingPicked = true }) { Icon(Icons.Outlined.Delete, "Delete") } }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = AppTheme.colors.selectionBar,
                        titleContentColor = AppTheme.colors.onSelectionBar,
                        navigationIconContentColor = AppTheme.colors.onSelectionBar,
                        actionIconContentColor = AppTheme.colors.onSelectionBar,
                    ),
                )
            } else TopAppBar(
                title = {
                    // A named group's title opens its sender list.
                    val editable = conversation?.groupKey?.startsWith("g:") == true
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = editable, onClickLabel = "Edit senders in group") { editingMembers = true }
                            .padding(end = Space.m),
                    ) {
                        Avatar(title, size = 36.dp)
                        Spacer(Modifier.width(Space.m))
                        Column {
                            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                            val sub = when {
                                merged && (conversation?.senderCount ?: 1) > 1 -> "${conversation?.senderCount} senders · ${conversation?.addresses?.size} sender IDs"
                                merged -> "${conversation?.addresses?.size} sender IDs"
                                else -> conversation?.addresses?.joinToString()?.takeIf { it != title } ?: conversation?.category
                            }
                            if (sub != null) {
                                Text(sub, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                        }
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More options") }
                    AppDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (address != null || merged) {
                            AppMenuItem(
                                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Label, null) },
                                text = { Text("File as…") },
                                onClick = { menu = false; pickRule = true },
                            )
                        }
                        conversation?.groupKey?.takeIf { it.startsWith("g:") }?.let {
                            AppMenuItem(leadingIcon = { Icon(Icons.Outlined.Groups, null) }, text = { Text("Edit senders") }, onClick = { menu = false; editingMembers = true })
                        }
                        conversation?.takeIf { vm.groupableKeys(it).isNotEmpty() }?.let { c ->
                            AppMenuItem(
                                leadingIcon = { Icon(Icons.Outlined.DriveFileMove, null) },
                                text = { Text(if (c.groupKey?.startsWith("g:") == true) "Move to group…" else "Add to group…") },
                                onClick = { menu = false; grouping = true },
                            )
                        }
                        if (canCatchUp) {
                            AppMenuItem(
                                leadingIcon = { Icon(Icons.Outlined.AutoAwesome, null) },
                                text = { Text("Catch up") },
                                onClick = { menu = false; summarising = true },
                            )
                        }
                        conversation?.takeIf { !it.archived }?.let { c ->
                            AppMenuItem(
                                leadingIcon = { Icon(Icons.Outlined.PushPin, null) },
                                text = { Text(if (c.pinned) "Unpin" else "Pin to top") },
                                onClick = { menu = false; vm.setPinned(c, !c.pinned) },
                            )
                        }
                        // One thread (not a merged group): it can go on the home screen.
                        if (!merged && threadId > 0 && address != null) {
                            AppMenuItem(
                                leadingIcon = { Icon(Icons.Outlined.AddToHomeScreen, null) },
                                text = { Text("Add to home screen") },
                                onClick = {
                                    menu = false
                                    if (!org.jusapps.jusms.sms.ConversationShortcuts.pinToHome(context, threadId, address, title)) {
                                        android.widget.Toast.makeText(context, "Your home screen app can't add shortcuts", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                },
                            )
                        }
                        conversation?.takeIf { !it.isGroup }?.let { c ->
                            AppMenuItem(
                                leadingIcon = { Icon(Icons.Outlined.Block, null) },
                                text = { Text(if (c.blocked) "Unblock" else "Block") },
                                onClick = { menu = false; vm.setBlocked(c, !c.blocked) },
                            )
                        }
                        AppMenuItem(leadingIcon = { Icon(Icons.Outlined.Delete, null) }, text = { Text("Delete") }, onClick = { menu = false; confirmDelete = true })
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            Column(Modifier.imePadding().navigationBarsPadding()) {
            if (scheduled.isNotEmpty()) ScheduledList(vm, scheduled, onEdit = { s -> draft = s.body; vm.cancelScheduled(s.id) })
            if (replies.isNotEmpty() && draft.isEmpty() && canReply && isDefault) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = Space.m, vertical = Space.xs),
                    horizontalArrangement = Arrangement.spacedBy(PillDefaults.Spacing),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item { Icon(Icons.Outlined.AutoAwesome, "Suggested replies", Modifier.size(PillDefaults.IconSize), tint = MaterialTheme.colorScheme.primary) }
                    items(replies) { r -> Pill(r, tone = PillTone.Neutral, onClick = { draft = r }) }
                }
            }
            if (canReply || (conversation?.isGroup == true)) Composer(
                enabled = isDefault && address != null,
                hint = when {
                    !isDefault -> "Set Jusms as your SMS app to reply"
                    address == null -> "Group replies aren't supported yet"
                    else -> "Message"
                },
                draft = draft,
                onDraft = { draft = it },
                sims = sims,
                sim = chosenSim,
                onSim = { sim = it },
                onSchedule = { scheduling = true },
                onSend = {
                    val text = draft
                    draft = ""
                    org.jusapps.jusms.data.Drafts.set(context, threadId, "")
                    scope.launch { listState.animateScrollToItem(0) }
                    vm.send(address!!, text, threadId, chosenSim) { ok ->
                        if (!ok) {
                            draft = text
                            Toast.makeText(context, "Couldn't send", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            )
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().graphicsLayer { alpha = contentAlpha.value }) {
            if (counts.size > 1 || filter != null) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.xs),
                    horizontalArrangement = Arrangement.spacedBy(PillDefaults.Spacing),
                ) {
                    item { FilterPill("All", null, filter == null, 0) { filter = null } }
                    items(counts.entries.sortedByDescending { it.value }.map { it.key }) { cat ->
                        FilterPill(cat, cat, filter == cat, 0) { filter = if (filter == cat) null else cat }
                    }
                }
            }
            // Pinned messages: the latest pin shows; a tap jumps to it and shows the next.
            val pins = remember(messages, pinnedMessages) {
                messages.filter { "${it.kind.key}:${it.id}" in pinnedMessages }.sortedByDescending { pinnedMessages["${it.kind.key}:${it.id}"] }
            }
            if (pins.isNotEmpty()) {
                var pinIndex by remember { mutableStateOf(0) }
                val at = pinIndex % pins.size
                val current = pins[at]
                Surface(
                    onClick = {
                        tap.tap()
                        filter = null
                        tappedFact = null
                        jump = "${current.kind.key}:${current.id}" to ((jump?.second ?: 0) + 1)
                        pinIndex = at + 1
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.xs),
                ) {
                    Row(Modifier.padding(start = Space.m, top = Space.s, bottom = Space.s), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.PushPin, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(Space.m))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (pins.size > 1) "Pinned · ${at + 1} of ${pins.size}" else "Pinned",
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                current.body.replace(Regex("\\s+"), " ").ifBlank { "Picture message" },
                                style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconTip("Unpin") {
                            IconButton(onClick = { vm.setMessagePinned(current, false) }) { Icon(Icons.Outlined.Close, "Unpin") }
                        }
                    }
                }
            }
            // People: catch up on a pile of unread. Business: the facts that matter, by rules.
            if (canCatchUp) {
                Row(Modifier.padding(horizontal = Space.l, vertical = Space.xs)) {
                    Pill("Catch up on ${unreadAtOpen?.size} unread", icon = Icons.Outlined.AutoAwesome, tone = PillTone.Accent, onClick = { summarising = true })
                }
            }
            if (business && facts.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.xs),
                    horizontalArrangement = Arrangement.spacedBy(PillDefaults.Spacing),
                ) {
                    items(facts, key = { it.kind }) { f ->
                        // Lit while its message is outlined: says what the tap did.
                        val showing = highlight != null && highlight == f.key && tappedFact == f.kind
                        Pill(
                            f.text, icon = factIcon(f.kind), mono = f.kind == org.jusapps.jusms.classify.QuickFacts.Kind.Code,
                            tone = if (showing) PillTone.Selected else PillTone.Neutral,
                            description = if (f.kind == org.jusapps.jusms.classify.QuickFacts.Kind.Code) "Copy ${f.text}" else "Show the message: ${f.text}",
                            onClick = {
                                // The pill ticks itself (Feedback.kt).
                                if (f.kind == org.jusapps.jusms.classify.QuickFacts.Kind.Code) copyText(context, "Code", f.value.orEmpty())
                                else { filter = null; tappedFact = f.kind; jump = f.key to ((jump?.second ?: 0) + 1) }
                            },
                        )
                    }
                }
            }
            // Pinch to resize message text; kept for every conversation.
            val prefs = remember { context.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE) }
            var textScale by remember { mutableStateOf(prefs.getFloat("text_scale", 1f)) }
            val density = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, density.fontScale * textScale),
            ) {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
                    awaitEachGesture {
                        var changed = false
                        do {
                            val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            if (event.changes.count { it.pressed } >= 2) {
                                val zoom = event.calculateZoom()
                                if (zoom != 1f) {
                                    textScale = (textScale * zoom).coerceIn(0.85f, 1.8f)
                                    changed = true
                                }
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (changed) prefs.edit().putFloat("text_scale", textScale).apply()
                    }
                },
                contentPadding = PaddingValues(horizontal = Space.m, vertical = Space.m),
            ) {
                items(reversedRows, key = {
                    when (it) {
                        is Row_.Day -> "d${dayKey(it.millis)}"
                        is Row_.Msg -> "${it.m.kind}:${it.m.id}"
                        is Row_.Stack -> "s${it.key}"
                    }
                }) { row ->
                    when (row) {
                        is Row_.Day -> DayHeader(row.millis)
                        is Row_.Stack -> StackToggle(row) {
                            expanded = if (row.open) expanded - row.key else expanded + row.key
                        }
                        is Row_.Msg -> {
                            val key = "${row.m.kind.key}:${row.m.id}"
                            fun side(action: MessageSwipe): SwipeSide? = when (action) {
                                MessageSwipe.None -> null
                                MessageSwipe.Star -> SwipeSide(if (key in starred) "Unstar" else "Star", action.icon!!) { vm.setStarred(row.m, key !in starred) }
                                MessageSwipe.Copy -> SwipeSide("Copy", action.icon!!) { copyText(context, "message", row.m.body) }
                                MessageSwipe.Share -> SwipeSide("Share", action.icon!!) {
                                    context.startActivity(android.content.Intent.createChooser(
                                        android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, row.m.body), null))
                                }
                                MessageSwipe.Category -> if (row.m.outgoing) null else SwipeSide("Change category", action.icon!!) { recategorise = row.m }
                                MessageSwipe.Delete -> SwipeSide("Delete", action.icon!!, destructive = true) { deletingMessage = row.m }
                            }
                            SwipeActions(side(swipe.messageRight), side(swipe.messageLeft), enabled = !selecting, background = MaterialTheme.colorScheme.background) {
                            MessageBubble(
                            row.m, row.firstOfRun, row.lastOfRun,
                            sender = if (showSender && !row.m.outgoing) row.m.address else null,
                            name = title,
                            beatToken = beatSeq.takeIf { it > playedSeq && highlight == "${row.m.kind.key}:${row.m.id}" },
                            onBeatPlayed = { playedSeq = beatSeq },
                            starred = "${row.m.kind.key}:${row.m.id}" in starred,
                            onStar = { vm.setStarred(row.m, "${row.m.kind.key}:${row.m.id}" !in starred) },
                            pinned = "${row.m.kind.key}:${row.m.id}" in pinnedMessages,
                            onPin = { vm.setMessagePinned(row.m, "${row.m.kind.key}:${row.m.id}" !in pinnedMessages) },
                            onRemind = { remindAbout = row.m },
                            reminderSet = "${row.m.kind.key}:${row.m.id}" in reminded,
                            preview = previews,
                            sim = simNames[row.m.subId],
                            onRecategorise = { recategorise = row.m },
                            onDelete = { vm.deleteMessage(row.m) },
                            selecting = selecting,
                            picked = key in picked,
                            onPick = { picked = if (key in picked) picked - key else picked + key },
                            // Only where this chat's own box doesn't already go to them (groups).
                            onReply = row.m.takeIf { !it.outgoing && isDefault && canTextBack(it.address) && !canReply }
                                ?.let { msg -> { replyingTo = msg } },
                            )
                            }
                        }
                    }
                }
            }
            }
        }
    }

    if (scheduling && address != null) {
        ScheduleDialog(onDismiss = { scheduling = false }) { at ->
            scheduling = false
            vm.schedule(address, threadId, draft, at, chosenSim)
            draft = ""
            org.jusapps.jusms.data.Drafts.set(context, threadId, "")
        }
    }
    if (editingMembers) conversation?.groupKey?.removePrefix("g:")?.let { name ->
        GroupMembersDialog(vm, name, onDismiss = { editingMembers = false })
    }
    if (summarising) {
        val summary by produceState<String?>(null, catchUp) {
            value = withContext(Dispatchers.IO) {
                runCatching { org.jusapps.jusms.llm.Assist.summarise(context, title, catchUp) }.getOrNull() ?: ""
            }
        }
        AppDialog(
            onDismissRequest = { summarising = false },
            icon = { Icon(Icons.Outlined.AutoAwesome, null) },
            title = { Text("Catch up") },
            text = {
                when (val s = summary) {
                    null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(Space.m))
                        Text("Reading ${catchUp.size} unread messages on this phone…")
                    }
                    "" -> Text("Couldn't summarise this conversation.")
                    else -> Column {
                        Text(s, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(Space.m))
                        Text("Made on this phone from ${catchUp.size} unread messages. Check anything important.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { ConfirmButton(onClick = { summarising = false }) { Text("Close") } },
            dismissButton = {
                summary?.takeIf { it.isNotEmpty() }?.let { s ->
                    IconTip("Copy") { IconButton(onClick = { copyText(context, "Summary", s) }) { Icon(Icons.Outlined.ContentCopy, "Copy") } }
                }
            },
        )
    }
    replyingTo?.let { msg ->
        QuickReplySheet(
            to = msg, name = if (merged) msg.address else title, vm = vm,
            onDismiss = { replyingTo = null },
        )
    }
    if (deletingPicked) {
        val n = picked.size
        AppDialog(
            onDismissRequest = { deletingPicked = false },
            icon = { Icon(Icons.Outlined.Delete, null) },
            title = { Text(if (n == 1) "Delete message?" else "Delete $n messages?") },
            text = { Text(deleteNote()) },
            confirmButton = {
                ConfirmButton(destructive = true, onClick = {
                    messages.filter { "${it.kind.key}:${it.id}" in picked }.forEach { vm.deleteMessage(it) }
                    picked = emptySet(); deletingPicked = false
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingPicked = false }) { Text("Cancel") } },
        )
    }
    deletingMessage?.let { m ->
        AppDialog(
            onDismissRequest = { deletingMessage = null },
            title = { Text("Delete message?") },
            text = { Text(deleteNote()) },
            confirmButton = { ConfirmButton(destructive = true, onClick = { vm.deleteMessage(m); deletingMessage = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deletingMessage = null }) { Text("Cancel") } },
        )
    }
    if (grouping && conversation != null) {
        GroupPickerDialog(
            vm, listOf(conversation!!), onDismiss = { grouping = false },
            onDone = {
                grouping = false
                // This screen showed the old row; the grouped one replaces it in the inbox.
                onBack()
            },
        )
    }
    if (confirmDelete) {
        AppDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete conversation?") },
            text = { Text("All messages from $title will be deleted. ${deleteNote()}") },
            confirmButton = {
                ConfirmButton(destructive = true, onClick = { confirmDelete = false; vm.deleteThreads(threadIds); onBack() }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
    if (pickRule && conversation != null) {
        CategoryPicker(
            vm = vm, title = "File everything from $title as", current = conversation?.category,
            onPick = { cat -> conversation?.addresses?.forEach { vm.setSenderRule(it, cat) }; pickRule = false },
            onDismiss = { pickRule = false },
        )
    }
    recategorise?.let { m ->
        var forSender by remember(m) { mutableStateOf(false) }
        CategoryPicker(
            vm = vm, title = "Category for this message", current = m.category,
            onPick = { vm.setCategory(m, it, forSender); recategorise = null },
            onDismiss = { recategorise = null },
            extra = {
                Surface(onClick = { forSender = !forSender }, shape = RoundedCornerShape(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = Space.m)) {
                        Checkbox(checked = forSender, onCheckedChange = { forSender = it })
                        Text("Also for every message from ${m.address}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
        )
    }
}

/**
 * Day headers; runs of consecutive messages from the same side within a few
 * minutes (their bubbles join up); and, with [stack], look-alike messages
 * folded: of several in a row that share a template (the same OTP or
 * recharge text with new numbers) only the newest shows, unless its stack
 * key is in [expanded].
 */
private fun buildRows(messages: List<Message>, stack: Boolean = false, expanded: Set<String> = emptySet()): List<Row_> {
    // Visible messages, each maybe preceded by a stack toggle.
    val units = ArrayList<Pair<Row_.Stack?, Message>>()
    val templates = if (stack) messages.map { if (it.outgoing) null else SenderGroups.template(it.body) } else emptyList()
    var i = 0
    while (i < messages.size) {
        var j = i
        if (stack && templates[i] != null && templates[i]!!.length >= 24) {
            while (j + 1 < messages.size && templates[j + 1] == templates[i]) j++
        }
        if (j > i) {
            val key = "${messages[i].kind}:${messages[i].id}"
            val open = key in expanded
            val toggle = Row_.Stack(key, j - i, open)
            if (open) {
                units += toggle to messages[i]
                for (k in i + 1..j) units += null to messages[k]
            } else {
                units += toggle to messages[j]
            }
        } else {
            units += null to messages[i]
        }
        i = j + 1
    }
    val rows = ArrayList<Row_>()
    var lastDay = -1
    val days = IntArray(units.size) { dayKey(units[it].second.date) }
    fun joined(a: Int, b: Int, am: Message?, bm: Message?) =
        am != null && bm != null && am.outgoing == bm.outgoing && days[a] == days[b] &&
            kotlin.math.abs(bm.date - am.date) < 5 * 60_000
    units.forEachIndexed { n, (toggle, m) ->
        val day = days[n]
        if (day != lastDay) {
            rows += Row_.Day(m.date)
            lastDay = day
        }
        if (toggle != null) rows += toggle
        val prev = units.getOrNull(n - 1)?.takeIf { toggle == null }?.second
        val next = units.getOrNull(n + 1)?.takeIf { it.first == null }?.second
        rows += Row_.Msg(m, firstOfRun = !joined(n - 1, n, prev, m), lastOfRun = !joined(n, n + 1, m, next))
    }
    return rows
}

@Composable
private fun StackToggle(row: Row_.Stack, onToggle: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(top = Space.m)) {
        Row(
            Modifier
                .clip(CircleShape)
                .clickable(onClick = onToggle)
                .padding(horizontal = Space.m, vertical = Space.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (row.open) Icons.Outlined.UnfoldLess else Icons.Outlined.UnfoldMore, null,
                Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(Space.s))
            Text(
                if (row.open) "Fold ${row.count + 1} similar messages"
                else "${row.count} earlier message${if (row.count == 1) "" else "s"} like this",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DayHeader(millis: Long) {
    Box(Modifier.fillMaxWidth().padding(vertical = Space.l), contentAlignment = Alignment.Center) {
        Text(dayLabel(millis), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun MessageBubble(
    m: Message,
    first: Boolean,
    last: Boolean,
    sender: String? = null,
    /** Who the conversation is with: heads the message's menu. */
    name: String = "",
    /** Changes on each jump that lands on this message (null: none): plays the beat. */
    beatToken: Any? = null,
    /** The beat for [beatToken] has played. */
    onBeatPlayed: () -> Unit = {},
    starred: Boolean = false,
    onStar: () -> Unit = {},
    /** Pinned at the top of the chat. */
    pinned: Boolean = false,
    onPin: () -> Unit = {},
    /** Set a reminder about this message (its bell). */
    onRemind: () -> Unit = {},
    /** A reminder is set on it: the bell shows filled. */
    reminderSet: Boolean = false,
    /** Show a preview card for the first link (people's messages only). */
    preview: Boolean = false,
    /** The SIM's name, when the phone has used more than one. */
    sim: String? = null,
    onRecategorise: () -> Unit,
    onDelete: () -> Unit,
    /** Messages are being picked: a tap picks this one too. */
    selecting: Boolean = false,
    picked: Boolean = false,
    /** Long-press, or a tap while picking: pick or unpick it. */
    onPick: () -> Unit = {},
    /** Reply to this message's sender, from its actions (null: no need, or they can't get texts). */
    onReply: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val mine = m.outgoing
    // Spam says why, in the card: the reasons, or that it was filed as spam.
    val scam = remember(m.body, m.category) {
        if (mine || m.category != "Spam") null
        else SpamSignals.analyze(m.address, m.body, isContact = false).reasons
    }
    // Links, numbers, codes and IDs in the text; spam's links stay inert.
    val entities = remember(m.body, m.category, scam) {
        findEntities(m.body, m.category, links = scam == null).filter { !mine || !it.copyOnly }
    }
    // Translation by the on-device model, into the phone's language.
    val scope = rememberCoroutineScope()
    val canTranslate = remember(m.body) { org.jusapps.jusms.llm.Assist.available(context) && org.jusapps.jusms.llm.Assist.mightNeedTranslation(m.body) }
    var translated by remember(m.id) { mutableStateOf<String?>(null) }
    var translating by remember(m.id) { mutableStateOf(false) }
    var showTranslation by remember(m.id) { mutableStateOf(false) }
    val onTranslate: () -> Unit = {
        if (translated != null) showTranslation = !showTranslation
        else if (!translating) {
            translating = true
            scope.launch {
                translated = withContext(Dispatchers.IO) { org.jusapps.jusms.llm.Assist.translate(context, m.body) }
                translating = false
                showTranslation = translated != null
                if (translated == null) android.widget.Toast.makeText(context, "Couldn't translate this message", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    // A date in the message: the model can put it in the calendar.
    val canFindEvent = remember(m.body) {
        org.jusapps.jusms.classify.EventRules.find(m.body, m.date) != null ||
            (org.jusapps.jusms.llm.Assist.available(context) && org.jusapps.jusms.llm.Assist.mentionsDate(m.body))
    }
    // The model reads the message again (its date and time): a reminder set on
    // it moves to what it reads; otherwise the reminder dialog opens with it.
    val canReadAgain = remember(m.body) {
        !mine && org.jusapps.jusms.llm.Assist.available(context) && org.jusapps.jusms.llm.Insights.worthReading(m.body)
    }
    val readAgain: () -> Unit = {
        android.widget.Toast.makeText(context, "Reading with AI…", android.widget.Toast.LENGTH_SHORT).show()
        scope.launch {
            val key = "${m.kind.key}:${m.id}"
            val read = withContext(Dispatchers.IO) {
                runCatching { org.jusapps.jusms.llm.Insights.read(context, key, m.body, m.date, force = true) }.getOrNull()
            }
            val event = read?.event
            when {
                read == null -> android.widget.Toast.makeText(context, "Couldn't read this message", android.widget.Toast.LENGTH_SHORT).show()
                event == null -> android.widget.Toast.makeText(context, "No date or time found", android.widget.Toast.LENGTH_SHORT).show()
                else -> {
                    val set = withContext(Dispatchers.IO) { org.jusapps.jusms.data.CategoryStore.get(context).reminderFor(key)?.takeIf { !it.done } }
                    val whenText = android.text.format.DateFormat.format(if (event.allDay) "EEE d MMM" else "EEE d MMM, h:mm a", event.start)
                    if (set != null) {
                        val at = withContext(Dispatchers.IO) {
                            org.jusapps.jusms.finance.Reminders.afterRead(context, key, m.threadId, m.address, m.body, m.date, m.category)
                        }
                        val reminder = at?.let { ". Reminder " + android.text.format.DateFormat.format("EEE h:mm a", it) }.orEmpty()
                        android.widget.Toast.makeText(context, "$whenText$reminder", android.widget.Toast.LENGTH_LONG).show()
                    } else {
                        android.widget.Toast.makeText(context, "Found: $whenText", android.widget.Toast.LENGTH_SHORT).show()
                        onRemind()
                    }
                }
            }
        }
    }
    val addToCalendar: () -> Unit = {
        android.widget.Toast.makeText(context, "Reading the date…", android.widget.Toast.LENGTH_SHORT).show()
        scope.launch {
            val event = withContext(Dispatchers.IO) { runCatching { org.jusapps.jusms.llm.Assist.findEvent(context, m.body, m.date, "${m.kind.key}:${m.id}") }.getOrNull() }
            if (event == null) {
                android.widget.Toast.makeText(context, "No date to add found in this message", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                // The calendar app opens with it filled in; nothing is saved until the user does.
                // The type is given, not looked up: since Android 11 this app
                // can't see the calendar provider, so the lookup would fail.
                val intent = android.content.Intent(android.content.Intent.ACTION_INSERT)
                    .setDataAndType(android.provider.CalendarContract.Events.CONTENT_URI, "vnd.android.cursor.dir/event")
                    .putExtra(android.provider.CalendarContract.Events.TITLE, event.title)
                    .putExtra(android.provider.CalendarContract.Events.DESCRIPTION, m.body)
                    .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.startMillis)
                    .putExtra(android.provider.CalendarContract.EXTRA_EVENT_ALL_DAY, event.allDay)
                runCatching { context.startActivity(intent) }.onFailure {
                    android.widget.Toast.makeText(context, "No calendar app on this phone", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    val big = 20.dp
    val small = 6.dp
    // Runs of messages from one side join up: the inner corners on that side tighten.
    val shape = if (mine) {
        RoundedCornerShape(big, if (first) big else small, if (last) big else small, big)
    } else {
        RoundedCornerShape(if (first) big else small, big, big, if (last) big else small)
    }
    val muted = if (mine) AppTheme.colors.onBubbleMine.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant
    // Bubbles take the width they need, up to the screen less a gutter on the
    // other side: long messages wrap into fewer lines than a fixed max width.
    var tapAt by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var selectingText by remember { mutableStateOf(false) }
    // Where the bubble is in its row: the toolbar's anchor.
    var bubble by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val tap = rememberTap()
    if (selectingText) SelectTextSheet(m.body, onDismiss = { selectingText = false })
    Box(
        Modifier.fillMaxWidth().padding(top = if (first) Space.s else Space.hair)
            .padding(start = if (mine) Space.xxl else 0.dp, end = if (mine) 0.dp else Space.xxl)
            // Where the finger went down: the menu opens there. A hard
            // press selects the text instead.
            .hardPress(onTap = { tapAt = it }, onHardPress = {
                if (!selecting) {
                    tap.longPress()
                    menu = false
                    selectingText = true
                }
            }, onLongPress = {
                tap.longPress()
                menu = false
                onPick()
            })
            // A picked message's row is tinted, as in the inbox.
            .then(if (picked) Modifier.background(AppTheme.colors.pickedTint, RoundedCornerShape(12.dp)) else Modifier),
        contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        // Jumped to: the app's beat, a small hop (Feedback.kt), once per jump.
        val beat = rememberBeat(beatToken, onBeatPlayed)
        val base = if (mine) AppTheme.colors.bubbleMine else AppTheme.colors.bubbleTheirs
        val ink = if (mine) AppTheme.colors.onBubbleMine else AppTheme.colors.onBubbleTheirs
        // The bubble, and on its top corner a bell: any message can become a reminder.
        Box(Modifier.beat(beat).onGloballyPositioned { bubble = it.boundsInParent() }) {
        Surface(
            shape = shape,
            color = base,
            contentColor = ink,
            border = if (picked) androidx.compose.foundation.BorderStroke(3.dp, if (mine) AppTheme.colors.onBubbleMine.copy(alpha = 0.6f) else AppTheme.colors.picked) else null,
            modifier = Modifier
                .widthIn(max = 560.dp)
                .clip(shape)
                // Tap: the message's actions (or pick it, while picking).
                // Long-press (picks it) is caught on the row, above the text.
                .clickable(onClickLabel = if (selecting) "Select" else "Message options") { tap.tap(); if (selecting) onPick() else menu = true }
                .semantics { onLongClick(label = "Select") { onPick(); true } },
        ) {
            Column(Modifier.padding(start = Space.l, end = Space.l, top = Space.m, bottom = Space.s)) {
                // In a group: which sender ID this one came from, as a header.
                if (sender != null) {
                    Text(
                        sender, style = MaterialTheme.typography.labelMedium.merge(MonoCode),
                        color = MaterialTheme.colorScheme.primary, maxLines = 1,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
                if (scam != null) ScamWarning(scam)
                m.images.forEach { MmsImage(it) }
                if (m.body.isNotEmpty()) {
                    val linkColor = if (mine) AppTheme.colors.onBubbleMine else MaterialTheme.colorScheme.primary
                    val openLink = LocalOpenLink.current
                    MessageText(
                        m.body, entities, androidx.compose.material3.LocalContentColor.current, linkColor,
                        onWebLink = { openLink(LinkRequest(it, m.address, m.category, mine, body = m.body)) },
                        onPickTap = if (selecting) onPick else null,
                    )
                    if (translating) {
                        Row(Modifier.padding(top = Space.s), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = muted)
                            Spacer(Modifier.width(Space.s))
                            Text("Translating on this phone…", style = MaterialTheme.typography.labelSmall, color = muted)
                        }
                    }
                    if (showTranslation) translated?.let { t ->
                        androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = Space.m), color = muted.copy(alpha = 0.3f))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Translate, null, Modifier.size(12.dp), tint = muted)
                            Spacer(Modifier.width(Space.xs))
                            Text(org.jusapps.jusms.llm.Assist.deviceLanguage(), style = MaterialTheme.typography.labelSmall, color = muted)
                        }
                        Text(t, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = Space.hair))
                    }
                    if (preview && scam == null) LinkPreviews.linkIn(m.body)?.let { url ->
                        LinkPreviewCard(url) { openLink(LinkRequest(it, m.address, m.category, mine, body = m.body)) }
                    }
                }
                // Footer: star, SIM, sender, category and time, on the side of the bubble's owner.
                Box(Modifier.padding(top = Space.s).align(if (mine) Alignment.End else Alignment.Start)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (pinned) {
                            Icon(Icons.Outlined.PushPin, "Pinned", Modifier.size(12.dp), tint = muted)
                            Spacer(Modifier.width(Space.xs))
                        }
                        if (starred) {
                            Icon(Icons.Filled.Star, "Starred", Modifier.size(12.dp), tint = muted)
                            Spacer(Modifier.width(Space.xs))
                        }
                        if (sim != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "SIM: $sim" },
                            ) {
                                Icon(Icons.Outlined.SimCard, null, Modifier.size(12.dp), tint = muted)
                                Spacer(Modifier.width(3.dp))
                                Text(sim, style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1)
                            }
                            Text(" · ", style = MaterialTheme.typography.labelSmall, color = muted)
                        }
                        if (!mine && m.category != null && scam == null) {
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .clickable(onClickLabel = "Change category", onClick = onRecategorise)
                                    .semantics(mergeDescendants = true) { contentDescription = "Category ${m.category}" },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CategoryTag(m.category, muted, MaterialTheme.typography.labelSmall)
                            }
                            Text(" · ", style = MaterialTheme.typography.labelSmall, color = muted)
                        }
                        Text(
                            clockTime(m.date) + when (m.state) {
                                DeliveryState.SENDING -> " · Sending…"
                                DeliveryState.SENT -> " · Sent"
                                DeliveryState.DELIVERED -> " · Delivered"
                                DeliveryState.FAILED -> " · Not sent"
                                DeliveryState.RECEIVED -> ""
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (m.state == DeliveryState.FAILED) MaterialTheme.colorScheme.error else muted,
                        )
                    }
                }
            }
        }
            if (!selecting) ReminderBell(
                set = reminderSet,
                modifier = Modifier.align(if (mine) Alignment.TopStart else Alignment.TopEnd)
                    .offset(x = if (mine) -Space.m else Space.m, y = -Space.s),
                onClick = onRemind,
            )
        }
        // Covers the bubble: the toolbar goes above or below it, not over its text.
        Box(
            Modifier.align(Alignment.TopStart)
                .offset { androidx.compose.ui.unit.IntOffset(bubble.left.toInt(), bubble.top.toInt()) }
                .size(with(density) { bubble.width.toDp() }, with(density) { bubble.height.toDp() }),
        ) {
        if (menu) {
            fun start(intent: android.content.Intent) = runCatching { context.startActivity(intent) }
            fun dial(n: String) = n.filter { it.isDigit() || it == '+' }
            // The dialer opens with the number in; nothing is called until the user taps call there.
            fun call(n: String) = start(android.content.Intent(android.content.Intent.ACTION_DIAL, Uri.parse("tel:" + dial(n))))
            val number = m.address
            val dialable = number.isNotBlank() && number.none { it.isLetter() }
            val numbers = entities.filter { it.kind == Entity.Kind.Phone }.map { it.value }
                .filter { dial(it).takeLast(10) != dial(number).takeLast(10) }
                .distinctBy { dial(it) }.take(2)
            val ids = entities.filter { it.copyOnly }.distinctBy { it.value }.take(2)
            // Call: the sender, or the one number the message gives.
            val callNumber = if (dialable) number else numbers.singleOrNull()
            val main = buildList {
                // In a group: text this sender back, without starting a new message.
                if (onReply != null) add(ToolAction(Icons.AutoMirrored.Outlined.Reply, "Reply", labelled = true) { onReply() })
                if (callNumber != null) add(ToolAction(Icons.Outlined.Call, "Call", labelled = onReply == null) { call(callNumber) })
                add(ToolAction(Icons.Outlined.ContentCopy, "Copy text", labelled = callNumber == null && onReply == null) { copyText(context, "message", m.body) })
                add(ToolAction(if (starred) Icons.Filled.Star else Icons.Outlined.StarOutline, if (starred) "Unstar" else "Star") { onStar() })
                add(ToolAction(Icons.Outlined.Share, "Share") {
                    start(android.content.Intent.createChooser(
                        android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, m.body), null))
                })
                if (canTranslate || showTranslation) add(ToolAction(Icons.Outlined.Translate, if (showTranslation) "Show original" else "Translate") { onTranslate() })
            }
            // Under ⋮: who it's from, numbers and IDs to call or copy, then the rest.
            val more = buildList {
                // Also reachable by a hard press, where the screen can tell one.
                add(ToolAction(Icons.Outlined.TextFields, "Select text") { selectingText = true })
                add(ToolAction(Icons.Outlined.PushPin, if (pinned) "Unpin" else "Pin in chat") { onPin() })
                if (canFindEvent) add(ToolAction(Icons.Outlined.Event, "Add to calendar") { addToCalendar() })
                if (canReadAgain) add(ToolAction(Icons.Outlined.AutoAwesome, "Read again with AI") { readAgain() })
                numbers.filter { it != callNumber }.forEach { n -> add(ToolAction(Icons.Outlined.Call, "Call $n") { call(n) }) }
                if (number.isNotBlank()) add(ToolAction(Icons.Outlined.ContentCopy, if (dialable) "Copy number" else "Copy sender ID") {
                    copyText(context, if (dialable) "Number" else "Sender ID", number)
                })
                numbers.forEach { n -> add(ToolAction(Icons.Outlined.ContentCopy, "Copy $n") { copyText(context, "Number", dial(n)) }) }
                ids.forEach { en ->
                    add(ToolAction(Icons.Outlined.ContentCopy, "Copy ${if (en.kind == Entity.Kind.Code) "code" else en.label} ${en.value}") { copyText(context, en.label, en.value) })
                }
                if (!mine) add(ToolAction(Icons.AutoMirrored.Outlined.Label, "Change category") { onRecategorise() })
                add(ToolAction(Icons.Outlined.Delete, "Delete", destructive = true) { onDelete() })
            }
            FloatingToolbar(
                actions = main, overflow = more, onDismiss = { menu = false },
                header = {
                    Column(Modifier.padding(vertical = Space.xs)) {
                        Text(
                            if (mine) "To ${name.ifBlank { number }}" else name.ifBlank { number },
                            style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (number.isNotBlank() && number != name) {
                            Text(number, style = MaterialTheme.typography.labelMedium.merge(MonoCode), color = androidx.compose.material3.LocalContentColor.current.copy(alpha = 0.7f), maxLines = 1)
                        }
                    }
                },
            )
        }
        }
    }
}

@Composable
private fun MmsImage(uri: Uri) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (bounds.outWidth / sample > 1024) sample *= 2
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                }?.asImageBitmap()
            }.getOrNull()
        }
    }
    bitmap?.let {
        Image(
            it, "Picture", contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth().padding(bottom = Space.s).clip(RoundedCornerShape(14.dp)),
        )
    }
}

@Composable
private fun Composer(
    enabled: Boolean,
    hint: String,
    draft: String,
    onDraft: (String) -> Unit,
    sims: List<org.jusapps.jusms.sms.Sims.Sim> = emptyList(),
    sim: Int? = null,
    onSim: (Int) -> Unit = {},
    onSchedule: () -> Unit = {},
    onSend: () -> Unit,
) {
    val view = androidx.compose.ui.platform.LocalView.current
    // SMS parts and characters left, for any script (GSM 160/153, Unicode 70/67).
    val length = remember(draft) {
        if (draft.length < 100) null else runCatching { android.telephony.SmsMessage.calculateLength(draft, false) }.getOrNull()
    }
    Row(
        Modifier.fillMaxWidth().padding(start = Space.m, end = Space.m, top = Space.xs, bottom = Space.s),
        verticalAlignment = Alignment.Bottom,
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        ) {
            Column(Modifier.padding(start = Space.l, end = Space.l, top = Space.m, bottom = Space.m)) {
                Box {
                    if (draft.isEmpty()) {
                        Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    BasicTextField(
                        value = draft, onValueChange = onDraft, enabled = enabled, minLines = 1, maxLines = 7,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        // Sentences start capitalised, the keyboard corrects and suggests,
                        // and Enter is a new line (sending stays a deliberate tap).
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences,
                            autoCorrectEnabled = true,
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
                            imeAction = androidx.compose.ui.text.input.ImeAction.Default,
                        ),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
                    )
                }
                if (length != null) {
                    val (parts, _, left) = length
                    Text(
                        (if (parts > 1) "$parts messages · " else "") + "$left left",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.End).padding(top = Space.hair),
                    )
                }
            }
        }
        Spacer(Modifier.width(Space.s))
        // Tap sends; long-press schedules. With two SIMs, the SIM shows on the button.
        val canSend = enabled && draft.isNotBlank()
        val current = sims.firstOrNull { it.id == sim }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (sims.size > 1 && current != null) {
                var pick by remember { mutableStateOf(false) }
                Box {
                    Surface(
                        onClick = { pick = true }, shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.padding(bottom = Space.xs).semantics { contentDescription = "Sending from ${current.label}. Change SIM" },
                    ) {
                        Text("SIM ${current.slot + 1}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = Space.m, vertical = Space.xs))
                    }
                    AppDropdownMenu(expanded = pick, onDismissRequest = { pick = false }) {
                        sims.forEach { s -> AppMenuItem(text = { Text(s.label) }, onClick = { pick = false; onSim(s.id) }) }
                    }
                }
            }
            Surface(
                shape = CircleShape,
                color = if (canSend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = if (canSend) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp).clip(CircleShape).combinedClickable(
                    enabled = canSend,
                    onClickLabel = "Send",
                    onClick = {
                        view.performHapticFeedback(
                            if (android.os.Build.VERSION.SDK_INT >= 30) android.view.HapticFeedbackConstants.CONFIRM else android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                        )
                        onSend()
                    },
                    onLongClickLabel = "Schedule message",
                    onLongClick = onSchedule,
                ),
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.Send, "Send") }
            }
        }
    }
}

@Composable
private fun ScamWarning(reasons: List<String>) {
    Row(Modifier.padding(bottom = Space.m), verticalAlignment = Alignment.Top) {
        Icon(Icons.Outlined.GppMaybe, null, Modifier.size(18.dp).padding(top = 1.dp), tint = MaterialTheme.colorScheme.error)
        Spacer(Modifier.width(Space.m))
        Column {
            Text("Likely scam", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
            Text(
                if (reasons.isEmpty()) "Filed as spam. Don't open links or reply."
                else reasons.joinToString(" · ").replaceFirstChar { it.uppercase() },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Messages waiting to be sent, above the composer: send now, edit or cancel. */
@Composable
private fun ScheduledList(vm: AppViewModel, list: List<org.jusapps.jusms.data.CategoryStore.Scheduled>, onEdit: (org.jusapps.jusms.data.CategoryStore.Scheduled) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.m, vertical = Space.xs), horizontalAlignment = Alignment.End) {
        list.take(3).forEach { s ->
            var menu by remember { mutableStateOf(false) }
            Box {
                Surface(
                    onClick = { menu = true },
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.padding(top = Space.xs).widthIn(max = 320.dp),
                ) {
                    Column(Modifier.padding(horizontal = Space.l, vertical = Space.m)) {
                        Text(s.body, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = Space.hair)) {
                            Icon(Icons.Outlined.Schedule, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(Space.xs))
                            Text("Scheduled · " + scheduleLabel(s.at), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                AppDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    AppMenuItem(leadingIcon = { Icon(Icons.AutoMirrored.Filled.Send, null) }, text = { Text("Send now") }, onClick = { menu = false; vm.sendScheduledNow(s.id) })
                    AppMenuItem(leadingIcon = { Icon(Icons.Outlined.Edit, null) }, text = { Text("Edit") }, onClick = { menu = false; onEdit(s) })
                    AppMenuItem(leadingIcon = { Icon(Icons.Outlined.Delete, null) }, text = { Text("Delete") }, onClick = { menu = false; vm.cancelScheduled(s.id) })
                }
            }
        }
        if (list.size > 3) Text("and ${list.size - 3} more scheduled", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "Today 18:00", "Tomorrow 08:00", "Fri 12 Dec 09:30", in the phone's locale and clock format. */
fun scheduleLabel(at: Long): String {
    val now = java.util.Calendar.getInstance()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = at }
    val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(at))
    val days = (then.get(java.util.Calendar.DAY_OF_YEAR) - now.get(java.util.Calendar.DAY_OF_YEAR)) +
        365 * (then.get(java.util.Calendar.YEAR) - now.get(java.util.Calendar.YEAR))
    return when (days) {
        0 -> "Today $time"
        1 -> "Tomorrow $time"
        else -> android.text.format.DateFormat.format(android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEdMMM"), at).toString() + " $time"
    }
}

/** When to send: three quick choices, or a date and time. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleDialog(onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val context = LocalContext.current
    fun at(daysAhead: Int, hour: Int) = java.util.Calendar.getInstance().apply {
        add(java.util.Calendar.DAY_OF_YEAR, daysAhead)
        set(java.util.Calendar.HOUR_OF_DAY, hour); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
    val now = System.currentTimeMillis()
    val quick = listOfNotNull(
        at(0, 18).takeIf { it > now + 15 * 60_000 },
        at(0, 21).takeIf { it > now + 15 * 60_000 },
        at(1, 8),
        at(1, 13),
    ).take(3)
    var pickingDate by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf<Long?>(null) }
    val exact = remember { org.jusapps.jusms.sms.Scheduler.exact(context) }

    if (!pickingDate && pickingTime == null) AppDialog(
        onDismissRequest = onDismiss,
        title = { Text("Schedule message") },
        text = {
            Column {
                quick.forEach { t ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(t) }.padding(vertical = Space.m, horizontal = Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Schedule, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(Space.l))
                        Text(scheduleLabel(t), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { pickingDate = true }.padding(vertical = Space.m, horizontal = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(Space.l))
                    Text("Pick date and time", style = MaterialTheme.typography.bodyLarge)
                }
                if (!exact && android.os.Build.VERSION.SDK_INT >= 31) {
                    Text(
                        "Without exact alarms, it may go up to 10 minutes late.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = Space.m),
                    )
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + context.packageName)),
                            )
                        }
                    }) { Text("Allow exact timing") }
                }
            }
        },
        confirmButton = {},
        dismissButton = { ConfirmButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (pickingDate) {
        val state = androidx.compose.material3.rememberDatePickerState(
            initialSelectedDateMillis = now,
            selectableDates = object : androidx.compose.material3.SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= now - 86_400_000L
            },
        )
        androidx.compose.material3.DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                ConfirmButton(onClick = { pickingTime = state.selectedDateMillis ?: now; pickingDate = false }) { Text("Next") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        ) { androidx.compose.material3.DatePicker(state) }
    }
    pickingTime?.let { day ->
        val state = androidx.compose.material3.rememberTimePickerState(
            initialHour = 9, initialMinute = 0, is24Hour = android.text.format.DateFormat.is24HourFormat(context),
        )
        AppDialog(
            onDismissRequest = onDismiss,
            title = { Text("Time") },
            text = { androidx.compose.material3.TimePicker(state) },
            confirmButton = {
                ConfirmButton(onClick = {
                    // The date picker gives UTC midnight; build the local date and time from it.
                    val utc = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = day }
                    val t = java.util.Calendar.getInstance().apply {
                        set(utc.get(java.util.Calendar.YEAR), utc.get(java.util.Calendar.MONTH), utc.get(java.util.Calendar.DAY_OF_MONTH), state.hour, state.minute, 0)
                        set(java.util.Calendar.MILLISECOND, 0)
                    }.timeInMillis
                    if (t > System.currentTimeMillis()) onPick(t)
                    else Toast.makeText(context, "Pick a time in the future", Toast.LENGTH_SHORT).show()
                }) { Text("Schedule") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        )
    }
}

private fun factIcon(kind: org.jusapps.jusms.classify.QuickFacts.Kind) = when (kind) {
    org.jusapps.jusms.classify.QuickFacts.Kind.Balance -> Icons.Outlined.AccountBalanceWallet
    org.jusapps.jusms.classify.QuickFacts.Kind.Debit -> Icons.Outlined.ArrowUpward
    org.jusapps.jusms.classify.QuickFacts.Kind.Credit -> Icons.Outlined.ArrowDownward
    org.jusapps.jusms.classify.QuickFacts.Kind.Due -> Icons.Outlined.Event
    org.jusapps.jusms.classify.QuickFacts.Kind.Code -> Icons.Outlined.Key
    org.jusapps.jusms.classify.QuickFacts.Kind.Delivery -> Icons.Outlined.LocalShipping
}

/** Whether [address] can be texted back: a number, not a business sender ID. */
private fun canTextBack(address: String) = address.none { it.isLetter() } && address.count { it.isDigit() } >= 3

/**
 * Reply to one message's sender from where you are: the message, a box and
 * Send. Goes to their own conversation; no new-message steps.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickReplySheet(to: Message, name: String, vm: AppViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var text by rememberSaveable(to.id) { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = Space.l).padding(bottom = Space.l).imePadding()) {
            Text("Reply to $name", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(Space.m))
            // What's being answered.
            Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
                Spacer(Modifier.width(Space.m))
                Text(
                    to.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(Space.m))
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    placeholder = { Text("Message") },
                    maxLines = 5, enabled = !sending,
                    shape = RoundedCornerShape(24.dp),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences,
                    ),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                )
                Spacer(Modifier.width(Space.m))
                IconTip("Send") {
                    androidx.compose.material3.FilledIconButton(
                        enabled = text.isNotBlank() && !sending,
                        onClick = {
                            sending = true
                            vm.send(to.address, text.trim(), threadId = null, sim = to.subId.takeIf { it >= 0 }) { ok ->
                                sending = false
                                if (ok) onDismiss()
                                else Toast.makeText(context, "Couldn't send", Toast.LENGTH_SHORT).show()
                            }
                        },
                    ) { Icon(Icons.AutoMirrored.Filled.Send, "Send") }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** The bell on a bubble's corner: quiet until a reminder is set, then filled in the accent colour. */
@Composable
private fun ReminderBell(set: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val tap = rememberTap()
    Surface(
        onClick = { tap.tap(); onClick() },
        shape = CircleShape,
        // A floating surface (see Surfaces); once set, the selection colour.
        color = if (set) Selection.container else Surfaces.color(SurfaceLevel.Floating),
        contentColor = if (set) Selection.content else Surfaces.mutedColor(),
        border = if (set) null else Surfaces.edge(SurfaceLevel.Floating),
        shadowElevation = 0.dp,
        modifier = modifier.size(Space.xl).semantics { contentDescription = if (set) "Reminder set. Change" else "Remind me" },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(if (set) Icons.Filled.Alarm else Icons.Outlined.Alarm, null, Modifier.size(Space.l))
        }
    }
}
