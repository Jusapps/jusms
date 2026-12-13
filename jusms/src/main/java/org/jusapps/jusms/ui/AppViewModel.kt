package org.jusapps.jusms.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import org.jusapps.jusms.classify.Categorizer
import org.jusapps.jusms.classify.ClassifyWorker
import org.jusapps.jusms.classify.RuleClassifier
import org.jusapps.jusms.data.Category
import org.jusapps.jusms.data.CategoryStore
import org.jusapps.jusms.data.Contacts
import org.jusapps.jusms.data.Conversation
import org.jusapps.jusms.data.Message
import org.jusapps.jusms.data.SenderGroups
import org.jusapps.jusms.data.MessageKind
import org.jusapps.jusms.data.SmsRepository
import org.jusapps.jusms.data.senderKey
import org.jusapps.jusms.data.normalizeAddress
import org.jusapps.jusms.sms.Notifier
import org.jusapps.jusms.sms.SmsSender
import org.jusapps.jusms.sms.isDefaultSmsApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** App-wide state: threads with their categories, refreshed when the message store or categories change. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = SmsRepository(app)
    val store = CategoryStore.get(app)

    /** Bumped on any change; screens reload on it. */
    private val _tick = MutableStateFlow(0L)

    // The last chats read, so opening one shows its messages at once (then
    // refreshes). Big merged groups take a moment to read from the phone.
    // Emptied on every change; [cacheGen] stops a read that started before
    // a change from putting its old list back.
    private val messageCache = object : android.util.LruCache<List<Long>, List<Message>>(12) {}
    @Volatile private var cacheGen = 0
    @Volatile private var warmed = false
    val tick: StateFlow<Long> = _tick.asStateFlow()

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()

    private val _categories = MutableStateFlow<List<Category>>(emptyList())
    val categories: StateFlow<List<Category>> = _categories.asStateFlow()

    /** One "these senders look like one company" offer at a time, or null. */
    private val _suggestion = MutableStateFlow<SenderGroups.Suggestion?>(null)
    val suggestion: StateFlow<SenderGroups.Suggestion?> = _suggestion.asStateFlow()

    /** Starred messages, as "sms:12" keys. */
    private val _starred = MutableStateFlow<Set<String>>(emptySet())
    val starred: StateFlow<Set<String>> = _starred.asStateFlow()
    /** Threads with unread messages, and threads you've texted: the drop-down's counts. */
    private val _unreadThreads = MutableStateFlow<Set<Long>>(emptySet())
    val unreadThreadIds: StateFlow<Set<Long>> = _unreadThreads.asStateFlow()
    private val _sentThreads = MutableStateFlow<Set<Long>>(emptySet())
    val sentThreadIds: StateFlow<Set<Long>> = _sentThreads.asStateFlow()
    // Messages pinned in their chat ("sms:12" -> when pinned).
    private val _pinnedMessages = MutableStateFlow<Map<String, Long>>(emptyMap())
    val pinnedMessages: StateFlow<Map<String, Long>> = _pinnedMessages.asStateFlow()

    /** SIM id to name, when messages span more than one SIM (else empty: no SIM tags). */
    private val _simNames = MutableStateFlow<Map<Int, String>>(emptyMap())
    val simNames: StateFlow<Map<Int, String>> = _simNames.asStateFlow()

    private val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _isDefault = MutableStateFlow(isDefaultSmsApp(app))
    val isDefault: StateFlow<Boolean> = _isDefault.asStateFlow()

    private val _canRead = MutableStateFlow(canReadSms())
    val canRead: StateFlow<Boolean> = _canRead.asStateFlow()

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = bump()
    }

    init {
        app.contentResolver.registerContentObserver(Uri.parse("content://mms-sms/"), true, observer)
        app.contentResolver.registerContentObserver(Uri.parse("content://sms/"), true, observer)
        viewModelScope.launch { store.version.collect { bump() } }
        @OptIn(FlowPreview::class)
        viewModelScope.launch { _tick.debounce(200).collectLatest { reload() } }
        // Whatever has been in the recycle bin too long goes now.
        viewModelScope.launch(Dispatchers.IO) { runCatching { org.jusapps.jusms.data.RecycleBin.get(app).purge() } }
    }

    fun bump() {
        // Something changed: no chat may open with an old list (a deleted
        // message, a missing new one). The top chats are read again after
        // the inbox reloads.
        cacheGen++
        messageCache.evictAll()
        warmed = false
        _tick.value = _tick.value + 1
    }

    private fun canReadSms() = ContextCompat.checkSelfPermission(
        getApplication(), Manifest.permission.READ_SMS
    ) == PackageManager.PERMISSION_GRANTED

    /** After returning from permission or default-app prompts. */
    fun refreshStatus() {
        _isDefault.value = isDefaultSmsApp(getApplication())
        _canRead.value = canReadSms()
        Contacts.clearCache()
        if (_canRead.value) ClassifyWorker.enqueue(getApplication())
        bump()
    }

    private suspend fun reload() = withContext(Dispatchers.IO) {
        _categories.value = store.categories()
        _starred.value = store.starredKeys()
        _pinnedMessages.value = store.pinnedMessages()
        if (canReadSms()) {
            val ids = repo.subIdsInUse() + org.jusapps.jusms.sms.Sims.active(getApplication()).map { it.id }
            _simNames.value = if (ids.size > 1) org.jusapps.jusms.sms.Sims.names(getApplication(), ids) else emptyMap()
        }
        if (!canReadSms()) {
            _loading.value = false
            return@withContext
        }
        val cats = store.threadCategories()
        val unread = repo.unreadByThread()
        _unreadThreads.value = unread.keys
        _sentThreads.value = repo.sentThreadIds()
        val threads = repo.conversations().map { c ->
            val (latest, all) = cats[c.threadId] ?: (null to emptySet())
            val n = unread[c.threadId] ?: 0
            c.copy(
                category = latest, categories = all,
                // From the messages: the thread's own flag can be stale.
                unread = n > 0, unreadCount = n,
                person = c.addresses.any { Contacts.name(getApplication(), it) != null } ||
                    (c.addresses.size == 1 && !RuleClassifier.isBusinessSender(c.addresses.first())),
            )
        }
        val groups = store.senderGroups()
        val flags = store.convFlags()
        val blocked = store.blocked()
        // Pinned first; archived rows come back when something newer arrives.
        _conversations.value = mergeBySender(threads, groups).map { c ->
            val f = flags[c.key]
            c.copy(
                pinned = f?.pinned == true,
                archived = f != null && f.archivedAt > 0 && f.archivedAt >= c.date,
                blocked = c.addresses.isNotEmpty() && c.addresses.all { normalizeAddress(it) in blocked },
            )
        }.sortedWith(compareByDescending<Conversation> { it.pinned }.thenByDescending { it.date })
        warmTopChats()
        val keys = threads.filter { !it.person && it.addresses.size == 1 }.mapNotNull { senderKey(it.addresses.first()) }
        _suggestion.value = SenderGroups.suggest(keys, groups.keys, store.dismissedGroups()).firstOrNull()?.let { s ->
            val texts = threads.filter { c -> c.addresses.size == 1 && senderKey(c.addresses.first()) in s.keys }.map { it.snippet }
            SenderGroups.nameFromMessages(s.prefix, texts)?.let { s.copy(name = it) } ?: s
        }
        _loading.value = false
    }

    /**
     * One inbox row per business sender: JD-JIONET-S, JE-JIONET-S and
     * JM-JIONET-S always merge; senders in a named group merge too. People
     * and group chats are never merged.
     */
    private fun mergeBySender(threads: List<Conversation>, groups: Map<String, String>): List<Conversation> {
        fun keyOf(c: Conversation): String? {
            if (c.person || c.addresses.size != 1) return null
            val key = senderKey(c.addresses.first()) ?: return null
            return groups[key]?.let { "g:$it" } ?: "s:$key"
        }
        val byKey = threads.groupBy { keyOf(it) ?: "t:${it.threadId}" }
        // threads are newest first, so each bucket's first is its newest
        return byKey.map { (key, list) ->
            val newest = list.first()
            if (key.startsWith("t:") || (list.size == 1 && key.startsWith("s:"))) return@map newest
            val addresses = list.flatMap { it.addresses }.distinct()
            newest.copy(
                addresses = addresses,
                // Sender IDs stay as people know them: JIONET, not Jionet.
                title = if (key.startsWith("g:")) key.removePrefix("g:") else key.removePrefix("s:"),
                unread = list.any { it.unread },
                unreadCount = list.sumOf { it.unreadCount },
                messageCount = list.sumOf { it.messageCount },
                categories = list.flatMapTo(HashSet()) { it.categories },
                threadIds = list.map { it.threadId },
                groupKey = key,
                senderCount = addresses.mapNotNull { senderKey(it) }.distinct().size,
            )
        }.sortedByDescending { it.date }
    }

    fun mergedConversation(groupKey: String): Conversation? = _conversations.value.firstOrNull { it.groupKey == groupKey }

    fun acceptGroup(name: String, keys: List<String>) = viewModelScope.launch(Dispatchers.IO) { store.setGroup(name, keys) }
    fun dismissGroup(prefix: String) = viewModelScope.launch(Dispatchers.IO) { store.dismissGroup(prefix) }
    fun renameGroup(old: String, new: String) = viewModelScope.launch(Dispatchers.IO) { store.renameGroup(old, new) }
    fun ungroup(name: String) = viewModelScope.launch(Dispatchers.IO) { store.ungroup(name) }


    /** The messages last read for [threadIds], if any: may be a moment old. */
    fun cachedMessages(threadIds: List<Long>): List<Message>? = messageCache.get(threadIds)

    /** Every message of [threadIds], merged in time order, with categories. */
    suspend fun messages(threadIds: List<Long>): List<Message> = withContext(Dispatchers.IO) {
        val gen = cacheGen
        // One query per kind for the whole group, not three per thread.
        val classes = store.forThreads(threadIds)
        repo.messages(threadIds).map { m ->
            val c = classes[m.kind to m.id]
            m.copy(category = c?.first, categorySource = c?.second)
        }.also { if (gen == cacheGen) messageCache.put(threadIds, it) }
    }


    /** Reads the top few chats ahead, once, so the first tap opens them at once. */
    private fun warmTopChats() {
        if (warmed) return
        warmed = true
        viewModelScope.launch(Dispatchers.IO) {
            _conversations.value.filter { !it.archived }.take(4).forEach { c ->
                if (messageCache.get(c.threadIds) == null) runCatching {
                    val list = messages(c.threadIds)
                    // Business chats fold look-alikes: work out the templates now too.
                    if (!c.person) list.forEach { if (!it.outgoing) SenderGroups.template(it.body) }
                }
            }
        }
    }

    fun markRead(threadIds: List<Long>) = threadIds.forEach { markRead(it) }
    fun deleteThreads(threadIds: List<Long>) = threadIds.forEach { deleteThread(it) }

    fun setPinned(c: Conversation, pinned: Boolean) = viewModelScope.launch(Dispatchers.IO) { store.setPinned(c.key, pinned) }
    fun setArchived(c: Conversation, archived: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        store.setArchived(c.key, if (archived) maxOf(c.date, System.currentTimeMillis()) else 0L)
    }
    fun setBlocked(c: Conversation, blocked: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        c.addresses.forEach { if (blocked) store.block(it) else store.unblock(it) }
        if (blocked) c.threadIds.forEach { markRead(it) } else refile(c.threadIds)
    }

    /**
     * Files the messages of [threadIds] again with the rules (after an unblock,
     * blocking had filed them all as Spam). Categories the user chose stay.
     */
    private fun refile(threadIds: List<Long>) {
        val app = getApplication<Application>()
        threadIds.forEach { id ->
            val classes = store.forThread(id)
            repo.messages(id).filter { !it.outgoing }.forEach { m ->
                if (classes[m.kind to m.id]?.second == CategoryStore.SOURCE_USER) return@forEach
                Categorizer.file(app, m.kind, m.id, m.threadId, m.address, m.body, m.date, outgoing = false, notifyChange = false)
            }
        }
        store.notifyChanged()
        ClassifyWorker.enqueue(app)
    }

    /** The sender IDs in the group [name]. */
    fun groupMembers(name: String): List<String> = store.groupMembers(name)

    /**
     * Every business sender ID on the phone that could join a group, with the
     * group it is in now (null: none), most recent first.
     */
    fun senderCandidates(): List<Pair<String, String?>> {
        val groups = store.senderGroups()
        return _conversations.value.filter { !it.person && !it.isGroup }
            .flatMap { c -> c.addresses.mapNotNull { senderKey(it) } }
            .distinct()
            .map { it to groups[it] }
    }

    /** Makes the group [name] exactly [keys]: adds the new ones, lets the rest go. None left: no group. */
    fun setGroupMembers(name: String, keys: Set<String>) = viewModelScope.launch(Dispatchers.IO) {
        val now = store.groupMembers(name).toSet()
        store.removeFromGroup(now - keys)
        if (keys.isNotEmpty()) store.setGroup(name, keys - now)
    }
    /** Names of the sender groups the user has made, for "Add to group". */
    fun groupNames(): List<String> = store.senderGroups().values.distinct().sortedBy { it.lowercase() }

    /** Business sender IDs in [c] (phone numbers and people can't be grouped). */
    fun groupableKeys(c: Conversation): List<String> =
        if (c.person || c.isGroup) emptyList() else c.addresses.mapNotNull { senderKey(it) }.distinct()

    /** Puts every sender ID in [convs] into the group [name], creating it if new. */
    fun addToGroup(name: String, convs: List<Conversation>) = viewModelScope.launch(Dispatchers.IO) {
        store.setGroup(name, convs.flatMap { groupableKeys(it) }.distinct())
    }

    /** Pins [m] at the top of its chat, or unpins it. */
    fun setMessagePinned(m: Message, pinned: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        store.setMessagePinned(m.kind, m.id, m.threadId, pinned)
    }

    fun setStarred(m: Message, starred: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        store.setStarred(m.kind, m.id, m.threadId, starred)
    }

    /** Starred messages, newest first, as search-style hits. */
    /**
     * One inbox row for one thread's messages in a list (a category, Unread, Sent,
     * Drafts): [hit] is the newest, [count] how many, [jumpTo] the message the chat
     * opens at (null: open it as usual). A merged group shows one row per sender ID.
     */
    data class ThreadHit(val hit: org.jusapps.jusms.search.SearchHit, val count: Int, val jumpTo: String?)

    private fun Message.asHit(unread: Boolean) =
        org.jusapps.jusms.search.SearchHit(kind, id, threadId, address, date, body, null, emptySet(), false, 0.0, unread = unread)

    /** Groups [messages] by thread: the newest shows; the chat opens at the oldest ([fromOldest]) or the newest. */
    private fun perThread(messages: List<Message>, unread: Boolean, fromOldest: Boolean): List<ThreadHit> =
        messages.groupBy { it.threadId }.map { (_, list) ->
            val newest = list.maxBy { it.date }
            val target = if (fromOldest) list.minBy { it.date } else newest
            ThreadHit(newest.asHit(unread), list.size, "${target.kind.key}:${target.id}")
        }.sortedByDescending { it.hit.date }

    /** Unread: per thread, opening at the first unread message. */
    suspend fun unreadThreads(): List<ThreadHit> = withContext(Dispatchers.IO) {
        perThread(repo.unreadMessages(5000), unread = true, fromOldest = true)
    }

    /** Sent: per thread, opening at the last text sent. */
    suspend fun sentThreads(): List<ThreadHit> = withContext(Dispatchers.IO) {
        perThread(repo.sentMessages(), unread = false, fromOldest = false)
    }

    /** A category: per thread, its newest message there; with [unreadOnly], its unread ones from the first. */
    suspend fun categoryThreads(category: String, unreadOnly: Boolean): List<ThreadHit> = withContext(Dispatchers.IO) {
        if (unreadOnly) {
            val unread = repo.unreadMessages(5000)
            val cats = store.categoriesFor(unread.map { it.kind to it.id })
            return@withContext perThread(unread.filter { cats[it.kind to it.id] == category }, unread = true, fromOldest = true)
        }
        val filed = store.latestPerThread(category)
        val sms = repo.smsByIds(filed.filter { it.kind == org.jusapps.jusms.data.MessageKind.SMS }.map { it.id })
        filed.mapNotNull { f ->
            val m = when (f.kind) {
                org.jusapps.jusms.data.MessageKind.SMS -> sms[f.id] ?: return@mapNotNull null
                org.jusapps.jusms.data.MessageKind.MMS -> Message(
                    kind = f.kind, id = f.id, threadId = f.threadId, address = f.address,
                    body = repo.mmsParts(f.id).first.ifBlank { "Picture message" }, date = f.date,
                    outgoing = false, state = org.jusapps.jusms.data.DeliveryState.RECEIVED, read = true,
                )
            }
            ThreadHit(m.asHit(unread = !m.read), f.count, "${f.kind.key}:${f.id}")
        }
    }

    /** Marks one received message read (opened from a list that points at it). */
    fun markMessageRead(message: Message) = viewModelScope.launch(Dispatchers.IO) {
        repo.markMessageRead(message.kind, message.id)
        if (repo.unreadByThread()[message.threadId] == null) Notifier.cancel(getApplication(), message.threadId)
    }

    /** Messages pinned in their chats, most recently pinned first. */
    suspend fun pinnedHits(): List<org.jusapps.jusms.search.SearchHit> = withContext(Dispatchers.IO) {
        val pins = store.pinnedMessages()
        val ids = pins.keys.filter { it.startsWith(MessageKind.SMS.key + ":") }.mapNotNull { it.substringAfter(':').toLongOrNull() }
        val sms = repo.smsByIds(ids)
        val cats = store.categoriesFor(ids.map { MessageKind.SMS to it })
        pins.entries.sortedByDescending { it.value }.mapNotNull { (key, _) ->
            val m = key.substringAfter(':').toLongOrNull()?.let { sms[it] } ?: return@mapNotNull null
            org.jusapps.jusms.search.SearchHit(m.kind, m.id, m.threadId, m.address, m.date, m.body, cats[m.kind to m.id], emptySet(), false, 0.0)
        }
    }

    suspend fun starredHits(): List<org.jusapps.jusms.search.SearchHit> = withContext(Dispatchers.IO) {
        val list = store.starredMessages()
        val cats = store.categoriesFor(list.map { it.first to it.second })
        list.mapNotNull { (kind, id, _) ->
            val m = if (kind == org.jusapps.jusms.data.MessageKind.SMS) repo.sms(id) else null
            m?.let {
                org.jusapps.jusms.search.SearchHit(kind, id, it.threadId, it.address, it.date, it.body, cats[kind to id], emptySet(), false, 0.0)
            }
        }.sortedByDescending { it.date }
    }

    suspend fun scheduled(threadIds: List<Long>): List<CategoryStore.Scheduled> = withContext(Dispatchers.IO) { store.scheduledIn(threadIds) }

    fun schedule(address: String, threadId: Long, body: String, at: Long, sim: Int?) = viewModelScope.launch(Dispatchers.IO) {
        org.jusapps.jusms.sms.Scheduler.schedule(getApplication(), address, threadId, body, at, sim ?: -1)
    }

    fun cancelScheduled(id: Long) = viewModelScope.launch(Dispatchers.IO) { org.jusapps.jusms.sms.Scheduler.cancel(getApplication(), id) }
    fun sendScheduledNow(id: Long) = viewModelScope.launch(Dispatchers.IO) { org.jusapps.jusms.sms.Scheduler.sendNow(getApplication(), id) }

    fun markAllRead() = _conversations.value.filter { it.unread }.forEach { markRead(it.threadIds) }

    suspend fun messages(threadId: Long): List<Message> = withContext(Dispatchers.IO) {
        val classes = store.forThread(threadId)
        repo.messages(threadId).map { m ->
            val c = classes[m.kind to m.id]
            m.copy(category = c?.first, categorySource = c?.second)
        }
    }

    suspend fun conversation(threadId: Long): Conversation? = withContext(Dispatchers.IO) {
        _conversations.value.firstOrNull { it.threadId == threadId } ?: repo.conversation(threadId)
    }

    suspend fun threadFor(address: String): Long? = withContext(Dispatchers.IO) {
        runCatching { repo.threadIdFor(address) }.getOrNull()
    }

    fun markRead(threadId: Long) = viewModelScope.launch(Dispatchers.IO) {
        repo.markThreadRead(threadId)
        Notifier.cancel(getApplication(), threadId)
    }

    fun deleteThread(threadId: Long) = viewModelScope.launch(Dispatchers.IO) {
        // Its texts wait in the recycle bin (if on); the thread goes now.
        if (org.jusapps.jusms.data.RecycleBin.get(getApplication()).moveThread(threadId)) {
            store.deleteForThread(threadId)
            org.jusapps.jusms.sms.ConversationShortcuts.remove(getApplication(), listOf(threadId))
        }
    }

    fun deleteMessage(message: Message) = viewModelScope.launch(Dispatchers.IO) {
        if (message.kind == MessageKind.SMS) org.jusapps.jusms.data.RecycleBin.get(getApplication()).moveSms(listOf(message.id))
        // Picture messages can't be put back: deleted at once.
        else if (repo.deleteMessage(message.kind, message.id)) store.deleteForMessage(message.kind, message.id)
    }

    fun send(address: String, text: String, threadId: Long?, sim: Int? = null, onDone: (Boolean) -> Unit) =
        viewModelScope.launch(Dispatchers.IO) {
            val ok = SmsSender.send(getApplication(), address, text, threadId, sim)
            withContext(Dispatchers.Main) { onDone(ok) }
        }

    /** The user's category for a message; with [forSender], for everything from its sender too. */
    fun setCategory(message: Message, category: String, forSender: Boolean) =
        viewModelScope.launch(Dispatchers.IO) {
            store.setByUser(message.kind, message.id, category, message.address, message.body)
            if (forSender) store.setSenderRule(message.address, category)
        }

    fun setSenderRule(address: String, category: String) =
        viewModelScope.launch(Dispatchers.IO) { store.setSenderRule(address, category) }

    fun recategorizeAll() = viewModelScope.launch(Dispatchers.IO) {
        store.requeueAll()
        ClassifyWorker.enqueue(getApplication())
    }

    fun queueUncertain() = viewModelScope.launch(Dispatchers.IO) {
        store.requeueUncertain(Categorizer.threshold(store), Categorizer.autoAiSince())
        ClassifyWorker.enqueue(getApplication())
    }

    override fun onCleared() {
        getApplication<Application>().contentResolver.unregisterContentObserver(observer)
    }
}
