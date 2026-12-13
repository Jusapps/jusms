package org.jusapps.jusms.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.Telephony
import android.util.Log

/**
 * Reads and writes the phone's own message store (the Telephony provider).
 * Threads come from the provider, so conversations stay exactly as every
 * other SMS app sees them; this app only adds categories on top, in its own
 * database (CategoryStore).
 */
class SmsRepository(private val context: Context) {
    private val resolver get() = context.contentResolver

    companion object {
        private const val TAG = "SmsRepository"
        val CONVERSATIONS_URI: Uri = Telephony.Threads.CONTENT_URI.buildUpon()
            .appendQueryParameter("simple", "true").build()
        private val CANONICAL_URI: Uri = Uri.parse("content://mms-sms/canonical-addresses")
        private const val MMS_ADDR_FROM = 137
        private const val MMS_ADDR_TO = 151
    }

    private fun Cursor.str(col: String): String? =
        getColumnIndex(col).takeIf { it >= 0 }?.let { getString(it) }

    private fun Cursor.long(col: String): Long =
        getColumnIndex(col).takeIf { it >= 0 }?.let { getLong(it) } ?: 0L

    private fun Cursor.int(col: String): Int =
        getColumnIndex(col).takeIf { it >= 0 }?.let { getInt(it) } ?: 0

    // ---- Threads ----

    private fun canonicalAddresses(): Map<Long, String> {
        val map = HashMap<Long, String>()
        runCatching {
            resolver.query(CANONICAL_URI, arrayOf("_id", "address"), null, null, null)?.use { c ->
                while (c.moveToNext()) map[c.getLong(0)] = c.getString(1) ?: ""
            }
        }.onFailure { Log.w(TAG, "canonical addresses: $it") }
        return map
    }

    fun conversations(): List<Conversation> {
        val canon = canonicalAddresses()
        val out = ArrayList<Conversation>()
        val projection = arrayOf(
            Telephony.Threads._ID, Telephony.Threads.DATE, Telephony.Threads.MESSAGE_COUNT,
            Telephony.Threads.RECIPIENT_IDS, Telephony.Threads.SNIPPET, Telephony.Threads.READ,
        )
        runCatching {
            resolver.query(CONVERSATIONS_URI, projection, null, null, "date DESC")?.use { c ->
                while (c.moveToNext()) {
                    val count = c.int(Telephony.Threads.MESSAGE_COUNT)
                    if (count == 0) continue
                    val ids = c.str(Telephony.Threads.RECIPIENT_IDS).orEmpty()
                        .split(' ').mapNotNull { it.trim().toLongOrNull() }
                    val addresses = ids.mapNotNull { canon[it] }.filter { it.isNotBlank() }
                    out += Conversation(
                        threadId = c.long(Telephony.Threads._ID),
                        addresses = addresses,
                        title = titleFor(addresses),
                        snippet = c.str(Telephony.Threads.SNIPPET).orEmpty(),
                        date = c.long(Telephony.Threads.DATE),
                        unread = c.int(Telephony.Threads.READ) == 0,
                        messageCount = count,
                    )
                }
            }
        }.onFailure { Log.w(TAG, "conversations: $it") }
        return out
    }

    fun conversation(threadId: Long): Conversation? =
        conversations().firstOrNull { it.threadId == threadId }

    fun titleFor(addresses: List<String>): String = when {
        addresses.isEmpty() -> "Unknown"
        else -> addresses.joinToString(", ") { Contacts.name(context, it) ?: it }
    }

    fun threadIdFor(address: String): Long =
        Telephony.Threads.getOrCreateThreadId(context, address)

    fun threadIdFor(addresses: Set<String>): Long =
        Telephony.Threads.getOrCreateThreadId(context, addresses)

    // ---- Messages ----

    fun messages(threadId: Long): List<Message> = messages(listOf(threadId))

    /** Every message of [threadIds] (a merged sender group can have dozens), in time order: one query per kind. */
    fun messages(threadIds: Collection<Long>): List<Message> {
        if (threadIds.isEmpty()) return emptyList()
        val out = ArrayList<Message>()
        threadIds.chunked(500).forEach { chunk ->
            val inList = "IN (${chunk.joinToString(",")})"
            out += smsWhere("${Telephony.Sms.THREAD_ID} $inList", null)
            out += mmsWhere("${Telephony.Mms.THREAD_ID} $inList")
        }
        out.sortBy { it.date }
        return out
    }

    fun sms(id: Long): Message? =
        smsWhere("${Telephony.Sms._ID} = ?", arrayOf(id.toString())).firstOrNull()

    /** The SMS with these ids that still exist, by id. */
    fun smsByIds(ids: Collection<Long>): Map<Long, Message> =
        ids.chunked(500).flatMap { chunk -> smsWhere("${Telephony.Sms._ID} IN (${chunk.joinToString(",")})", null) }
            .associateBy { it.id }

    private fun smsWhere(selection: String?, args: Array<String>?, sort: String? = null): List<Message> =
        smsWhereOrNull(selection, args, sort).orEmpty()

    /** Null when the texts can't be read (no permission, provider gone): not the same as none. */
    private fun smsWhereOrNull(selection: String?, args: Array<String>?, sort: String? = null): List<Message>? {
        val out = ArrayList<Message>()
        val projection = arrayOf(
            Telephony.Sms._ID, Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY,
            Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.READ, Telephony.Sms.STATUS,
            Telephony.Sms.SUBSCRIPTION_ID,
        )
        val ok = runCatching {
            resolver.query(Telephony.Sms.CONTENT_URI, projection, selection, args, sort)?.use { c ->
                while (c.moveToNext()) out += c.toSms()
            } ?: error("no cursor")
        }.onFailure { Log.w(TAG, "sms query: $it") }.isSuccess
        return if (ok) out else null
    }

    /** Every SIM id any SMS came in on or went out from. */
    fun subIdsInUse(): Set<Int> = runCatching {
        resolver.query(Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms.SUBSCRIPTION_ID), null, null, null)?.use { c ->
            buildSet { while (c.moveToNext()) c.getInt(0).takeIf { it >= 0 }?.let { add(it) } }
        }
    }.getOrNull().orEmpty()

    private fun Cursor.toSms(): Message {
        val type = int(Telephony.Sms.TYPE)
        val status = int(Telephony.Sms.STATUS)
        val outgoing = type != Telephony.Sms.MESSAGE_TYPE_INBOX
        val state = when (type) {
            Telephony.Sms.MESSAGE_TYPE_INBOX -> DeliveryState.RECEIVED
            Telephony.Sms.MESSAGE_TYPE_FAILED -> DeliveryState.FAILED
            Telephony.Sms.MESSAGE_TYPE_OUTBOX, Telephony.Sms.MESSAGE_TYPE_QUEUED -> DeliveryState.SENDING
            else -> if (status == Telephony.Sms.STATUS_COMPLETE) DeliveryState.DELIVERED
            else if (status == Telephony.Sms.STATUS_FAILED) DeliveryState.FAILED
            else DeliveryState.SENT
        }
        return Message(
            kind = MessageKind.SMS,
            id = long(Telephony.Sms._ID),
            threadId = long(Telephony.Sms.THREAD_ID),
            address = str(Telephony.Sms.ADDRESS).orEmpty(),
            body = str(Telephony.Sms.BODY).orEmpty(),
            date = long(Telephony.Sms.DATE),
            outgoing = outgoing,
            state = state,
            read = int(Telephony.Sms.READ) != 0,
            subId = runCatching { int(Telephony.Sms.SUBSCRIPTION_ID) }.getOrDefault(-1),
        )
    }

    private fun mmsWhere(selection: String): List<Message> {
        val out = ArrayList<Message>()
        runCatching {
            resolver.query(
                Telephony.Mms.CONTENT_URI,
                arrayOf(Telephony.Mms._ID, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX, Telephony.Mms.READ, Telephony.Mms.THREAD_ID),
                selection, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.long(Telephony.Mms._ID)
                    val box = c.int(Telephony.Mms.MESSAGE_BOX)
                    val outgoing = box != Telephony.Mms.MESSAGE_BOX_INBOX
                    val (text, images) = mmsParts(id)
                    out += Message(
                        kind = MessageKind.MMS,
                        id = id,
                        threadId = c.long(Telephony.Mms.THREAD_ID),
                        address = mmsAddress(id, outgoing),
                        body = text,
                        date = c.long(Telephony.Mms.DATE) * 1000,
                        outgoing = outgoing,
                        state = when (box) {
                            Telephony.Mms.MESSAGE_BOX_INBOX -> DeliveryState.RECEIVED
                            Telephony.Mms.MESSAGE_BOX_OUTBOX -> DeliveryState.SENDING
                            Telephony.Mms.MESSAGE_BOX_FAILED -> DeliveryState.FAILED
                            else -> DeliveryState.SENT
                        },
                        read = c.int(Telephony.Mms.READ) != 0,
                        images = images,
                    )
                }
            }
        }.onFailure { Log.w(TAG, "mms query: $it") }
        return out
    }

    /** The MMS's text and image parts. */
    fun mmsParts(mmsId: Long): Pair<String, List<Uri>> {
        val text = StringBuilder()
        val images = ArrayList<Uri>()
        runCatching {
            resolver.query(
                Uri.parse("content://mms/part"), arrayOf("_id", "ct", "text"),
                "mid = ?", arrayOf(mmsId.toString()), null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val partId = c.getLong(0)
                    val type = c.getString(1).orEmpty()
                    when {
                        type == "text/plain" -> {
                            if (text.isNotEmpty()) text.append('\n')
                            text.append(c.getString(2).orEmpty())
                        }
                        type.startsWith("image/") -> images += Uri.parse("content://mms/part/$partId")
                    }
                }
            }
        }
        return text.toString() to images
    }

    private fun mmsAddress(mmsId: Long, outgoing: Boolean): String {
        val wanted = if (outgoing) MMS_ADDR_TO else MMS_ADDR_FROM
        return runCatching {
            resolver.query(
                Uri.parse("content://mms/$mmsId/addr"), arrayOf("address", "type"),
                "type = ?", arrayOf(wanted.toString()), null,
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull().orEmpty()
    }

    /** Every SMS id with what categorising it needs, newest first. */
    /**
     * Every SMS, or null when they can't be read. Sync must tell the two
     * apart: an empty answer from a failed read would look like every
     * message deleted, and their categories would be dropped.
     */
    fun allSmsForSync(): List<Message>? =
        if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_SMS) != android.content.pm.PackageManager.PERMISSION_GRANTED) null
        else smsWhereOrNull(null, null, "${Telephony.Sms.DATE} DESC")

    /** Every MMS (id, thread, date, box), newest first, without parts. */
    fun allMmsHeaders(): List<Triple<Long, Long, Pair<Long, Boolean>>> {
        val out = ArrayList<Triple<Long, Long, Pair<Long, Boolean>>>()
        runCatching {
            resolver.query(
                Telephony.Mms.CONTENT_URI,
                arrayOf(Telephony.Mms._ID, Telephony.Mms.THREAD_ID, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX),
                null, null, "${Telephony.Mms.DATE} DESC",
            )?.use { c ->
                while (c.moveToNext()) {
                    out += Triple(
                        c.getLong(0), c.getLong(1),
                        (c.getLong(2) * 1000) to (c.getInt(3) != Telephony.Mms.MESSAGE_BOX_INBOX),
                    )
                }
            }
        }
        return out
    }

    fun mmsAddressPublic(mmsId: Long, outgoing: Boolean) = mmsAddress(mmsId, outgoing)

    /**
     * Unread received messages per thread, counted from the messages themselves:
     * a thread's own read flag can be stale (left unread with nothing unread in it).
     */
    fun unreadByThread(): Map<Long, Int> {
        val out = HashMap<Long, Int>()
        runCatching {
            resolver.query(
                Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms.THREAD_ID),
                "${Telephony.Sms.READ} = 0 AND ${Telephony.Sms.TYPE} = ${Telephony.Sms.MESSAGE_TYPE_INBOX}", null, null,
            )?.use { c -> while (c.moveToNext()) out.merge(c.getLong(0), 1, Int::plus) }
            resolver.query(
                Telephony.Mms.CONTENT_URI, arrayOf(Telephony.Mms.THREAD_ID),
                "${Telephony.Mms.READ} = 0 AND ${Telephony.Mms.MESSAGE_BOX} = ${Telephony.Mms.MESSAGE_BOX_INBOX}", null, null,
            )?.use { c -> while (c.moveToNext()) out.merge(c.getLong(0), 1, Int::plus) }
        }.onFailure { Log.w(TAG, "unread: $it") }
        return out
    }

    /** Every unread received message (SMS and picture messages), newest first. */
    fun unreadMessages(limit: Int): List<Message> {
        val sms = smsWhere(
            "${Telephony.Sms.READ} = 0 AND ${Telephony.Sms.TYPE} = ?",
            arrayOf(Telephony.Sms.MESSAGE_TYPE_INBOX.toString()),
            "${Telephony.Sms.DATE} DESC",
        ).take(limit)
        val mms = ArrayList<Message>()
        runCatching {
            resolver.query(
                Telephony.Mms.CONTENT_URI, arrayOf(Telephony.Mms._ID, Telephony.Mms.THREAD_ID, Telephony.Mms.DATE),
                "${Telephony.Mms.READ} = 0 AND ${Telephony.Mms.MESSAGE_BOX} = ${Telephony.Mms.MESSAGE_BOX_INBOX}", null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    mms += Message(
                        kind = MessageKind.MMS, id = id, threadId = c.getLong(1), address = mmsAddress(id, false),
                        body = mmsParts(id).first.ifBlank { "Picture message" }, date = c.getLong(2) * 1000,
                        outgoing = false, state = DeliveryState.RECEIVED, read = false,
                    )
                }
            }
        }
        return (sms + mms).sortedByDescending { it.date }.take(limit)
    }

    /** Threads you've sent a text in. */
    fun sentThreadIds(): Set<Long> = runCatching {
        resolver.query(
            Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms.THREAD_ID),
            "${Telephony.Sms.TYPE} = ${Telephony.Sms.MESSAGE_TYPE_SENT}", null, null,
        )?.use { c -> buildSet { while (c.moveToNext()) add(c.getLong(0)) } }
    }.getOrNull().orEmpty()

    /** Sent texts, newest first. */
    fun sentMessages(): List<Message> = smsWhere(
        "${Telephony.Sms.TYPE} = ?", arrayOf(Telephony.Sms.MESSAGE_TYPE_SENT.toString()), "${Telephony.Sms.DATE} DESC",
    )

    /** Marks one received message read. */
    fun markMessageRead(kind: MessageKind, id: Long) {
        runCatching {
            if (kind == MessageKind.SMS) resolver.update(
                Telephony.Sms.CONTENT_URI, ContentValues().apply { put(Telephony.Sms.READ, 1); put(Telephony.Sms.SEEN, 1) },
                "${Telephony.Sms._ID} = ?", arrayOf(id.toString()),
            ) else resolver.update(
                Telephony.Mms.CONTENT_URI, ContentValues().apply { put(Telephony.Mms.READ, 1); put(Telephony.Mms.SEEN, 1) },
                "${Telephony.Mms._ID} = ?", arrayOf(id.toString()),
            )
        }.onFailure { Log.w(TAG, "mark read: $it") }
    }

    /** Unread received messages in a thread, oldest first (for notifications). */
    fun unreadInThread(threadId: Long, limit: Int = 6): List<Message> =
        smsWhere(
            "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0 AND ${Telephony.Sms.TYPE} = ?",
            arrayOf(threadId.toString(), Telephony.Sms.MESSAGE_TYPE_INBOX.toString()),
            "${Telephony.Sms.DATE} DESC",
        ).take(limit).reversed()

    // ---- Writes (allowed only while this is the default SMS app) ----

    /** Files a received SMS in the inbox; the provider picks its thread. */
    fun insertIncoming(address: String, body: String, sentAt: Long, subId: Int): Uri? {
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, address)
            put(Telephony.Sms.BODY, body)
            put(Telephony.Sms.DATE, System.currentTimeMillis())
            put(Telephony.Sms.DATE_SENT, sentAt)
            put(Telephony.Sms.READ, 0)
            put(Telephony.Sms.SEEN, 0)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
            if (subId >= 0) put(Telephony.Sms.SUBSCRIPTION_ID, subId)
        }
        return runCatching { resolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values) }
            .onFailure { Log.e(TAG, "insert incoming: $it") }.getOrNull()
    }

    /** Files an outgoing SMS in the outbox of [threadId] before it's sent. */
    fun insertOutgoing(threadId: Long, address: String, body: String, subId: Int): Uri? {
        val values = ContentValues().apply {
            put(Telephony.Sms.THREAD_ID, threadId)
            put(Telephony.Sms.ADDRESS, address)
            put(Telephony.Sms.BODY, body)
            put(Telephony.Sms.DATE, System.currentTimeMillis())
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_OUTBOX)
            put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_PENDING)
            if (subId >= 0) put(Telephony.Sms.SUBSCRIPTION_ID, subId)
        }
        return runCatching { resolver.insert(Telephony.Sms.Outbox.CONTENT_URI, values) }
            .onFailure { Log.e(TAG, "insert outgoing: $it") }.getOrNull()
    }

    fun smsType(uri: Uri): Int? = runCatching {
        resolver.query(uri, arrayOf(Telephony.Sms.TYPE), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getInt(0) else null }
    }.getOrNull()

    fun setSmsType(uri: Uri, type: Int) {
        runCatching {
            resolver.update(uri, ContentValues().apply { put(Telephony.Sms.TYPE, type) }, null, null)
        }
    }

    fun setSmsStatus(uri: Uri, status: Int) {
        runCatching {
            resolver.update(uri, ContentValues().apply { put(Telephony.Sms.STATUS, status) }, null, null)
        }
    }

    fun markThreadRead(threadId: Long) {
        val values = ContentValues().apply {
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
        }
        runCatching {
            val sms = resolver.update(
                Telephony.Sms.CONTENT_URI, values,
                "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0",
                arrayOf(threadId.toString()),
            )
            val mms = resolver.update(
                Telephony.Mms.CONTENT_URI,
                ContentValues().apply { put(Telephony.Mms.READ, 1); put(Telephony.Mms.SEEN, 1) },
                "${Telephony.Mms.THREAD_ID} = ? AND ${Telephony.Mms.READ} = 0",
                arrayOf(threadId.toString()),
            )
            // Nothing was unread, yet the thread may still be flagged unread (a stale
            // flag). Writing the newest text's read flag makes Android recount it.
            if (sms == 0 && mms == 0) {
                resolver.query(
                    Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms._ID),
                    "${Telephony.Sms.THREAD_ID} = ?", arrayOf(threadId.toString()), "${Telephony.Sms.DATE} DESC",
                )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }?.let { newest ->
                    resolver.update(Telephony.Sms.CONTENT_URI, values, "${Telephony.Sms._ID} = ?", arrayOf(newest.toString()))
                }
            }
        }.onFailure { Log.w(TAG, "mark read: $it") }
    }

    fun deleteThread(threadId: Long): Boolean = runCatching {
        resolver.delete(
            Uri.withAppendedPath(Telephony.Threads.CONTENT_URI, threadId.toString()), null, null
        ) > 0
    }.getOrDefault(false)

    fun deleteMessage(kind: MessageKind, id: Long): Boolean = runCatching {
        val base = if (kind == MessageKind.MMS) Telephony.Mms.CONTENT_URI else Telephony.Sms.CONTENT_URI
        resolver.delete(Uri.withAppendedPath(base, id.toString()), null, null) > 0
    }.getOrDefault(false)
}
