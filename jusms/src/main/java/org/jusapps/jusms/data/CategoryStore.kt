package org.jusapps.jusms.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The app's own data: categories, each message's category, sender rules and
 * the user's corrections. Messages themselves stay in the phone's store;
 * rows here point at them by (kind, provider id).
 *
 * Sources of a message's category, strongest first:
 * - `user`: the user picked it for this message. Never overwritten.
 * - `sender`: a sender rule ("everything from X is Y").
 * - `ai`: the on-device model.
 * - `rule`: the built-in keyword rules (with a confidence; low ones are
 *   queued for the model via `needs_ai`).
 * - `outgoing`: a sent message, filed with its thread.
 */
class CategoryStore private constructor(context: Context) :
    SQLiteOpenHelper(context, "categories.db", null, 10) {

    companion object {
        private const val SPAM = "Spam"
        /** Rule confidence at which a Spam verdict outranks the model. */
        const val SPAM_KEEP = 0.69f
        @Volatile private var instance: CategoryStore? = null
        fun get(context: Context): CategoryStore = instance ?: synchronized(this) {
            instance ?: CategoryStore(context.applicationContext).also { instance = it }
        }

        const val SOURCE_USER = "user"
        const val SOURCE_SENDER = "sender"
        const val SOURCE_AI = "ai"
        const val SOURCE_RULE = "rule"
        const val SOURCE_OUTGOING = "outgoing"

        val BUILTIN = listOf(
            Category("Personal", "Messages from people: friends, family, colleagues, chats.", true, true, 0),
            Category("OTP", "One-time passwords and verification, login or security codes.", true, true, 1),
            Category("Transactions", "Money that actually moved: card or bank debits and credits, transfers, wallet and mobile money (UPI, Pix, M-Pesa...), refunds, balance after a transaction.", true, true, 2),
            Category("Bills", "Bills, invoices, dues, card statements, instalments, top-ups and recharges, plan expiry and payment reminders.", true, true, 3),
            Category("Deliveries", "Orders, shipping, parcels, delivery, rides, travel and booking updates from real services.", true, true, 4),
            Category("Updates", "Service notices from businesses, banks, apps or government that aren't money moving or offers: account changes, appointments, alerts.", true, true, 5),
            Category("Promotions", "Offers, sales, discounts, cashback offers, ads and marketing.", true, false, 6),
            Category("Spam", "Scams and phishing: fake prizes, fake parcel holds or unpaid tolls, account-lock or KYC threats, \"new number\" requests for money, suspicious links.", true, false, 7),
        )
    }

    /** Bumped on every write, so screens know to reload. */
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()
    private fun changed() { _version.value = _version.value + 1 }
    /** Tells the app to reload, after a batch written with notifyChange = false. */
    fun notifyChanged() = changed()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE categories (
                name TEXT PRIMARY KEY,
                description TEXT NOT NULL,
                builtin INTEGER NOT NULL,
                notify INTEGER NOT NULL,
                sort INTEGER NOT NULL,
                color INTEGER,
                show_label INTEGER,
                show_border INTEGER)"""
        )
        db.execSQL(
            """CREATE TABLE message_class (
                kind TEXT NOT NULL,
                msg_id INTEGER NOT NULL,
                thread_id INTEGER NOT NULL,
                address TEXT NOT NULL,
                date INTEGER NOT NULL,
                outgoing INTEGER NOT NULL,
                category TEXT NOT NULL,
                source TEXT NOT NULL,
                confidence REAL NOT NULL,
                needs_ai INTEGER NOT NULL,
                PRIMARY KEY (kind, msg_id))"""
        )
        db.execSQL("CREATE INDEX mc_thread ON message_class(thread_id, date)")
        db.execSQL("CREATE INDEX mc_queue ON message_class(needs_ai, date)")
        db.execSQL("CREATE INDEX mc_address ON message_class(address)")
        db.execSQL(
            """CREATE TABLE sender_rules (
                address TEXT PRIMARY KEY,
                category TEXT NOT NULL,
                created INTEGER NOT NULL)"""
        )
        db.execSQL(
            """CREATE TABLE corrections (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                address TEXT NOT NULL,
                body TEXT NOT NULL,
                category TEXT NOT NULL,
                created INTEGER NOT NULL)"""
        )
        BUILTIN.forEach { db.insert("categories", null, it.toValues()) }
        createGroupTables(db)
        SearchIndex.createTables(db)
        createInboxTables(db)
        createMessageTables(db)
        createMoneyTables(db)
        createInsightTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createGroupTables(db)
        if (oldVersion < 3) SearchIndex.createTables(db)
        if (oldVersion < 4) createInboxTables(db)
        if (oldVersion < 5) createMessageTables(db)
        // A colour per category, the user's choice: none until they pick one.
        if (oldVersion < 6) db.execSQL("ALTER TABLE categories ADD COLUMN color INTEGER")
        // Label and outline under "All", per category; null: the default (see Category).
        if (oldVersion < 8) createPinTable(db)
        if (oldVersion < 7) {
            db.execSQL("ALTER TABLE categories ADD COLUMN show_label INTEGER")
            db.execSQL("ALTER TABLE categories ADD COLUMN show_border INTEGER")
        }
        if (oldVersion < 9) createMoneyTables(db)
        if (oldVersion < 10) createInsightTable(db)
    }

    /**
     * The user's own word on Money and Due: a merchant's spending category,
     * entries that aren't transactions, bills marked paid or dismissed, and
     * reminders (a message, a bill or a note, at a time).
     */
    /** What the model read from each message (see llm/Insights), as JSON: read once, used everywhere. */
    private fun createInsightTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS insights (msg_key TEXT PRIMARY KEY, data TEXT NOT NULL, model TEXT NOT NULL, at INTEGER NOT NULL)")
    }

    fun insight(msgKey: String): String? = readableDatabase.rawQuery("SELECT data FROM insights WHERE msg_key = ?", arrayOf(msgKey))
        .use { c -> if (c.moveToNext()) c.getString(0) else null }

    fun putInsight(msgKey: String, data: String, model: String) {
        writableDatabase.insertWithOnConflict("insights", null, ContentValues().apply {
            put("msg_key", msgKey); put("data", data); put("model", model); put("at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
        changed()
    }

    private fun createMoneyTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS merchant_category (merchant TEXT PRIMARY KEY, category TEXT NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS ledger_excluded (msg_key TEXT PRIMARY KEY)")
        db.execSQL("CREATE TABLE IF NOT EXISTS due_state (id TEXT PRIMARY KEY, state TEXT NOT NULL, at INTEGER NOT NULL)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS reminders (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                msg_key TEXT,
                thread_id INTEGER NOT NULL,
                due_id TEXT,
                title TEXT NOT NULL,
                at INTEGER NOT NULL,
                done INTEGER NOT NULL)"""
        )
    }

    // ---- Money and Due ----

    /** Received messages filed under [categories] (or from [alsoAddresses]): (kind, id, thread, address, date). */
    fun filedIn(categories: Collection<String>, since: Long): List<Filed> {
        val marks = categories.joinToString(",") { "?" }
        return readableDatabase.rawQuery(
            "SELECT kind, msg_id, thread_id, address, date FROM message_class WHERE outgoing = 0 AND date >= ? AND category IN ($marks) ORDER BY date",
            arrayOf(since.toString()) + categories.toTypedArray(),
        ).use { c ->
            buildList { while (c.moveToNext()) add(Filed(MessageKind.of(c.getString(0)), c.getLong(1), c.getLong(2), c.getString(3), c.getLong(4))) }
        }
    }

    fun merchantCategories(): Map<String, String> = readableDatabase.rawQuery("SELECT merchant, category FROM merchant_category", null)
        .use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) } }

    fun setMerchantCategory(merchant: String, category: String?) {
        if (category == null) writableDatabase.delete("merchant_category", "merchant = ?", arrayOf(merchant))
        else writableDatabase.insertWithOnConflict("merchant_category", null, ContentValues().apply { put("merchant", merchant); put("category", category) }, SQLiteDatabase.CONFLICT_REPLACE)
        changed()
    }

    fun excludedFromLedger(): Set<String> = readableDatabase.rawQuery("SELECT msg_key FROM ledger_excluded", null)
        .use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }

    fun setExcludedFromLedger(key: String, excluded: Boolean) {
        if (excluded) writableDatabase.insertWithOnConflict("ledger_excluded", null, ContentValues().apply { put("msg_key", key) }, SQLiteDatabase.CONFLICT_REPLACE)
        else writableDatabase.delete("ledger_excluded", "msg_key = ?", arrayOf(key))
        changed()
    }

    /** "paid" or "dismissed", by due id. */
    fun dueStates(): Map<String, String> = readableDatabase.rawQuery("SELECT id, state FROM due_state", null)
        .use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) } }

    fun setDueState(id: String, state: String?) {
        if (state == null) writableDatabase.delete("due_state", "id = ?", arrayOf(id))
        else writableDatabase.insertWithOnConflict("due_state", null, ContentValues().apply { put("id", id); put("state", state); put("at", System.currentTimeMillis()) }, SQLiteDatabase.CONFLICT_REPLACE)
        changed()
    }

    data class Reminder(val id: Long, val msgKey: String?, val threadId: Long, val dueId: String?, val title: String, val at: Long, val done: Boolean)

    fun reminders(includeDone: Boolean = false): List<Reminder> = readableDatabase.rawQuery(
        "SELECT id, msg_key, thread_id, due_id, title, at, done FROM reminders" + (if (includeDone) "" else " WHERE done = 0") + " ORDER BY at",
        null,
    ).use { c ->
        buildList { while (c.moveToNext()) add(Reminder(c.getLong(0), c.getString(1), c.getLong(2), c.getString(3), c.getString(4), c.getLong(5), c.getInt(6) == 1)) }
    }

    fun reminder(id: Long): Reminder? = reminders(includeDone = true).firstOrNull { it.id == id }

    /** The reminder on a message ("sms:123"), done or not; the latest if there are several. */
    fun reminderFor(msgKey: String): Reminder? = readableDatabase.rawQuery(
        "SELECT id, msg_key, thread_id, due_id, title, at, done FROM reminders WHERE msg_key = ? ORDER BY id DESC LIMIT 1",
        arrayOf(msgKey),
    ).use { c -> if (c.moveToNext()) Reminder(c.getLong(0), c.getString(1), c.getLong(2), c.getString(3), c.getString(4), c.getLong(5), c.getInt(6) == 1) else null }

    fun addReminder(msgKey: String?, threadId: Long, dueId: String?, title: String, at: Long): Long {
        val id = writableDatabase.insert("reminders", null, ContentValues().apply {
            put("msg_key", msgKey); put("thread_id", threadId); put("due_id", dueId); put("title", title); put("at", at); put("done", 0)
        })
        changed()
        return id
    }

    fun setReminderDone(id: Long, done: Boolean = true) {
        writableDatabase.update("reminders", ContentValues().apply { put("done", if (done) 1 else 0) }, "id = ?", arrayOf(id.toString()))
        changed()
    }

    fun moveReminder(id: Long, at: Long) {
        writableDatabase.update("reminders", ContentValues().apply { put("at", at); put("done", 0) }, "id = ?", arrayOf(id.toString()))
        changed()
    }

    fun deleteReminder(id: Long) {
        writableDatabase.delete("reminders", "id = ?", arrayOf(id.toString()))
        changed()
    }

    /** Scheduled (not yet sent) messages and starred messages. */
    private fun createMessageTables(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS scheduled (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                address TEXT NOT NULL,
                thread_id INTEGER NOT NULL,
                body TEXT NOT NULL,
                at INTEGER NOT NULL,
                sub_id INTEGER NOT NULL)"""
        )
        db.execSQL("CREATE TABLE IF NOT EXISTS starred (kind TEXT NOT NULL, msg_id INTEGER NOT NULL, thread_id INTEGER NOT NULL, PRIMARY KEY (kind, msg_id))")
        createPinTable(db)
    }

    /** Messages pinned at the top of their chat. */
    private fun createPinTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS pinned_messages (kind TEXT NOT NULL, msg_id INTEGER NOT NULL, thread_id INTEGER NOT NULL, at INTEGER NOT NULL, PRIMARY KEY (kind, msg_id))")
    }

    // ---- Scheduled messages ----

    data class Scheduled(val id: Long, val address: String, val threadId: Long, val body: String, val at: Long, val subId: Int)

    private fun scheduledWhere(where: String?, args: Array<String>?): List<Scheduled> = readableDatabase.rawQuery(
        "SELECT id, address, thread_id, body, at, sub_id FROM scheduled" + (where?.let { " WHERE $it" } ?: "") + " ORDER BY at",
        args,
    ).use { c -> buildList { while (c.moveToNext()) add(Scheduled(c.getLong(0), c.getString(1), c.getLong(2), c.getString(3), c.getLong(4), c.getInt(5))) } }

    fun scheduled(): List<Scheduled> = scheduledWhere(null, null)
    fun scheduledIn(threadIds: Collection<Long>): List<Scheduled> =
        if (threadIds.isEmpty()) emptyList() else scheduledWhere("thread_id IN (${threadIds.joinToString(",")})", null)
    fun scheduledById(id: Long): Scheduled? = scheduledWhere("id = ?", arrayOf(id.toString())).firstOrNull()

    fun addScheduled(address: String, threadId: Long, body: String, at: Long, subId: Int): Long {
        val id = writableDatabase.insert("scheduled", null, ContentValues().apply {
            put("address", address); put("thread_id", threadId); put("body", body); put("at", at); put("sub_id", subId)
        })
        changed()
        return id
    }

    fun deleteScheduled(id: Long) {
        writableDatabase.delete("scheduled", "id = ?", arrayOf(id.toString()))
        changed()
    }

    // ---- Starred messages ----

    /** Starred messages as "sms:12" keys. */
    fun starredKeys(): Set<String> = readableDatabase.rawQuery("SELECT kind, msg_id FROM starred", null)
        .use { c -> buildSet { while (c.moveToNext()) add("${c.getString(0)}:${c.getLong(1)}") } }

    /** A received message filed under a category; [count]: how many its thread has there. */
    data class Filed(val kind: MessageKind, val id: Long, val threadId: Long, val address: String, val date: Long, val count: Int = 1)

    /** Per thread: its newest received message filed under [category], and how many it has there. */
    fun latestPerThread(category: String): List<Filed> = readableDatabase.rawQuery(
        """SELECT m.kind, m.msg_id, m.thread_id, m.address, m.date, x.n FROM message_class m
           JOIN (SELECT thread_id t, MAX(date) d, COUNT(*) n FROM message_class
                 WHERE category = ? AND outgoing = 0 GROUP BY thread_id) x
           ON m.thread_id = x.t AND m.date = x.d
           WHERE m.category = ? AND m.outgoing = 0 ORDER BY m.date DESC""",
        arrayOf(category, category),
    ).use { c ->
        val seen = HashSet<Long>()
        buildList {
            while (c.moveToNext()) {
                val thread = c.getLong(2)
                if (seen.add(thread)) add(Filed(MessageKind.of(c.getString(0)), c.getLong(1), thread, c.getString(3), c.getLong(4), c.getInt(5)))
            }
        }
    }

    // ---- Pinned messages ----

    /** Pinned messages as "sms:12" keys, with when each was pinned. */
    fun pinnedMessages(): Map<String, Long> = readableDatabase.rawQuery("SELECT kind, msg_id, at FROM pinned_messages", null)
        .use { c -> buildMap { while (c.moveToNext()) put("${c.getString(0)}:${c.getLong(1)}", c.getLong(2)) } }

    fun setMessagePinned(kind: MessageKind, id: Long, threadId: Long, pinned: Boolean) {
        if (pinned) writableDatabase.insertWithOnConflict("pinned_messages", null, ContentValues().apply {
            put("kind", kind.key); put("msg_id", id); put("thread_id", threadId); put("at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
        else writableDatabase.delete("pinned_messages", "kind = ? AND msg_id = ?", arrayOf(kind.key, id.toString()))
        changed()
    }

    fun starredMessages(): List<Triple<MessageKind, Long, Long>> = readableDatabase.rawQuery("SELECT kind, msg_id, thread_id FROM starred", null)
        .use { c -> buildList { while (c.moveToNext()) add(Triple(if (c.getString(0) == MessageKind.MMS.key) MessageKind.MMS else MessageKind.SMS, c.getLong(1), c.getLong(2))) } }

    fun setStarred(kind: MessageKind, id: Long, threadId: Long, starred: Boolean) {
        if (starred) writableDatabase.insertWithOnConflict("starred", null, ContentValues().apply {
            put("kind", kind.key); put("msg_id", id); put("thread_id", threadId)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        else writableDatabase.delete("starred", "kind = ? AND msg_id = ?", arrayOf(kind.key, id.toString()))
        changed()
    }

    /** Pinned and archived conversations, and blocked senders. */
    private fun createInboxTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS conv_flags (conv_key TEXT PRIMARY KEY, pinned INTEGER NOT NULL DEFAULT 0, archived_at INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE IF NOT EXISTS blocked (address TEXT PRIMARY KEY, created INTEGER NOT NULL)")
    }

    // ---- Pin, archive, block ----

    data class ConvFlags(val pinned: Boolean, val archivedAt: Long)

    /** Inbox row key ([Conversation.key]) to its flags. */
    fun convFlags(): Map<String, ConvFlags> = readableDatabase.rawQuery(
        "SELECT conv_key, pinned, archived_at FROM conv_flags", null
    ).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), ConvFlags(c.getInt(1) == 1, c.getLong(2))) } }

    private fun putFlags(key: String, update: (ConvFlags) -> ConvFlags) {
        val now = convFlags()[key] ?: ConvFlags(false, 0)
        val next = update(now)
        if (!next.pinned && next.archivedAt == 0L) writableDatabase.delete("conv_flags", "conv_key = ?", arrayOf(key))
        else writableDatabase.insertWithOnConflict("conv_flags", null, ContentValues().apply {
            put("conv_key", key)
            put("pinned", if (next.pinned) 1 else 0)
            put("archived_at", next.archivedAt)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        changed()
    }

    fun setPinned(key: String, pinned: Boolean) = putFlags(key) { it.copy(pinned = pinned) }

    /** Archives until a newer message arrives (0 un-archives). */
    fun setArchived(key: String, at: Long) = putFlags(key) { it.copy(archivedAt = at, pinned = if (at > 0) false else it.pinned) }

    fun blocked(): Set<String> = readableDatabase.rawQuery("SELECT address FROM blocked", null)
        .use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }

    fun isBlocked(address: String): Boolean = readableDatabase.rawQuery(
        "SELECT 1 FROM blocked WHERE address = ?", arrayOf(normalizeAddress(address))
    ).use { it.moveToFirst() }

    /** Blocked senders' messages are filed as Spam and never notify. */
    fun block(address: String) {
        writableDatabase.insertWithOnConflict("blocked", null, ContentValues().apply {
            put("address", normalizeAddress(address))
            put("created", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
        setSenderRule(address, SPAM)
    }

    fun unblock(address: String) {
        val key = normalizeAddress(address)
        writableDatabase.delete("blocked", "address = ?", arrayOf(key))
        if (senderRule(address) == SPAM) deleteSenderRule(key)
        changed()
    }

    /** Sender groups: several sender IDs the user agreed are one company. */
    private fun createGroupTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS sender_groups (sender_key TEXT PRIMARY KEY, name TEXT NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS dismissed_groups (prefix TEXT PRIMARY KEY)")
    }

    // ---- Sender groups ----

    /** Sender key (see [senderKey]) to group name. */
    fun senderGroups(): Map<String, String> = readableDatabase.rawQuery(
        "SELECT sender_key, name FROM sender_groups", null
    ).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) } }

    fun groupName(address: String): String? = senderKey(address)?.let { key ->
        readableDatabase.rawQuery("SELECT name FROM sender_groups WHERE sender_key = ?", arrayOf(key))
            .use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }

    /** Puts [keys] in the group [name], moving them out of any other group. */
    fun setGroup(name: String, keys: Collection<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            keys.forEach { k ->
                db.insertWithOnConflict("sender_groups", null, ContentValues().apply {
                    put("sender_key", k); put("name", name.trim())
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changed()
    }

    /** Sender keys in the group [name]. */
    fun groupMembers(name: String): List<String> = readableDatabase.rawQuery(
        "SELECT sender_key FROM sender_groups WHERE name = ? ORDER BY sender_key", arrayOf(name)
    ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    /** Takes [keys] out of whatever group they are in: each becomes its own conversation again. */
    fun removeFromGroup(keys: Collection<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            keys.forEach { db.delete("sender_groups", "sender_key = ?", arrayOf(it)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changed()
    }

    fun renameGroup(old: String, new: String) {
        writableDatabase.update("sender_groups", ContentValues().apply { put("name", new.trim()) }, "name = ?", arrayOf(old))
        changed()
    }

    fun ungroup(name: String) {
        writableDatabase.delete("sender_groups", "name = ?", arrayOf(name))
        changed()
    }

    fun dismissedGroups(): Set<String> = readableDatabase.rawQuery("SELECT prefix FROM dismissed_groups", null)
        .use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }

    fun dismissGroup(prefix: String) {
        writableDatabase.insertWithOnConflict("dismissed_groups", null, ContentValues().apply { put("prefix", prefix) }, SQLiteDatabase.CONFLICT_IGNORE)
        changed()
    }

    private fun Category.toValues() = ContentValues().apply {
        put("name", name)
        put("description", description)
        put("builtin", if (builtin) 1 else 0)
        put("notify", if (notify) 1 else 0)
        put("sort", sort)
    }

    // ---- Categories ----

    fun categories(): List<Category> = readableDatabase.rawQuery(
        "SELECT name, description, builtin, notify, sort, color, show_label, show_border FROM categories ORDER BY sort, name", null
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                val name = c.getString(0)
                val default = Category(name, c.getString(1), c.getInt(2) == 1, c.getInt(3) == 1, c.getInt(4), if (c.isNull(5)) null else c.getInt(5))
                add(
                    default.copy(
                        showLabel = if (c.isNull(6)) default.showLabel else c.getInt(6) == 1,
                        showBorder = if (c.isNull(7)) default.showBorder else c.getInt(7) == 1,
                    )
                )
            }
        }
    }

    /** Whether [name] shows its label and its outline under "All"; null leaves one as it is. */
    fun setCategoryDisplay(name: String, label: Boolean? = null, border: Boolean? = null) {
        val values = ContentValues().apply {
            label?.let { put("show_label", if (it) 1 else 0) }
            border?.let { put("show_border", if (it) 1 else 0) }
        }
        if (values.size() == 0) return
        writableDatabase.update("categories", values, "name = ?", arrayOf(name))
        changed()
    }

    /** Gives [name] a colour (an index into the app's category colours), or none. */
    fun setCategoryColor(name: String, color: Int?) {
        writableDatabase.update("categories", ContentValues().apply { if (color == null) putNull("color") else put("color", color) }, "name = ?", arrayOf(name))
        changed()
    }

    fun hasCustomCategories(): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM categories WHERE builtin = 0 LIMIT 1", null)
            .use { it.moveToFirst() }

    /** Names may hold letters, digits, spaces, & and -. Returns false if taken. */
    fun addCategory(name: String, description: String): Boolean {
        val clean = sanitizeName(name)
        if (clean.isEmpty()) return false
        val sort = readableDatabase.rawQuery("SELECT COALESCE(MAX(sort), 0) + 1 FROM categories", null)
            .use { it.moveToFirst(); it.getInt(0) }
        val id = writableDatabase.insert(
            "categories", null,
            Category(clean, description.trim().ifEmpty { clean }, false, true, sort).toValues()
        )
        if (id >= 0) changed()
        return id >= 0
    }

    fun updateCategory(name: String, description: String? = null, notify: Boolean? = null) {
        val values = ContentValues()
        description?.let { values.put("description", it.trim()) }
        notify?.let { values.put("notify", if (it) 1 else 0) }
        if (values.size() == 0) return
        writableDatabase.update("categories", values, "name = ?", arrayOf(name))
        changed()
    }

    /**
     * Deletes a custom category. Its messages go back to the queue: rules
     * file them again and the model (if any) re-checks them.
     */
    fun deleteCategory(name: String, fallback: (String) -> Pair<String, Float>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("categories", "name = ? AND builtin = 0", arrayOf(name))
            db.delete("sender_rules", "category = ?", arrayOf(name))
            db.delete("corrections", "category = ?", arrayOf(name))
            db.update(
                "message_class",
                ContentValues().apply {
                    put("category", "Updates")
                    put("source", SOURCE_RULE)
                    put("confidence", 0f)
                    put("needs_ai", 1)
                },
                "category = ?", arrayOf(name),
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changed()
    }

    fun sanitizeName(name: String) =
        name.trim().replace(Regex("[^\\p{L}\\p{N} &-]"), "").replace(Regex("\\s+"), " ").take(32)

    fun notifyFor(category: String?): Boolean {
        if (category == null) return true
        return readableDatabase.rawQuery("SELECT notify FROM categories WHERE name = ?", arrayOf(category))
            .use { c -> if (c.moveToFirst()) c.getInt(0) == 1 else true }
    }

    // ---- Message categories ----

    /** Category of each message in [keys] ("sms:12"), for search results. */
    fun categoriesFor(keys: Collection<Pair<MessageKind, Long>>): Map<Pair<MessageKind, Long>, String> {
        val out = HashMap<Pair<MessageKind, Long>, String>()
        keys.groupBy { it.first }.forEach { (kind, list) ->
            list.map { it.second }.chunked(500).forEach { ids ->
                readableDatabase.rawQuery(
                    "SELECT msg_id, category FROM message_class WHERE kind = ? AND msg_id IN (${ids.joinToString(",")})",
                    arrayOf(kind.key),
                ).use { c -> while (c.moveToNext()) out[kind to c.getLong(0)] = c.getString(1) }
            }
        }
        return out
    }

    /** Messages last filed by [source], e.g. to re-file rule verdicts after the rules change. */
    fun idsWithSource(kind: MessageKind, source: String): HashSet<Long> =
        readableDatabase.rawQuery("SELECT msg_id FROM message_class WHERE kind = ? AND source = ?", arrayOf(kind.key, source))
            .use { c -> HashSet<Long>().apply { while (c.moveToNext()) add(c.getLong(0)) } }

    /** Ids of [kind] messages filed by [source] under [category]. */
    fun idsWithSourceIn(kind: MessageKind, source: String, category: String): HashSet<Long> =
        readableDatabase.rawQuery(
            "SELECT msg_id FROM message_class WHERE kind = ? AND source = ? AND category = ?",
            arrayOf(kind.key, source, category),
        ).use { c -> HashSet<Long>().apply { while (c.moveToNext()) add(c.getLong(0)) } }

    fun knownIds(kind: MessageKind): HashSet<Long> =
        readableDatabase.rawQuery("SELECT msg_id FROM message_class WHERE kind = ?", arrayOf(kind.key))
            .use { c -> HashSet<Long>().apply { while (c.moveToNext()) add(c.getLong(0)) } }

    fun put(
        kind: MessageKind, msgId: Long, threadId: Long, address: String, date: Long,
        outgoing: Boolean, category: String, source: String, confidence: Float, needsAi: Boolean,
        notifyChange: Boolean = true,
    ) {
        writableDatabase.insertWithOnConflict(
            "message_class", null,
            ContentValues().apply {
                put("kind", kind.key)
                put("msg_id", msgId)
                put("thread_id", threadId)
                put("address", address)
                put("date", date)
                put("outgoing", if (outgoing) 1 else 0)
                put("category", category)
                put("source", source)
                put("confidence", confidence)
                put("needs_ai", if (needsAi) 1 else 0)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
        if (notifyChange) changed()
    }

    fun <T> batch(block: () -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val r = block()
            db.setTransactionSuccessful()
            return r
        } finally {
            db.endTransaction()
            changed()
        }
    }

    /** The model's answer for a queued message, unless the user got there first. */
    /**
     * Files the model's answer over a rule verdict. A message the rules
     * flagged as a likely scam stays Spam: a small model is easily talked
     * round by "Hi Mum, this is my new number", and a missed scam costs
     * more than a misfiled message.
     */
    fun putAi(kind: MessageKind, msgId: Long, category: String) {
        val db = writableDatabase
        db.update(
            "message_class",
            ContentValues().apply {
                put("category", category)
                put("source", SOURCE_AI)
                put("confidence", 0.9f)
                put("needs_ai", 0)
            },
            "kind = ? AND msg_id = ? AND source IN (?, ?) AND NOT (source = ? AND category = ? AND confidence >= ? AND ? <> ?)",
            arrayOf(kind.key, msgId.toString(), SOURCE_RULE, SOURCE_AI, SOURCE_RULE, SPAM, SPAM_KEEP.toString(), category, SPAM),
        )
        db.update("message_class", ContentValues().apply { put("needs_ai", 0) }, "kind = ? AND msg_id = ?", arrayOf(kind.key, msgId.toString()))
        changed()
    }

    fun clearNeedsAi(kind: MessageKind, msgId: Long) {
        writableDatabase.update(
            "message_class", ContentValues().apply { put("needs_ai", 0) },
            "kind = ? AND msg_id = ?", arrayOf(kind.key, msgId.toString()),
        )
    }

    fun classification(kind: MessageKind, msgId: Long): Classification? = readableDatabase.rawQuery(
        "SELECT thread_id, category, source, confidence FROM message_class WHERE kind = ? AND msg_id = ?",
        arrayOf(kind.key, msgId.toString()),
    ).use { c ->
        if (c.moveToFirst()) Classification(kind, msgId, c.getLong(0), c.getString(1), c.getString(2), c.getFloat(3))
        else null
    }

    fun forThread(threadId: Long): Map<Pair<MessageKind, Long>, Pair<String, String>> = forThreads(listOf(threadId))

    /** Category and source of every classified message in [threadIds], in one query. */
    fun forThreads(threadIds: Collection<Long>): Map<Pair<MessageKind, Long>, Pair<String, String>> = buildMap {
        threadIds.chunked(500).forEach { chunk ->
            readableDatabase.rawQuery(
                "SELECT kind, msg_id, category, source FROM message_class WHERE thread_id IN (${chunk.joinToString(",")})", null,
            ).use { c ->
                while (c.moveToNext()) put(MessageKind.of(c.getString(0)) to c.getLong(1), c.getString(2) to c.getString(3))
            }
        }
    }

    /** Per thread: the newest received message's category, and all categories. */
    fun threadCategories(): Map<Long, Pair<String?, Set<String>>> {
        val latest = HashMap<Long, String>()
        readableDatabase.rawQuery(
            """SELECT m.thread_id, m.category FROM message_class m
               JOIN (SELECT thread_id, MAX(date) d FROM message_class WHERE outgoing = 0 GROUP BY thread_id) x
               ON m.thread_id = x.thread_id AND m.date = x.d AND m.outgoing = 0""",
            null,
        ).use { c -> while (c.moveToNext()) latest[c.getLong(0)] = c.getString(1) }
        val all = HashMap<Long, MutableSet<String>>()
        readableDatabase.rawQuery("SELECT DISTINCT thread_id, category FROM message_class", null).use { c ->
            while (c.moveToNext()) all.getOrPut(c.getLong(0)) { mutableSetOf() } += c.getString(1)
        }
        // A thread of only sent messages takes its sent messages' category.
        return (latest.keys + all.keys).associateWith { id ->
            (latest[id] ?: all[id]?.firstOrNull()) to all[id].orEmpty()
        }
    }

    /** The category of the thread's newest received message. */
    fun latestIncomingCategory(threadId: Long): String? = readableDatabase.rawQuery(
        "SELECT category FROM message_class WHERE thread_id = ? AND outgoing = 0 ORDER BY date DESC LIMIT 1",
        arrayOf(threadId.toString()),
    ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    fun counts(): Map<String, Int> = readableDatabase.rawQuery(
        "SELECT category, COUNT(*) FROM message_class WHERE outgoing = 0 GROUP BY category", null
    ).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getInt(1)) } }

    /** Received OTPs older than [before]: (kind, id). */
    fun otpOlderThan(before: Long): List<Pair<MessageKind, Long>> = readableDatabase.rawQuery(
        "SELECT kind, msg_id FROM message_class WHERE category = 'OTP' AND outgoing = 0 AND date < ?",
        arrayOf(before.toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(MessageKind.of(c.getString(0)) to c.getLong(1)) } }

    // ---- The model's queue ----

    data class Queued(val kind: MessageKind, val msgId: Long, val threadId: Long, val address: String)

    fun nextForAi(): Queued? = readableDatabase.rawQuery(
        "SELECT kind, msg_id, thread_id, address FROM message_class WHERE needs_ai = 1 ORDER BY date DESC LIMIT 1",
        null,
    ).use { c ->
        if (c.moveToFirst()) Queued(MessageKind.of(c.getString(0)), c.getLong(1), c.getLong(2), c.getString(3)) else null
    }

    fun queueSize(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM message_class WHERE needs_ai = 1", null)
            .use { it.moveToFirst(); it.getInt(0) }

    /** Sends every received message not set by the user or a sender rule back to the model. */
    fun requeueAll(): Int {
        val n = writableDatabase.update(
            "message_class", ContentValues().apply { put("needs_ai", 1) },
            "outgoing = 0 AND source IN (?, ?)", arrayOf(SOURCE_RULE, SOURCE_AI),
        )
        changed()
        return n
    }

    /** Queues the low-confidence rule results since [since] (after a model is chosen). */
    fun requeueUncertain(threshold: Float, since: Long): Int {
        val n = writableDatabase.update(
            "message_class", ContentValues().apply { put("needs_ai", 1) },
            "outgoing = 0 AND source = ? AND confidence < ? AND date >= ?",
            arrayOf(SOURCE_RULE, threshold.toString(), since.toString()),
        )
        changed()
        return n
    }

    fun clearQueue() {
        writableDatabase.update("message_class", ContentValues().apply { put("needs_ai", 0) }, "needs_ai = 1", null)
        changed()
    }

    // ---- User choices ----

    /** The user's category for one message; remembered as an example for the model. */
    fun setByUser(kind: MessageKind, msgId: Long, category: String, address: String, body: String) {
        writableDatabase.update(
            "message_class",
            ContentValues().apply {
                put("category", category)
                put("source", SOURCE_USER)
                put("confidence", 1f)
                put("needs_ai", 0)
            },
            "kind = ? AND msg_id = ?", arrayOf(kind.key, msgId.toString()),
        )
        if (body.isNotBlank()) {
            writableDatabase.insert("corrections", null, ContentValues().apply {
                put("address", address)
                put("body", body.take(300))
                put("category", category)
                put("created", System.currentTimeMillis())
            })
            writableDatabase.execSQL(
                "DELETE FROM corrections WHERE id NOT IN (SELECT id FROM corrections ORDER BY id DESC LIMIT 30)"
            )
        }
        changed()
    }

    // ---- Backup ----

    /** Messages whose category the user chose: (kind, id) to category. */
    fun userCategories(): Map<Pair<MessageKind, Long>, String> = readableDatabase.rawQuery(
        "SELECT kind, msg_id, category FROM message_class WHERE source = ?", arrayOf(SOURCE_USER)
    ).use { c ->
        buildMap { while (c.moveToNext()) MessageKind.entries.firstOrNull { it.key == c.getString(0) }?.let { put(it to c.getLong(1), c.getString(2)) } }
    }

    /** Restores the user's category for one message (no new correction: those come back on their own). */
    /** Each message's category from one source (for backups: the model's verdicts). */
    fun categoriesBySource(kind: MessageKind, source: String): Map<Long, String> = readableDatabase.rawQuery(
        "SELECT msg_id, category FROM message_class WHERE kind = ? AND source = ?", arrayOf(kind.key, source)
    ).use { c -> buildMap { while (c.moveToNext()) put(c.getLong(0), c.getString(1)) } }

    /**
     * A model verdict from a backup, so the model needn't read the message
     * again. Only over the rules' guess or another model verdict: a choice
     * of the user's, or a sender rule, wins.
     */
    fun restoreAiCategory(kind: MessageKind, msgId: Long, category: String) {
        writableDatabase.update(
            "message_class",
            ContentValues().apply { put("category", category); put("source", SOURCE_AI); put("confidence", 0.9f); put("needs_ai", 0) },
            "kind = ? AND msg_id = ? AND source IN (?, ?)", arrayOf(kind.key, msgId.toString(), SOURCE_RULE, SOURCE_AI),
        )
    }

    /** A reminder from a backup, unless the same one is already here. Returns its id, or null. */
    fun restoreReminder(msgKey: String?, threadId: Long, dueId: String?, title: String, at: Long, done: Boolean): Long? {
        if (reminders(includeDone = true).any { it.title == title && it.at == at && it.msgKey == msgKey }) return null
        return writableDatabase.insert("reminders", null, ContentValues().apply {
            put("msg_key", msgKey); put("thread_id", threadId); put("due_id", dueId); put("title", title); put("at", at); put("done", if (done) 1 else 0)
        })
    }

    fun restoreUserCategory(kind: MessageKind, msgId: Long, category: String) {
        writableDatabase.update(
            "message_class",
            ContentValues().apply { put("category", category); put("source", SOURCE_USER); put("confidence", 1f); put("needs_ai", 0) },
            "kind = ? AND msg_id = ?", arrayOf(kind.key, msgId.toString()),
        )
    }

    /** Puts back one correction from a backup, unless it's already there. */
    fun restoreCorrection(address: String, body: String, category: String) {
        val exists = readableDatabase.rawQuery(
            "SELECT 1 FROM corrections WHERE address = ? AND body = ? AND category = ? LIMIT 1", arrayOf(address, body, category)
        ).use { it.moveToFirst() }
        if (exists) return
        writableDatabase.insert("corrections", null, ContentValues().apply {
            put("address", address); put("body", body.take(300)); put("category", category); put("created", System.currentTimeMillis())
        })
        writableDatabase.execSQL("DELETE FROM corrections WHERE id NOT IN (SELECT id FROM corrections ORDER BY id DESC LIMIT 30)")
    }

    /** Recent corrections, newest first, as few-shot examples for the model. */
    fun corrections(limit: Int): List<Triple<String, String, String>> = readableDatabase.rawQuery(
        "SELECT address, body, category FROM corrections ORDER BY id DESC LIMIT ?", arrayOf(limit.toString())
    ).use { c -> buildList { while (c.moveToNext()) add(Triple(c.getString(0), c.getString(1), c.getString(2))) } }

    fun senderRules(): List<SenderRule> = readableDatabase.rawQuery(
        "SELECT address, category FROM sender_rules ORDER BY address", null
    ).use { c -> buildList { while (c.moveToNext()) add(SenderRule(c.getString(0), c.getString(1))) } }

    fun senderRule(address: String): String? = readableDatabase.rawQuery(
        "SELECT category FROM sender_rules WHERE address = ?", arrayOf(normalizeAddress(address))
    ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    /** Files everything from [address], past and future, under [category]. */
    fun setSenderRule(address: String, category: String) {
        val key = normalizeAddress(address)
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.insertWithOnConflict("sender_rules", null, ContentValues().apply {
                put("address", key)
                put("category", category)
                put("created", System.currentTimeMillis())
            }, SQLiteDatabase.CONFLICT_REPLACE)
            // Rows store the provider's raw address; match on the same key.
            val ids = ArrayList<Pair<String, Long>>()
            db.rawQuery(
                "SELECT kind, msg_id, address FROM message_class WHERE outgoing = 0 AND source != ?",
                arrayOf(SOURCE_USER),
            ).use { c ->
                while (c.moveToNext()) {
                    if (normalizeAddress(c.getString(2)) == key) ids += c.getString(0) to c.getLong(1)
                }
            }
            val values = ContentValues().apply {
                put("category", category)
                put("source", SOURCE_SENDER)
                put("confidence", 1f)
                put("needs_ai", 0)
            }
            ids.forEach { (kind, id) ->
                db.update("message_class", values, "kind = ? AND msg_id = ?", arrayOf(kind, id.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changed()
    }

    fun deleteSenderRule(address: String) {
        val db = writableDatabase
        db.delete("sender_rules", "address = ?", arrayOf(address))
        // Its messages go back to the rules and the model.
        val ids = ArrayList<Pair<String, Long>>()
        db.rawQuery(
            "SELECT kind, msg_id, address FROM message_class WHERE source = ?", arrayOf(SOURCE_SENDER)
        ).use { c ->
            while (c.moveToNext()) {
                if (normalizeAddress(c.getString(2)) == address) ids += c.getString(0) to c.getLong(1)
            }
        }
        val values = ContentValues().apply {
            put("source", SOURCE_RULE); put("confidence", 0f); put("needs_ai", 1)
        }
        ids.forEach { (kind, id) ->
            db.update("message_class", values, "kind = ? AND msg_id = ?", arrayOf(kind, id.toString()))
        }
        changed()
    }

    fun deleteForMessage(kind: MessageKind, msgId: Long) {
        writableDatabase.delete("message_class", "kind = ? AND msg_id = ?", arrayOf(kind.key, msgId.toString()))
        SearchIndex.remove(writableDatabase, kind, msgId)
        writableDatabase.delete("starred", "kind = ? AND msg_id = ?", arrayOf(kind.key, msgId.toString()))
        writableDatabase.delete("pinned_messages", "kind = ? AND msg_id = ?", arrayOf(kind.key, msgId.toString()))
        changed()
    }

    fun deleteForThread(threadId: Long) {
        writableDatabase.delete("message_class", "thread_id = ?", arrayOf(threadId.toString()))
        SearchIndex.removeThread(writableDatabase, threadId)
        writableDatabase.delete("starred", "thread_id = ?", arrayOf(threadId.toString()))
        writableDatabase.delete("pinned_messages", "thread_id = ?", arrayOf(threadId.toString()))
        changed()
    }

    /** Drops rows for messages no longer in the phone's store. */
    fun prune(kind: MessageKind, present: Set<Long>) {
        val gone = knownIds(kind) - present
        if (gone.isEmpty()) return
        batch {
            gone.forEach {
                writableDatabase.delete("message_class", "kind = ? AND msg_id = ?", arrayOf(kind.key, it.toString()))
                SearchIndex.remove(writableDatabase, kind, it)
            }
        }
    }
}

/**
 * One key per sender: India DLT headers lose their operator prefix and
 * type suffix ("VM-HDFCBK-S" and "AD-HDFCBK" are the same bank), other
 * sender IDs are kept whole, and numbers keep their last 9 digits.
 */
fun normalizeAddress(address: String): String {
    val a = address.trim().uppercase()
    if (a.any { it.isLetter() }) {
        val parts = a.split('-')
        return if (Regex("^[A-Z]{2}-[A-Z0-9]{3,9}(-[PSTG])?$").matches(a)) parts[1] else a
    }
    // The last 9 digits match a number with or without its country code or
    // trunk 0 in every numbering plan (+44 7700 900123 = 07700 900123).
    val digits = a.filter { it.isDigit() }
    return if (digits.length > 9) digits.takeLast(9) else digits
}
