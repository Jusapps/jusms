package org.jusapps.jusms.backup

import android.content.ContentValues
import android.content.Context
import android.provider.Telephony
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import org.jusapps.jusms.classify.Categorizer
import org.jusapps.jusms.classify.ClassifyWorker
import org.jusapps.jusms.data.CategoryStore
import org.jusapps.jusms.finance.Reminders
import org.jusapps.jusms.data.RecycleBin
import org.jusapps.jusms.data.MessageKind
import org.jusapps.jusms.data.SmsRepository
import org.jusapps.jusms.data.normalizeAddress
import org.jusapps.jusms.sms.Scheduler
import org.jusapps.jusms.sms.isDefaultSmsApp
import java.io.InputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.security.MessageDigest
import javax.crypto.SecretKey

/**
 * What a backup holds, and putting it back.
 *
 * In: every SMS (with the user's own category and star), and the app's own
 * data that can't be worked out again: sender groups and rules, blocked
 * numbers, custom categories, corrections, pinned and archived chats,
 * scheduled messages, and settings. Not in: MMS pictures, the model (its
 * own download), anything tied to this phone (SIM ids, thread ids: matched
 * again by number on restore), and categories the app worked out (sorted
 * again after a restore).
 *
 * Restoring merges: messages already on the phone are skipped, so
 * restoring twice changes nothing.
 */
object Backup {
    private const val FORMAT = 1

    /** Settings files that travel; the rest are this phone's own (models, SIMs, internal state). */
    private val PREFS = listOf("appearance", "conversation", "swipe", "ui", "notification_actions", "power", "otp_cleanup", "reminders", "ai", "updates")

    data class Written(val messages: Int)
    data class Restored(val added: Int, val alreadyThere: Int, val skippedMessages: Boolean)

    private class Sms(
        val id: Long, val threadId: Long, val address: String, val body: String, val date: Long,
        val dateSent: Long, val type: Int, val read: Boolean, val status: Int, val subId: Int,
    ) {
        val key get() = key(address, body, date, type)
    }

    private fun key(address: String, body: String, date: Long, type: Int) =
        "$date|$type|${normalizeAddress(address)}|${body.hashCode()}"

    // In-flight messages (outbox, queued) aren't backed up: they belong to this phone's radio.
    private val KEPT_TYPES = setOf(
        Telephony.Sms.MESSAGE_TYPE_INBOX, Telephony.Sms.MESSAGE_TYPE_SENT,
        Telephony.Sms.MESSAGE_TYPE_DRAFT, Telephony.Sms.MESSAGE_TYPE_FAILED,
    )

    private fun allSms(context: Context): List<Sms> {
        val projection = arrayOf(
            Telephony.Sms._ID, Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE,
            Telephony.Sms.DATE_SENT, Telephony.Sms.TYPE, Telephony.Sms.READ, Telephony.Sms.STATUS, Telephony.Sms.SUBSCRIPTION_ID,
        )
        return context.contentResolver.query(Telephony.Sms.CONTENT_URI, projection, null, null, "${Telephony.Sms.DATE} ASC")?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val type = c.getInt(6)
                    if (type !in KEPT_TYPES) continue
                    add(Sms(
                        c.getLong(0), c.getLong(1), c.getString(2).orEmpty(), c.getString(3).orEmpty(), c.getLong(4),
                        c.getLong(5), type, c.getInt(7) == 1, c.getInt(8), c.getInt(9),
                    ))
                }
            }
        }.orEmpty()
    }

    // ---- Writing ----

    /** Writes an encrypted backup to [out] (closed afterwards). */
    fun write(context: Context, out: OutputStream, key: SecretKey, salt: ByteArray, rounds: Int): Written {
        val store = CategoryStore.get(context)
        val sms = allSms(context)
        val userCats = store.userCategories()
        val starred = store.starredKeys()
        val pinned = store.pinnedMessages()
        // The model's verdicts travel too, so it needn't read every message again.
        val byModel = store.categoriesBySource(MessageKind.SMS, CategoryStore.SOURCE_AI)
        BackupCrypto.write(out, key, salt, rounds) { plain ->
            val w = JsonWriter(OutputStreamWriter(plain, Charsets.UTF_8))
            w.beginObject()
            w.name("format").value(FORMAT.toLong())
            w.name("created").value(System.currentTimeMillis())
            w.name("sms").beginArray()
            for (m in sms) {
                w.beginObject()
                w.name("a").value(m.address).name("b").value(m.body).name("d").value(m.date)
                if (m.dateSent > 0) w.name("ds").value(m.dateSent)
                w.name("t").value(m.type.toLong())
                if (m.read) w.name("r").value(1)
                if (m.status != Telephony.Sms.STATUS_NONE) w.name("st").value(m.status.toLong())
                userCats[MessageKind.SMS to m.id]?.let { w.name("c").value(it) }
                byModel[m.id]?.let { w.name("ai").value(it) }
                if ("${MessageKind.SMS.key}:${m.id}" in starred) w.name("s").value(1)
                if ("${MessageKind.SMS.key}:${m.id}" in pinned) w.name("p").value(1)
                w.endObject()
            }
            w.endArray()
            writeAppData(context, w)
            writeMoneyAndBin(context, w, sms)
            w.endObject()
            w.flush()
        }
        return Written(sms.size)
    }

    /**
     * Due and Money (reminders, bills marked paid or not a bill, merchant
     * categories, entries left out of Money) and the recycle bin. A message
     * is named by its content key, as the phone's ids differ elsewhere.
     */
    private fun writeMoneyAndBin(context: Context, w: JsonWriter, sms: List<Sms>) {
        val store = CategoryStore.get(context)
        val byId = sms.associateBy { "${MessageKind.SMS.key}:${it.id}" }
        w.name("reminders").beginArray()
        store.reminders(includeDone = true).forEach { rem ->
            w.beginObject().name("title").value(rem.title).name("at").value(rem.at).name("done").value(rem.done)
            rem.msgKey?.let { k -> byId[k]?.let { w.name("k").value(it.key).name("address").value(it.address) } }
            rem.dueId?.let { w.name("due").value(it) }
            w.endObject()
        }
        w.endArray()
        w.name("due_state").beginArray()
        store.dueStates().forEach { (id, state) -> w.beginObject().name("id").value(id).name("state").value(state).endObject() }
        w.endArray()
        w.name("merchant_category").beginArray()
        store.merchantCategories().forEach { (m, c) -> w.beginObject().name("merchant").value(m).name("category").value(c).endObject() }
        w.endArray()
        w.name("ledger_excluded").beginArray()
        store.excludedFromLedger().forEach { k -> byId[k]?.let { w.value(it.key) } }
        w.endArray()
        w.name("bin").beginArray()
        RecycleBin.get(context).rows().forEach { row ->
            w.beginObject()
            row.forEach { (k, v) -> when (v) { is String -> w.name(k).value(v); is Long -> w.name(k).value(v); null -> Unit } }
            w.endObject()
        }
        w.endArray()
    }

    private fun writeAppData(context: Context, w: JsonWriter) {
        val store = CategoryStore.get(context)
        w.name("categories").beginArray()
        store.categories().forEach { c ->
            w.beginObject().name("name").value(c.name).name("description").value(c.description)
                .name("builtin").value(c.builtin).name("notify").value(c.notify)
            c.color?.let { w.name("color").value(it.toLong()) }
            w.name("label").value(c.showLabel).name("border").value(c.showBorder)
            w.endObject()
        }
        w.endArray()
        w.name("sender_rules").beginArray()
        store.senderRules().forEach { w.beginObject().name("address").value(it.address).name("category").value(it.category).endObject() }
        w.endArray()
        w.name("sender_groups").beginArray()
        store.senderGroups().forEach { (k, name) -> w.beginObject().name("key").value(k).name("name").value(name).endObject() }
        w.endArray()
        w.name("dismissed_groups").beginArray(); store.dismissedGroups().forEach { w.value(it) }; w.endArray()
        w.name("blocked").beginArray(); store.blocked().forEach { w.value(it) }; w.endArray()
        w.name("corrections").beginArray()
        store.corrections(30).forEach { (a, b, c) -> w.beginObject().name("address").value(a).name("body").value(b).name("category").value(c).endObject() }
        w.endArray()
        // Pinned and archived: by group name, or by the chat's numbers (thread ids are this phone's).
        val threads = SmsRepository(context).conversations().associateBy { it.threadId }
        w.name("flags").beginArray()
        store.convFlags().forEach { (key, f) ->
            val addresses = key.removePrefix("t:").toLongOrNull()?.takeIf { key.startsWith("t:") }?.let { threads[it]?.addresses }
            if (key.startsWith("t:") && addresses.isNullOrEmpty()) return@forEach
            w.beginObject()
            if (addresses != null) { w.name("addresses").beginArray(); addresses.forEach { w.value(it) }; w.endArray() }
            else w.name("key").value(key)
            w.name("pinned").value(f.pinned).name("archived_at").value(f.archivedAt).endObject()
        }
        w.endArray()
        w.name("scheduled").beginArray()
        store.scheduled().forEach { s ->
            w.beginObject().name("address").value(s.address).name("body").value(s.body).name("at").value(s.at).endObject()
        }
        w.endArray()
        w.name("prefs").beginObject()
        PREFS.forEach { file ->
            val all = context.getSharedPreferences(file, Context.MODE_PRIVATE).all
            if (all.isEmpty()) return@forEach
            w.name(file).beginObject()
            all.forEach { (k, v) ->
                when (v) {
                    is Boolean -> w.name(k).beginObject().name("b").value(v).endObject()
                    is Int -> w.name(k).beginObject().name("i").value(v.toLong()).endObject()
                    is Long -> w.name(k).beginObject().name("l").value(v).endObject()
                    is Float -> w.name(k).beginObject().name("f").value(v.toDouble()).endObject()
                    is String -> w.name(k).beginObject().name("s").value(v).endObject()
                    is Set<*> -> { w.name(k).beginObject().name("ss").beginArray(); v.forEach { w.value(it.toString()) }; w.endArray().endObject() }
                }
            }
            w.endObject()
        }
        w.endObject()
    }

    /**
     * Changes whenever anything a backup holds changes: no new automatic
     * backup is made while this stays the same.
     */
    fun fingerprint(context: Context): String {
        val md = MessageDigest.getInstance("SHA-256")
        val sms = allSms(context)
        md.update("${sms.size}|${sms.maxOfOrNull { it.id }}|${sms.maxOfOrNull { it.date }}|${sms.count { it.read }}".toByteArray())
        val store = CategoryStore.get(context)
        md.update(store.userCategories().entries.sortedBy { "${it.key}" }.joinToString().toByteArray())
        md.update(store.starredKeys().sorted().joinToString().toByteArray())
        md.update(store.pinnedMessages().keys.sorted().joinToString().toByteArray())
        val app = java.io.StringWriter()
        JsonWriter(app).apply { beginObject(); writeAppData(context, this); endObject(); flush() }
        md.update(app.toString().toByteArray())
        return md.digest().joinToString("") { "%02x".format(it) }.take(32)
    }

    // ---- Restoring ----

    /**
     * Restores the backup in [input] with [password]. Messages need this to
     * be the default SMS app; without it only the app's own data comes back
     * ([Restored.skippedMessages]). Throws [BackupCrypto.WrongPassword] or
     * [BackupCrypto.NotABackup] before changing anything.
     */
    @Synchronized
    fun restore(context: Context, input: InputStream, password: CharArray, progress: (String) -> Unit = {}): Restored {
        progress("Checking the password…")
        val header = BackupCrypto.readHeader(input)
        val key = BackupCrypto.deriveKey(password, header.salt, header.rounds)
        val plain = BackupCrypto.open(input, header, key)
        val canWrite = isDefaultSmsApp(context)
        val store = CategoryStore.get(context)
        val repo = SmsRepository(context)

        val existing = if (canWrite) allSms(context).associateBy { it.key }.toMutableMap() else mutableMapOf()
        val pendingValues = ArrayList<ContentValues>()
        val wantCategory = HashMap<String, String>()
        val wantStar = HashSet<String>()
        val wantPin = HashSet<String>()
        val wantAi = HashMap<String, String>()
        val wantExcluded = HashSet<String>()
        var remindersToApply: List<Map<String, Any?>> = emptyList()
        var added = 0
        var already = 0
        // Read during the pass, applied after the messages (their threads must exist).
        var flagsToApply: List<Map<String, Any?>> = emptyList()
        var scheduledToApply: List<Map<String, Any?>> = emptyList()

        fun flush() {
            if (pendingValues.isEmpty()) return
            added += context.contentResolver.bulkInsert(Telephony.Sms.CONTENT_URI, pendingValues.toTypedArray())
            pendingValues.clear()
            progress("Restored $added messages…")
        }

        val r = JsonReader(plain.reader(Charsets.UTF_8))
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "format" -> if (r.nextInt() > FORMAT) throw BackupCrypto.NotABackup("Made by a newer version of the app: update it to restore this backup")
                "sms" -> {
                    progress("Restoring messages…")
                    r.beginArray()
                    while (r.hasNext()) {
                        var a = ""; var b = ""; var d = 0L; var ds = 0L; var t = 1; var read = false; var st = Telephony.Sms.STATUS_NONE
                        var cat: String? = null; var star = false; var pin = false; var ai: String? = null
                        r.beginObject()
                        while (r.hasNext()) when (r.nextName()) {
                            "a" -> a = r.nextString(); "b" -> b = r.nextString(); "d" -> d = r.nextLong(); "ds" -> ds = r.nextLong()
                            "t" -> t = r.nextInt(); "r" -> read = r.nextInt() == 1; "st" -> st = r.nextInt()
                            "c" -> cat = r.nextString(); "s" -> star = r.nextInt() == 1; "p" -> pin = r.nextInt() == 1
                            "ai" -> ai = r.nextString()
                            else -> r.skipValue()
                        }
                        r.endObject()
                        if (!canWrite || a.isBlank()) continue
                        val k = key(a, b, d, t)
                        cat?.let { wantCategory[k] = it }
                        ai?.let { wantAi[k] = it }
                        if (star) wantStar += k
                        if (pin) wantPin += k
                        if (k in existing) { already++; continue }
                        existing[k] = Sms(-1, -1, a, b, d, ds, t, read, st, -1)
                        pendingValues += ContentValues().apply {
                            put(Telephony.Sms.ADDRESS, a); put(Telephony.Sms.BODY, b); put(Telephony.Sms.DATE, d)
                            if (ds > 0) put(Telephony.Sms.DATE_SENT, ds)
                            put(Telephony.Sms.TYPE, t); put(Telephony.Sms.READ, if (read) 1 else 0); put(Telephony.Sms.SEEN, 1)
                            put(Telephony.Sms.STATUS, st)
                        }
                        if (pendingValues.size >= 400) flush()
                    }
                    r.endArray()
                    flush()
                }
                "categories" -> readArray(r) { o ->
                    val name = o["name"] as? String ?: return@readArray
                    if (o["builtin"] != true) store.addCategory(name, o["description"] as? String ?: "")
                    store.updateCategory(name, description = o["description"] as? String, notify = o["notify"] as? Boolean)
                    (o["color"] as? Long)?.let { store.setCategoryColor(name, it.toInt()) }
                    store.setCategoryDisplay(name, label = o["label"] as? Boolean, border = o["border"] as? Boolean)
                }
                "sender_rules" -> readArray(r) { o -> store.setSenderRule(o["address"] as? String ?: return@readArray, o["category"] as? String ?: return@readArray) }
                "sender_groups" -> {
                    val byName = HashMap<String, MutableList<String>>()
                    readArray(r) { o -> byName.getOrPut(o["name"] as? String ?: return@readArray) { mutableListOf() } += o["key"] as? String ?: return@readArray }
                    byName.forEach { (name, keys) -> store.setGroup(name, keys) }
                }
                "dismissed_groups" -> { r.beginArray(); while (r.hasNext()) store.dismissGroup(r.nextString()); r.endArray() }
                "blocked" -> { r.beginArray(); while (r.hasNext()) store.block(r.nextString()); r.endArray() }
                "corrections" -> readArray(r) { o ->
                    store.restoreCorrection(o["address"] as? String ?: return@readArray, o["body"] as? String ?: return@readArray, o["category"] as? String ?: return@readArray)
                }
                "flags" -> {
                    val flags = mutableListOf<Map<String, Any?>>()
                    readArray(r) { flags += it }
                    // After the messages, so their threads exist.
                    flagsToApply = flags
                }
                "scheduled" -> {
                    val list = mutableListOf<Map<String, Any?>>()
                    readArray(r) { list += it }
                    scheduledToApply = list
                }
                "prefs" -> readPrefs(context, r)
                "reminders" -> { val list = mutableListOf<Map<String, Any?>>(); readArray(r) { list += it }; remindersToApply = list }
                "due_state" -> readArray(r) { o ->
                    val id = o["id"] as? String ?: return@readArray
                    if (store.dueStates()[id] == null) store.setDueState(id, o["state"] as? String ?: return@readArray)
                }
                "merchant_category" -> readArray(r) { o ->
                    val m = o["merchant"] as? String ?: return@readArray
                    if (store.merchantCategories()[m] == null) store.setMerchantCategory(m, o["category"] as? String ?: return@readArray)
                }
                "ledger_excluded" -> { r.beginArray(); while (r.hasNext()) wantExcluded += r.nextString(); r.endArray() }
                "bin" -> { val bin = RecycleBin.get(context); readArray(r) { bin.restoreRow(it) } }
                else -> r.skipValue()
            }
        }
        r.endObject()

        if (canWrite) {
            progress("Sorting messages…")
            Categorizer.syncAll(context)
            // The user's own categories and stars, onto the messages as they are now.
            if (wantCategory.isNotEmpty() || wantStar.isNotEmpty() || wantPin.isNotEmpty()) {
                allSms(context).forEach { m ->
                    wantCategory[m.key]?.let { store.restoreUserCategory(MessageKind.SMS, m.id, it) }
                    if (m.key in wantStar) store.setStarred(MessageKind.SMS, m.id, m.threadId, true)
                    if (m.key in wantPin) store.setMessagePinned(MessageKind.SMS, m.id, m.threadId, true)
                }
            }
            // The model's verdicts, entries left out of Money, and reminders, onto
            // the messages as they are on this phone.
            if (wantAi.isNotEmpty() || wantExcluded.isNotEmpty() || remindersToApply.isNotEmpty()) {
                val local = allSms(context).associateBy { it.key }
                store.batch {
                    wantAi.forEach { (k, c) -> local[k]?.let { store.restoreAiCategory(MessageKind.SMS, it.id, c) } }
                }
                wantExcluded.forEach { k -> local[k]?.let { store.setExcludedFromLedger("${MessageKind.SMS.key}:${it.id}", true) } }
                remindersToApply.forEach { o ->
                    val title = o["title"] as? String ?: return@forEach
                    val at = o["at"] as? Long ?: return@forEach
                    val done = o["done"] == true
                    val m = (o["k"] as? String)?.let { local[it] }
                    val thread = m?.threadId ?: (o["address"] as? String)?.let { repo.threadIdFor(it) } ?: 0L
                    val id = store.restoreReminder(m?.let { "${MessageKind.SMS.key}:${it.id}" }, thread, o["due"] as? String, title, at, done)
                    if (id != null && !done && at > System.currentTimeMillis()) Reminders.schedule(context, id, at)
                }
            }
            flagsToApply.forEach { f ->
                @Suppress("UNCHECKED_CAST")
                val key = (f["key"] as? String) ?: (f["addresses"] as? List<String>)?.takeIf { it.isNotEmpty() }?.let { "t:" + repo.threadIdFor(it.toSet()) }
                    ?: return@forEach
                if (f["pinned"] == true) store.setPinned(key, true)
                (f["archived_at"] as? Long)?.takeIf { it > 0 }?.let { store.setArchived(key, it) }
            }
            scheduledToApply.forEach { s ->
                val address = s["address"] as? String ?: return@forEach
                val body = s["body"] as? String ?: return@forEach
                val at = s["at"] as? Long ?: return@forEach
                val thread = repo.threadIdFor(address)
                if (store.scheduled().none { it.address == address && it.body == body && it.at == at }) {
                    if (at > System.currentTimeMillis()) Scheduler.schedule(context, address, thread, body, at, -1)
                    else store.addScheduled(address, thread, body, at, -1)
                }
            }
            ClassifyWorker.enqueue(context)
        }
        org.jusapps.jusms.finance.MoneyData.invalidate()
        org.jusapps.jusms.finance.Reminders.refresh(context)
        store.notifyChanged()
        return Restored(added, already, skippedMessages = !canWrite)
    }

    /** Reads an array of flat objects (strings, numbers, booleans, string arrays). */
    private fun readArray(r: JsonReader, each: (Map<String, Any?>) -> Unit) {
        r.beginArray()
        while (r.hasNext()) {
            val o = HashMap<String, Any?>()
            r.beginObject()
            while (r.hasNext()) {
                val name = r.nextName()
                o[name] = when (r.peek()) {
                    JsonToken.STRING -> r.nextString()
                    JsonToken.BOOLEAN -> r.nextBoolean()
                    JsonToken.NUMBER -> r.nextLong()
                    JsonToken.BEGIN_ARRAY -> buildList { r.beginArray(); while (r.hasNext()) add(r.nextString()); r.endArray() }
                    else -> { r.skipValue(); null }
                }
            }
            r.endObject()
            each(o)
        }
        r.endArray()
    }

    private fun readPrefs(context: Context, r: JsonReader) {
        r.beginObject()
        while (r.hasNext()) {
            val file = r.nextName()
            if (file !in PREFS) { r.skipValue(); continue }
            val edit = context.getSharedPreferences(file, Context.MODE_PRIVATE).edit()
            r.beginObject()
            while (r.hasNext()) {
                val k = r.nextName()
                r.beginObject()
                while (r.hasNext()) when (r.nextName()) {
                    "b" -> edit.putBoolean(k, r.nextBoolean())
                    "i" -> edit.putInt(k, r.nextInt())
                    "l" -> edit.putLong(k, r.nextLong())
                    "f" -> edit.putFloat(k, r.nextDouble().toFloat())
                    "s" -> edit.putString(k, r.nextString())
                    "ss" -> { val set = HashSet<String>(); r.beginArray(); while (r.hasNext()) set += r.nextString(); r.endArray(); edit.putStringSet(k, set) }
                    else -> r.skipValue()
                }
                r.endObject()
            }
            r.endObject()
            edit.apply()
        }
        r.endObject()
    }
}
