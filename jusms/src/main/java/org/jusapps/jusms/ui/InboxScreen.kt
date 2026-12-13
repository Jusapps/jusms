package org.jusapps.jusms.ui

import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import android.Manifest
import android.app.role.RoleManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.LayersClear
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.semantics.selected
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.PushPin
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import org.jusapps.jusms.classify.ClassifyWorker
import org.jusapps.jusms.classify.RuleClassifier
import org.jusapps.jusms.data.Conversation
import org.jusapps.jusms.data.SenderGroups

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    vm: AppViewModel,
    onOpenThread: (Long) -> Unit,
    onOpenGroup: (String) -> Unit,
    onOpenMessage: (threadId: Long, groupKey: String?, focus: String) -> Unit,
    onNewMessage: () -> Unit,
    onSettings: () -> Unit,
) {
    val conversations by vm.conversations.collectAsState()
    val categories by vm.categories.collectAsState()
    val loading by vm.loading.collectAsState()
    val isDefault by vm.isDefault.collectAsState()
    val canRead by vm.canRead.collectAsState()
    val suggestion by vm.suggestion.collectAsState()
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    // The drop-down before the category pills: "all", "unread" (combines with a
    // category), "sent" or "drafts" (these two stand alone).
    var box by rememberSaveable { mutableStateOf("all") }
    val unreadOnly = box == "unread"
    var query by rememberSaveable { mutableStateOf("") }
    // "main", or one of the side views under ⋮: "archived", "blocked".
    var view by rememberSaveable { mutableStateOf("main") }
    val archivedView = view == "archived"
    val blockedView = view == "blocked"
    val context = LocalContext.current
    val swipe = remember { SwipePrefs.load(context) }
    var deleting by remember { mutableStateOf<Conversation?>(null) }
    val starredKeys by vm.starred.collectAsState()
    // A category, Unread, Sent or Drafts: one row per thread (a merged group: one
    // per sender ID), each opening its chat at the message that matters.
    val inCategory = filter.takeIf { view == "main" }
    val messageView = view == "main" && (filter != null || box != "all")
    val drafts by remember { org.jusapps.jusms.data.Drafts.all(context) }.collectAsState()
    val convByThread = remember(conversations) { conversations.flatMap { c -> c.threadIds.map { it to c } }.toMap() }
    val pinnedKeys by vm.pinnedMessages.collectAsState()
    val threadHits by androidx.compose.runtime.produceState<List<AppViewModel.ThreadHit>?>(null, inCategory, box, messageView, conversations, drafts, starredKeys, pinnedKeys) {
        value = when {
            !messageView -> null
            inCategory != null -> vm.categoryThreads(inCategory, unreadOnly)
            box == "unread" -> vm.unreadThreads()
            box == "sent" -> vm.sentThreads()
            // Starred and pinned: one row per message, each opening at it.
            box == "starred" -> vm.starredHits().map { AppViewModel.ThreadHit(it, 0, it.key) }
            box == "pinned" -> vm.pinnedHits().map { AppViewModel.ThreadHit(it, 0, it.key) }
            else -> drafts.mapNotNull { (threadId, text) ->
                val conv = convByThread[threadId] ?: return@mapNotNull null
                val hit = org.jusapps.jusms.search.SearchHit(
                    org.jusapps.jusms.data.MessageKind.SMS, -threadId, threadId, conv.addresses.firstOrNull().orEmpty(),
                    conv.date, text, null, emptySet(), false, 0.0,
                )
                AppViewModel.ThreadHit(hit, 0, null)
            }.sortedByDescending { it.hit.date }
        }
    }
    androidx.activity.compose.BackHandler(enabled = view != "main" && query.isBlank()) { view = "main" }
    // Long-press starts selecting; the top bar then acts on the selection.
    var selectedKeys by rememberSaveable { mutableStateOf(setOf<String>()) }
    val selection = conversations.filter { it.key in selectedKeys }
    val selecting = selection.isNotEmpty()
    fun toggle(c: Conversation) { selectedKeys = if (c.key in selectedKeys) selectedKeys - c.key else selectedKeys + c.key }
    androidx.activity.compose.BackHandler(enabled = selecting) { selectedKeys = emptySet() }
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // The filter header's height, and how far it's slid up (0: shown, -height: hidden).
    val density = androidx.compose.ui.platform.LocalDensity.current
    var filtersHeight by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val filtersOffset = remember { androidx.compose.animation.core.Animatable(0f) }
    val filtersScroll = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                // Follows the finger: down hides it, up shows it. Takes none of the scroll.
                val next = (filtersOffset.value + available.y).coerceIn(-filtersHeight.toFloat(), 0f)
                if (next != filtersOffset.value) scope.launch { filtersOffset.snapTo(next) }
                return androidx.compose.ui.geometry.Offset.Zero
            }
            override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                // Settles fully shown or hidden, never half cut; always shown at the very top.
                val h = filtersHeight.toFloat()
                val atStart = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                val target = if (atStart || filtersOffset.value > -h / 2) 0f else -h
                filtersOffset.animateTo(target, androidx.compose.animation.core.tween(180))
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }
    // Expanded near the top of the list (the first rows can be empty setup slots).
    val atTop by remember { derivedStateOf { listState.firstVisibleItemIndex < 3 } }
    val tick by vm.tick.collectAsState()
    val search = rememberSearch(query, tick)
    val searching = query.isNotBlank()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    // Back leaves search first, then the app.
    androidx.activity.compose.BackHandler(enabled = searching) { query = ""; focus.clearFocus() }

    /** Archives with an Undo, like every mail and message app. */
    fun archive(c: Conversation) {
        vm.setArchived(c, true)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar("Archived ${c.title}", actionLabel = "Undo", duration = androidx.compose.material3.SnackbarDuration.Short)
            if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) vm.setArchived(c, false)
        }
    }

    /** Blocks with an Undo; the conversation moves to ⋮ > Blocked. */
    fun block(c: Conversation) {
        vm.setBlocked(c, true)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar("Blocked ${c.title}", actionLabel = "Undo", duration = androidx.compose.material3.SnackbarDuration.Short)
            if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) vm.setBlocked(c, false)
        }
    }

    // Spam stays under its own tab, out of "All"; archived rows have their own view. (Search covers everything.)
    // Blocked conversations live only in their own view, until unblocked.
    val shown = when {
        blockedView -> conversations.filter { it.blocked }
        archivedView -> conversations.filter { it.archived && !it.blocked }
        else -> conversations.filter { c ->
            !c.archived && !c.blocked && (!unreadOnly || c.unread) &&
                if (filter == null) c.category != "Spam" else filter in c.categories
        }
    }
    // The drop-down's counts: how many rows each list shows (a merged group's
    // sender IDs are rows of their own in Unread and Sent).
    val unreadThreadIds by vm.unreadThreadIds.collectAsState()
    val sentThreadIds by vm.sentThreadIds.collectAsState()
    val inboxThread = remember(conversations) {
        conversations.filter { !it.archived && !it.blocked }.flatMap { c -> c.threadIds.map { it to c } }.toMap()
    }
    val allCount = conversations.count { !it.archived && !it.blocked && it.category != "Spam" }
    val unreadCount = unreadThreadIds.count { id -> inboxThread[id]?.let { it.category != "Spam" } == true }
    val sentCount = sentThreadIds.count { it in inboxThread }
    val shownKeys = shown.map { it.key }.toSet()
    val unreadIn = categories.associate { cat -> cat.name to conversations.count { it.unread && it.category == cat.name } }
    val present = categories.filter { cat -> conversations.any { cat.name in it.categories } || cat.name == filter }

    deleting?.let { c ->
        AppDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete conversation?") },
            text = { Text("All ${c.messageCount} messages from ${c.title} will be deleted. ${deleteNote()}") },
            confirmButton = { ConfirmButton(destructive = true, onClick = { vm.deleteThreads(c.threadIds); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }

    Scaffold(
        // The search bar is the header: no big title eating the top of the screen.
        topBar = {
            if (selecting) {
                SelectionBar(
                    vm, selection,
                    onClear = { selectedKeys = emptySet() },
                    onSelectAll = { selectedKeys = shownKeys },
                    onArchive = { archived ->
                        selection.forEach { if (archived) vm.setArchived(it, false) else vm.setArchived(it, true) }
                        if (!archived) scope.launch {
                            snackbar.currentSnackbarData?.dismiss()
                            val done = selection.toList()
                            val r = snackbar.showSnackbar("Archived ${done.size}", actionLabel = "Undo", duration = androidx.compose.material3.SnackbarDuration.Short)
                            if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) done.forEach { vm.setArchived(it, false) }
                        }
                        selectedKeys = emptySet()
                    },
                    onDone = { selectedKeys = emptySet() },
                )
            } else if (view != "main") {
                androidx.compose.material3.TopAppBar(
                    title = { Text(when (view) { "blocked" -> "Blocked"; else -> "Archived" }) },
                    navigationIcon = {
                        IconButton(onClick = { view = "main" }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    },
                )
            }
            // The main view's search bar floats over the list (below), like the bottom bar.
        },
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar, Modifier.padding(bottom = LocalBarClearance.current)) },
        floatingActionButton = {
            if (isDefault && view == "main" && !selecting) {
                ExtendedFloatingActionButton(
                    onClick = onNewMessage,
                    modifier = Modifier.padding(bottom = LocalBarClearance.current),
                    // Just the pencil once you scroll, so it covers less of the list.
                    expanded = atTop,
                    icon = { Icon(Icons.Outlined.Edit, null) },
                    text = { Text("New message") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
    ) { padding ->
      // The drop-down and category pills: a header over the list that slides
      // away as you scroll down and comes back on any scroll up, wherever you
      // are; it settles fully shown or hidden when the scroll ends.
      val showFilters = canRead && view == "main" && !searching
      // The search bar floats over the top of the list, like the bottom bar over
      // its end: the list scrolls on behind it.
      val floatingSearch = view == "main" && !selecting
      val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
      val searchBlock = if (floatingSearch) statusTop + Space.s + Tabs.BarHeight + Space.s else 0.dp
      Box(
          Modifier.padding(top = if (floatingSearch) 0.dp else padding.calculateTopPadding(), bottom = padding.calculateBottomPadding())
              .fillMaxSize().clipToBounds().nestedScroll(filtersScroll),
      ) {
        LazyColumn(
            Modifier.fillMaxSize(), state = listState,
            contentPadding = PaddingValues(
                top = searchBlock + if (showFilters) with(density) { filtersHeight.toDp() } else 0.dp,
                bottom = 88.dp + LocalBarClearance.current,
            ),
        ) {
            item { SetupCard(vm, isDefault, canRead) }
            if (canRead && searching && view == "main") {
                searchResults(
                    search, query, conversations, vm,
                    onOpenConversation = { c -> if (c.groupKey != null) onOpenGroup(c.groupKey) else onOpenThread(c.threadId) },
                    onOpenHit = { hit, conv -> onOpenMessage(hit.threadId, conv?.groupKey, hit.key) },
                )
                return@LazyColumn
            }
            if (blockedView && shown.isNotEmpty()) item {
                Text(
                    "Messages from blocked senders arrive here silently, filed as spam. Unblock to bring a conversation back to your inbox.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Space.l, vertical = Space.m),
                )
            }
            if (canRead && view == "main") {
                suggestion?.let { s -> item(key = "suggest:${s.prefix}") { GroupSuggestionCard(vm, s) } }
                item { OrganisingLine() }
            }
            when {
                !canRead -> Unit
                loading -> item {
                    Box(Modifier.fillMaxWidth().padding(Space.xxxl), Alignment.Center) { CircularProgressIndicator() }
                }
                messageView -> {
                    // Unread on its own leaves out spam, as its count does.
                    val hits = threadHits?.filter { t ->
                        box == "starred" || box == "pinned" ||
                            convByThread[t.hit.threadId]?.let { !it.archived && !it.blocked && (inCategory != null || box != "unread" || it.category != "Spam") } ?: false
                    }
                    when {
                        hits == null -> item {
                            Box(Modifier.fillMaxWidth().padding(Space.xxxl), Alignment.Center) { CircularProgressIndicator() }
                        }
                        hits.isEmpty() -> item {
                            EmptyState(
                                when {
                                    inCategory != null && unreadOnly -> "Nothing unread in $inCategory"
                                    inCategory != null -> "Nothing in $inCategory"
                                    box == "sent" -> "Nothing sent yet"
                                    box == "drafts" -> "No drafts. Text you start and leave stays here."
                                    box == "starred" -> "No starred messages. Tap a message and choose Star to keep it here."
                                    box == "pinned" -> "No pinned messages. Tap a message, then ⋮ > Pin in chat."
                                    else -> "You're all caught up"
                                }
                            )
                        }
                        else -> items(hits, key = { "th:" + it.hit.threadId + ":" + it.hit.key }) { t ->
                            val hit = t.hit
                            val conv = convByThread[hit.threadId]
                            HitRow(
                                hit, conv, count = t.count,
                                // A merged group's row is one of its sender IDs.
                                sender = hit.address.takeIf { conv?.groupKey != null },
                                draft = box == "drafts",
                            ) {
                                // Read from here: this thread's unread ones are read now.
                                if (hit.unread) vm.markRead(listOf(hit.threadId))
                                val at = t.jumpTo
                                when {
                                    at != null -> onOpenMessage(hit.threadId, conv?.groupKey, at)
                                    conv?.groupKey != null -> onOpenGroup(conv.groupKey)
                                    else -> onOpenThread(hit.threadId)
                                }
                            }
                        }
                    }
                }
                shown.isEmpty() -> item {
                    EmptyState(
                        when {
                            archivedView -> "Nothing archived. Swipe a conversation to archive it."
                            blockedView -> "No blocked senders. Block one from a conversation's ⋮ menu."
                            unreadOnly && filter != null -> "Nothing unread in $filter"
                            unreadOnly -> "You're all caught up"
                            filter != null -> "Nothing in $filter"
                            else -> "No messages yet"
                        }
                    )
                }
                else -> items(shown, key = { it.key }) { c ->
                    val open = { if (c.groupKey != null) onOpenGroup(c.groupKey) else onOpenThread(c.threadId) }
                    if (blockedView) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                ConversationRow(c, vm, selected = c.key in selectedKeys, selecting = selecting, onToggleSelect = { toggle(c) }, allView = filter == null && !unreadOnly && view == "main", onOpen = open)
                            }
                            TextButton(onClick = { vm.setBlocked(c, false) }, modifier = Modifier.padding(end = Space.m)) { Text("Unblock") }
                        }
                    } else {
                        // Each direction does what Settings > Swipe actions says.
                        fun side(action: ConvSwipe): SwipeSide? = when (action) {
                            ConvSwipe.None -> null
                            ConvSwipe.Archive -> SwipeSide(if (c.archived) "Unarchive" else "Archive", if (c.archived) Icons.Outlined.Unarchive else action.icon!!) {
                                if (c.archived) vm.setArchived(c, false) else archive(c)
                            }
                            ConvSwipe.Delete -> SwipeSide("Delete", action.icon!!, destructive = true) { deleting = c }
                            ConvSwipe.Read -> if (c.unread) SwipeSide("Mark as read", action.icon!!) { vm.markRead(c.threadIds) } else null
                            ConvSwipe.Pin -> if (c.archived) null else SwipeSide(if (c.pinned) "Unpin" else "Pin", action.icon!!) { vm.setPinned(c, !c.pinned) }
                            ConvSwipe.Block -> if (c.isGroup) null else SwipeSide("Block", action.icon!!, destructive = true) { block(c) }
                        }
                        SwipeActions(side(swipe.convRight), side(swipe.convLeft), enabled = !selecting) {
                            ConversationRow(c, vm, selected = c.key in selectedKeys, selecting = selecting, onToggleSelect = { toggle(c) }, allView = filter == null && !unreadOnly && view == "main", onOpen = open)
                        }
                    }
                }
            }
        }
        if (showFilters) Box(
            Modifier.padding(top = searchBlock).fillMaxWidth()
                .onSizeChanged { filtersHeight = it.height }
                // Slides up under the search bar, fading as it goes.
                .graphicsLayer {
                    translationY = filtersOffset.value
                    alpha = if (filtersHeight > 0) (1f + filtersOffset.value / filtersHeight).coerceIn(0f, 1f) else 1f
                }
                .background(MaterialTheme.colorScheme.surface),
        ) {
                    // Category pills, scrolling sideways and fading at the edges
                    // rather than being cut off. The list picker is in the search bar.
                    Row(Modifier.fillMaxWidth().padding(vertical = Space.xs), verticalAlignment = Alignment.CenterVertically) {
                        val pillsState = androidx.compose.foundation.lazy.rememberLazyListState()
                        LazyRow(
                            state = pillsState,
                            modifier = Modifier.weight(1f).fadingEdges(pillsState),
                            contentPadding = PaddingValues(horizontal = Space.l),
                            horizontalArrangement = Arrangement.spacedBy(PillDefaults.Spacing),
                        ) {
                            items(present, key = { it.name }) { cat ->
                                FilterPill(cat.name, cat.name, filter == cat.name, unreadIn[cat.name] ?: 0) {
                                    filter = if (filter == cat.name) null else cat.name
                                    // A category shows received messages: Sent, Drafts, Starred and Pinned give way.
                                    if (box != "unread") box = "all"
                                }
                            }
                        }
                    }
        }
        if (floatingSearch) {
            // Behind the search bar: the page colour fading out below it, so rows
            // don't run under the status bar's clock and icons.
            val page = MaterialTheme.colorScheme.surface
            Box(
                Modifier.fillMaxWidth().height(statusTop + Space.s + Tabs.BarHeight)
                    .background(Brush.verticalGradient(0f to page, 0.55f to page, 1f to page.copy(alpha = 0f))),
            )
            Box(Modifier.statusBarsPadding().padding(top = Space.s)) {
                SearchField(query, enabled = canRead, onQuery = { query = it }) {
                        ListPicker(
                            box = box, unreadOnly = unreadOnly, filter = filter,
                            counts = mapOf(
                                "all" to allCount, "unread" to unreadCount, "sent" to sentCount,
                                "drafts" to drafts.keys.count { it in convByThread },
                                "starred" to starredKeys.size, "pinned" to pinnedKeys.size,
                                "archived" to conversations.count { it.archived },
                                "blocked" to conversations.count { it.blocked },
                            ),
                            anyUnread = conversations.any { it.unread },
                            onChoose = { key ->
                                when (key) {
                                    "archived", "blocked" -> view = key
                                    else -> {
                                        box = key
                                        // Only Unread combines with a category; All shows everything.
                                        if (key != "unread") filter = null
                                    }
                                }
                            },
                            onMarkAllRead = { vm.markAllRead() },
                        )
                    }
            }
        }
      }
    }
}

@Composable
private fun SearchField(query: String, enabled: Boolean, onQuery: (String) -> Unit, trailing: @Composable () -> Unit) {
    val context = LocalContext.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // A floating surface, the same as the bottom bar: its colour, edge, height and margins.
    AppSurface(
        SurfaceLevel.Floating,
        Modifier.fillMaxWidth().padding(horizontal = Space.xl).height(Tabs.BarHeight),
    ) {
        Row(Modifier.fillMaxHeight().padding(start = Space.l, end = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(Space.m))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text("Search messages", maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                }
                BasicTextField(
                    value = query, onValueChange = onQuery, singleLine = true, enabled = enabled,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth()
                        .onFocusChanged { if (it.isFocused) scope.launch(kotlinx.coroutines.Dispatchers.IO) { org.jusapps.jusms.search.QueryExpander.warm(context) } }
                        .semantics { contentDescription = "Search messages" },
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery(""); focus.clearFocus() }) { Icon(Icons.Outlined.Close, "Clear search") }
            } else {
                Box { trailing() }
            }
        }
    }
}

@Composable
fun FilterPill(text: String, category: String?, selected: Boolean, unread: Int, onClick: () -> Unit) {
    // A category with a colour shows it: soft, and full strength when selected.
    val tone = categoryTone(category)
    Pill(
        text, icon = category?.let { categoryIcon(it) }, count = unread,
        tone = if (selected) PillTone.Selected else PillTone.Neutral,
        custom = tone?.let { if (selected) it.strong to it.onStrong else it.container to it.onContainer },
        onClick = onClick,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ConversationRow(
    c: Conversation,
    vm: AppViewModel,
    selected: Boolean = false,
    selecting: Boolean = false,
    /** Long-press selects (and taps then add to the selection); null turns selection off. */
    onToggleSelect: (() -> Unit)? = null,
    /** The inbox shows "All": the row's category label and outline, as the user set them. */
    allView: Boolean = false,
    onOpen: () -> Unit,
) {
    val context = LocalContext.current
    val groupName = c.groupKey?.takeIf { it.startsWith("g:") }?.removePrefix("g:")
    // Under "All", each category shows its label and outline as set in Settings >
    // Categories. Never on groups' rows (they mix categories).
    val shownCategory = c.category?.takeIf { allView && groupName == null }
    val label = shownCategory?.takeIf { categoryLabelShown(it) }
    // Drawn, so no row moves.
    val border = categoryOutline(shownCategory)
    val drafts by remember { org.jusapps.jusms.data.Drafts.all(context) }.collectAsState()
    val draft = c.threadIds.firstNotNullOfOrNull { drafts[it] }
    // A fresh code is one tap from the list.
    val code = if (c.category == "OTP" && System.currentTimeMillis() - c.date < 15 * 60_000) RuleClassifier.otpCode(c.snippet) else null

    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                .then(if (border == null) Modifier else Modifier.drawBehind {
                    val inset = 6.dp.toPx(); val w = 1.5.dp.toPx()
                    drawRoundRect(
                        border,
                        topLeft = androidx.compose.ui.geometry.Offset(inset, w),
                        size = androidx.compose.ui.geometry.Size(size.width - 2 * inset, size.height - 2 * w),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(14.dp.toPx()),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(w),
                    )
                })
                // The app's touch feedback (Feedback.kt): ripple, press tint, ticks.
                .feedbackClickable(
                    onClickLabel = if (selecting) (if (selected) "Deselect" else "Select") else "Open",
                    onLongClick = onToggleSelect,
                    onLongClickLabel = "Select",
                ) { if (selecting && onToggleSelect != null) onToggleSelect() else onOpen() }
                .semantics { this.selected = selected }
                .padding(horizontal = Space.l, vertical = Space.m),
            verticalAlignment = Alignment.Top,
        ) {
            if (selected) {
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.onPrimary) }
            } else Avatar(c.title, size = 42.dp)
            Spacer(Modifier.width(Space.m))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val muted = MaterialTheme.colorScheme.onSurfaceVariant
                    Text(
                        androidx.compose.ui.text.buildAnnotatedString {
                            append(c.title)
                            if (c.senderCount > 1) {
                                pushStyle(androidx.compose.ui.text.SpanStyle(color = muted, fontWeight = FontWeight.Normal, fontSize = MaterialTheme.typography.labelMedium.fontSize))
                                append(" · ${c.senderCount} senders")
                                pop()
                            }
                        },
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (c.unread) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(Space.m))
                    if (c.pinned) {
                        Icon(Icons.Outlined.PushPin, "Pinned", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(Space.s))
                    }
                    // Category sits with the time: one line instead of two.
                    if (label != null) {
                        CategoryTag(label, MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.typography.labelMedium, iconSize = 13.dp)
                        Text(" · ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        shortTime(c.date), style = MaterialTheme.typography.labelMedium,
                        color = if (c.unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (c.unread) FontWeight.Bold else FontWeight.Normal,
                    )
                }
                Spacer(Modifier.height(1.dp))
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        if (draft != null) androidx.compose.ui.text.buildAnnotatedString {
                            pushStyle(androidx.compose.ui.text.SpanStyle(color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium))
                            append("Draft: ")
                            pop()
                            append(draft)
                        } else androidx.compose.ui.text.AnnotatedString(c.snippet),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (c.unread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (c.unread) {
                        Spacer(Modifier.width(Space.m))
                        Box(
                            Modifier.padding(top = Space.s).size(9.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .semantics { contentDescription = "Unread" }
                        )
                    }
                }
                if (code != null) {
                    Row(Modifier.padding(top = Space.s), verticalAlignment = Alignment.CenterVertically) {
                        Pill(
                            code, icon = Icons.Outlined.ContentCopy, tone = PillTone.Accent, mono = true,
                            description = "Copy code $code", onClick = { copyText(context, "code", code) },
                        )
                    }
                }
            }
        }
    }
}

/** "These senders look like one company": group them into one inbox row. */
@Composable
private fun GroupSuggestionCard(vm: AppViewModel, s: SenderGroups.Suggestion) {
    var reviewing by remember(s) { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.m),
    ) {
        Column(Modifier.padding(start = Space.l, end = Space.m, top = Space.l, bottom = Space.s)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Layers, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(Space.m))
                Text("${s.keys.size} senders look like ${s.name}", style = MaterialTheme.typography.titleSmall)
            }
            Text(
                s.keys.take(4).joinToString(" · ") + if (s.keys.size > 4) " and ${s.keys.size - 4} more" else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = Space.xl, top = Space.hair),
            )
            Row(Modifier.fillMaxWidth().padding(top = Space.xs), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { vm.dismissGroup(s.prefix) }) { Text("Not now") }
                TextButton(onClick = { reviewing = true }) { Text("Group them") }
            }
        }
    }
    if (reviewing) {
        var name by remember { mutableStateOf(s.name) }
        var chosen by remember { mutableStateOf(s.keys.toSet()) }
        AppDialog(
            onDismissRequest = { reviewing = false },
            title = { Text("Group as one sender") },
            text = {
                Column {
                    Text(
                        "Their messages show as one conversation. Untick any sender that isn't the same company.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    androidx.compose.material3.OutlinedTextField(
                        name, { name = it }, label = { Text("Name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(vertical = Space.m),
                    )
                    LazyColumn(Modifier.heightIn(max = 280.dp)) {
                        items(s.keys) { k ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .combinedClickable(onClick = { chosen = if (k in chosen) chosen - k else chosen + k }),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                androidx.compose.material3.Checkbox(checked = k in chosen, onCheckedChange = { chosen = if (it) chosen + k else chosen - k })
                                Text(k, style = MaterialTheme.typography.bodyLarge.merge(MonoCode))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                ConfirmButton(enabled = name.isNotBlank() && chosen.size >= 1, onClick = {
                    vm.acceptGroup(name, chosen.toList())
                    // Unticked senders shouldn't be offered again under this name.
                    vm.dismissGroup(s.prefix)
                    reviewing = false
                }) { Text("Group") }
            },
            dismissButton = { TextButton(onClick = { reviewing = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun NameDialog(title: String, initial: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { androidx.compose.material3.OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { ConfirmButton(enabled = name.isNotBlank(), onClick = { onDone(name.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun CategoryPicker(
    vm: AppViewModel,
    title: String,
    current: String?,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
    extra: (@Composable () -> Unit)? = null,
) {
    val categories by vm.categories.collectAsState()
    var chosen by remember { mutableStateOf(current) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn {
                items(categories) { cat ->
                    Surface(onClick = { chosen = cat.name }, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (chosen == cat.name) 1f else 0f)) {
                        Row(Modifier.fillMaxWidth().padding(vertical = Space.xs), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = chosen == cat.name, onClick = { chosen = cat.name })
                            Icon(categoryIcon(cat.name), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(Space.m))
                            Column(Modifier.padding(end = Space.m)) {
                                Text(cat.name, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    cat.description, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                if (extra != null) item { extra() }
            }
        },
        confirmButton = { ConfirmButton(enabled = chosen != null, onClick = { chosen?.let(onPick) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SetupCard(vm: AppViewModel, isDefault: Boolean, canRead: Boolean) {
    val context = LocalContext.current
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.refreshStatus() }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.refreshStatus() }
    // Contacts (names, and "is this a person?"), notifications and phone
    // state (which SIM to send from): asked once, all optional.
    LaunchedEffect(Unit) {
        permLauncher.launch(buildList {
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.READ_PHONE_STATE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray())
    }
    if (isDefault) return
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(Space.l),
    ) {
        Column(Modifier.padding(Space.l)) {
            Icon(Icons.Outlined.Sms, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(Space.m))
            Text("Make Jusms your messaging app", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(Space.s))
            Text(
                "To send, receive and organise every message as it arrives. Your conversations stay exactly as they are.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Space.l))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.m)) {
                Button(onClick = {
                    roleLauncher.launch(context.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_SMS))
                }) { Text("Set as default") }
                if (!canRead) {
                    TextButton(onClick = {
                        permLauncher.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS))
                    }) { Text("Only organise") }
                }
            }
        }
    }
}

@Composable
private fun OrganisingLine() {
    val context = LocalContext.current
    val infos by remember { ClassifyWorker.infoFlow(context) }.collectAsState(initial = emptyList())
    val running = infos.firstOrNull { it.state == WorkInfo.State.RUNNING } ?: return
    val left = running.progress.getInt(ClassifyWorker.KEY_LEFT, -1)
    val done = running.progress.getInt(ClassifyWorker.KEY_DONE, 0)
    if (left <= 0) return
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(Space.m))
            Text(
                "Organising $left messages on this phone",
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LinearProgressIndicator(
            progress = { done.toFloat() / (done + left).coerceAtLeast(1) },
            modifier = Modifier.fillMaxWidth().padding(top = Space.s).clip(CircleShape),
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
    }
}

@Composable
fun EmptyState(text: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Outlined.Inbox, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(Space.m))
        Text(
            text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(horizontal = Space.xl),
        )
    }
}

/**
 * The top bar while conversations are selected: the actions that apply to
 * all of them, the rest under ⋮ (some only for one).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(
    vm: AppViewModel,
    selection: List<Conversation>,
    onClear: () -> Unit,
    onSelectAll: () -> Unit,
    onArchive: (archived: Boolean) -> Unit,
    onDone: () -> Unit,
) {
    var more by remember { mutableStateOf(false) }
    var grouping by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pickRule by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var editingMembers by remember { mutableStateOf(false) }
    val one = selection.singleOrNull()
    val groupName = one?.groupKey?.takeIf { it.startsWith("g:") }?.removePrefix("g:")
    val canGroup = selection.isNotEmpty() && selection.all { vm.groupableKeys(it).isNotEmpty() }
    val allArchived = selection.all { it.archived }
    val allPinned = selection.all { it.pinned }
    val allBlocked = selection.all { it.blocked }

    androidx.compose.material3.TopAppBar(
        title = { Text("${selection.size} selected") },
        navigationIcon = { IconButton(onClick = onClear) { Icon(Icons.Outlined.Close, "Clear selection") } },
        actions = {
            if (canGroup) IconButton(onClick = { grouping = true }) { Icon(Icons.Outlined.Layers, "Group senders") }
            IconButton(onClick = { onArchive(allArchived) }) {
                Icon(if (allArchived) Icons.Outlined.Unarchive else Icons.Outlined.Archive, if (allArchived) "Unarchive" else "Archive")
            }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, "Delete") }
            Box {
                IconButton(onClick = { more = true }) { Icon(Icons.Outlined.MoreVert, "More options") }
                AppDropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                    AppMenuItem(leadingIcon = { Icon(Icons.Outlined.SelectAll, null) }, text = { Text("Select all") }, onClick = { more = false; onSelectAll() })
                    if (!allArchived) AppMenuItem(leadingIcon = { Icon(Icons.Outlined.PushPin, null) }, text = { Text(if (allPinned) "Unpin" else "Pin") }, onClick = {
                        more = false; selection.forEach { vm.setPinned(it, !allPinned) }; onDone()
                    })
                    if (selection.any { it.unread }) AppMenuItem(leadingIcon = { Icon(Icons.Outlined.DoneAll, null) }, text = { Text("Mark as read") }, onClick = {
                        more = false; selection.forEach { vm.markRead(it.threadIds) }; onDone()
                    })
                    if (selection.none { it.isGroup }) AppMenuItem(
                        leadingIcon = { Icon(Icons.Outlined.Block, null) },
                        text = { Text(if (allBlocked) "Unblock" else "Block") },
                        onClick = { more = false; selection.forEach { vm.setBlocked(it, !allBlocked) }; onDone() },
                    )
                    if (one != null && !one.isGroup) AppMenuItem(
                        leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Label, null) },
                        text = { Text("File as…") },
                        onClick = { more = false; pickRule = true },
                    )
                    if (groupName != null) {
                        AppMenuItem(leadingIcon = { Icon(Icons.Outlined.Groups, null) }, text = { Text("Edit senders") }, onClick = { more = false; editingMembers = true })
                        AppMenuItem(leadingIcon = { Icon(Icons.Outlined.Edit, null) }, text = { Text("Rename group") }, onClick = { more = false; renaming = true })
                        AppMenuItem(leadingIcon = { Icon(Icons.Outlined.LayersClear, null) }, text = { Text("Ungroup") }, onClick = { more = false; vm.ungroup(groupName); onDone() })
                    }
                }
            }
        },
        colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    )

    if (grouping) {
        GroupPickerDialog(vm, selection, onDismiss = { grouping = false }, onDone = { grouping = false; onDone() })
    }
    if (confirmDelete) {
        val messages = selection.sumOf { it.messageCount }
        AppDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(if (one != null) "Delete conversation?" else "Delete ${selection.size} conversations?") },
            text = { Text(if (one != null) "All ${one.messageCount} messages from ${one.title} will be deleted. ${deleteNote()}" else "All $messages messages in them will be deleted. ${deleteNote()}") },
            confirmButton = { ConfirmButton(destructive = true, onClick = { confirmDelete = false; selection.forEach { vm.deleteThreads(it.threadIds) }; onDone() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
    if (pickRule && one != null) {
        CategoryPicker(
            vm = vm, title = "File everything from ${one.title} as", current = one.category,
            onPick = { cat -> one.addresses.forEach { vm.setSenderRule(it, cat) }; pickRule = false; onDone() },
            onDismiss = { pickRule = false },
        )
    }
    if (editingMembers && groupName != null) {
        GroupMembersDialog(vm, groupName, onDismiss = { editingMembers = false; onDone() })
    }
    if (renaming && groupName != null) {
        NameDialog("Rename group", groupName, onDone = { vm.renameGroup(groupName, it); renaming = false; onDone() }, onDismiss = { renaming = false })
    }
}

/**
 * Add the sender IDs of [convs] to a group: one the user already made, or a
 * new one (named from what the IDs share, editable).
 */
@Composable
fun GroupPickerDialog(vm: AppViewModel, convs: List<Conversation>, onDismiss: () -> Unit, onDone: () -> Unit) {
    val keys = remember(convs) { convs.flatMap { vm.groupableKeys(it) }.distinct() }
    val existing = remember { vm.groupNames() }
    val suggested = remember(keys) {
        val prefix = keys.reduceOrNull { a, b -> a.commonPrefixWith(b) }.orEmpty()
        when {
            convs.size == 1 && convs.first().groupKey?.startsWith("g:") != true -> convs.first().title
            prefix.length >= 3 -> prefix.lowercase().replaceFirstChar { it.uppercase() }
            else -> ""
        }
    }
    // An existing group whose name matches is picked up front.
    var target by remember { mutableStateOf(existing.firstOrNull { it.equals(suggested, true) }) }
    var newName by remember { mutableStateOf(suggested) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text("Group senders") },
        text = {
            Column {
                Text(
                    "Messages from " + keys.take(4).joinToString(", ") + (if (keys.size > 4) " and ${keys.size - 4} more" else "") +
                        " will show as one conversation.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Space.m))
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(existing) { name ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = { target = name }),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.RadioButton(selected = target == name, onClick = { target = name })
                            Text(name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    item {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = { target = null }),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.RadioButton(selected = target == null, onClick = { target = null })
                            Text("New group", style = MaterialTheme.typography.bodyLarge)
                        }
                        if (target == null) {
                            androidx.compose.material3.OutlinedTextField(
                                newName, { newName = it }, label = { Text("Name") }, singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(start = Space.m, top = Space.xs),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            val name = target ?: newName.trim()
            ConfirmButton(enabled = name.isNotBlank() && keys.isNotEmpty(), onClick = { vm.addToGroup(name, convs); onDone() }) {
                Text(if (target != null) "Add" else "Create")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Fades the start and end of a horizontally scrolling row where there's more to scroll to. */
private fun Modifier.fadingEdges(state: androidx.compose.foundation.lazy.LazyListState): Modifier =
    this
        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val w = 20.dp.toPx()
            val clear = androidx.compose.ui.graphics.Color.Transparent
            val solid = androidx.compose.ui.graphics.Color.Black
            if (state.canScrollBackward) drawRect(
                androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(clear, solid), startX = 0f, endX = w),
                size = androidx.compose.ui.geometry.Size(w, size.height),
                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
            )
            if (state.canScrollForward) drawRect(
                androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(solid, clear), startX = size.width - w, endX = size.width),
                topLeft = androidx.compose.ui.geometry.Offset(size.width - w, 0f),
                size = androidx.compose.ui.geometry.Size(w, size.height),
                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
            )
        }

/**
 * Which messages the inbox shows, in the search bar's end: the current list
 * ("All ▾"), opening every list with its count (rows it shows), then
 * Archived and Blocked, then Mark all as read.
 */
@Composable
private fun ListPicker(
    box: String,
    unreadOnly: Boolean,
    filter: String?,
    counts: Map<String, Int>,
    anyUnread: Boolean,
    onChoose: (String) -> Unit,
    onMarkAllRead: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val tap = rememberTap()
    val lists = listOf(
        Triple("all", "All", Icons.Outlined.Inbox),
        Triple("unread", "Unread", Icons.Outlined.MarkEmailUnread),
        Triple("sent", "Sent", Icons.AutoMirrored.Outlined.Send),
        Triple("drafts", "Drafts", Icons.Outlined.EditNote),
        Triple("starred", "Starred", Icons.Outlined.StarOutline),
        Triple("pinned", "Pinned", Icons.Outlined.PushPin),
    )
    val (_, label, icon) = lists.firstOrNull { it.first == box } ?: lists.first()
    // Coloured when it narrows the list (anything but All), quiet otherwise.
    val narrowed = box != "all"
    Box {
        Surface(
            onClick = { tap.tap(); open = true },
            shape = CircleShape,
            color = if (narrowed) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent,
            contentColor = if (narrowed) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { contentDescription = "Showing $label. Change" },
        ) {
            Row(
                Modifier.heightIn(min = PillDefaults.Height).padding(start = Space.m, end = Space.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, null, Modifier.size(PillDefaults.IconSize))
                Spacer(Modifier.width(Space.s))
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                if (unreadOnly && (counts["unread"] ?: 0) > 0) {
                    Spacer(Modifier.width(Space.s))
                    CountBadge(counts["unread"] ?: 0, unread = true)
                }
                Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(PillDefaults.IconSize + Space.xs))
            }
        }
        AppDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            @Composable
            fun choice(key: String, text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, chosen: Boolean) =
                AppMenuItem(
                    leadingIcon = { Icon(icon, null) },
                    text = { Text(text) },
                    // Every choice's count, zero included, right-aligned; then the tick.
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                (counts[key] ?: 0).toString(), style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                modifier = Modifier.widthIn(min = Space.xl),
                            )
                            Box(Modifier.padding(start = Space.m).size(18.dp)) {
                                if (chosen) Icon(Icons.Outlined.Check, "Chosen", Modifier.size(18.dp))
                            }
                        }
                    },
                    onClick = { open = false; onChoose(key) },
                )
            lists.forEach { (key, text, ic) -> choice(key, text, ic, box == key) }
            androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = Space.xs))
            choice("archived", "Archived", Icons.Outlined.Archive, false)
            choice("blocked", "Blocked", Icons.Outlined.Block, false)
            if (anyUnread) {
                androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = Space.xs))
                AppMenuItem(
                    leadingIcon = { Icon(Icons.Outlined.DoneAll, null) }, text = { Text("Mark all as read") },
                    onClick = { open = false; onMarkAllRead() },
                )
            }
        }
    }
}
