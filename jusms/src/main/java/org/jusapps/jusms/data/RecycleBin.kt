package org.jusapps.jusms.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.provider.Telephony
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.jusapps.jusms.classify.Categorizer
import java.util.concurrent.TimeUnit

/**
 * Deleted text messages wait here for [keepDays] days, then go for good.
 * Android's message store has no bin, so a deleted SMS is copied here
 * first; restoring writes it back. Picture messages (MMS) can't be put back
 * that way: they're deleted at once, as before. Automatic code clean-up
 * doesn't use the bin (removing them is the point).
 */
class RecycleBin private constructor(private val context: Context) :
    SQLiteOpenHelper(context, "bin.db", null, 1) {

    companion object {
        private const val PREFS = "recycle_bin"
        private const val WORK = "recycle_bin_purge"
        val CHOICES = listOf(0, 7, 30, 60)
        private const val DAY = 24 * 3600 * 1000L

        @Volatile private var instance: RecycleBin? = null
        fun get(context: Context): RecycleBin =
            instance ?: synchronized(this) { instance ?: RecycleBin(context.applicationContext).also { instance = it } }

        /** Days a deleted message is kept; 0: no bin, deleting is immediate. */
        fun keepDays(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("days", 30)
        fun setKeepDays(context: Context, days: Int) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("days", days).apply()
            get(context).purge()
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE bin (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                address TEXT NOT NULL, body TEXT NOT NULL, date INTEGER NOT NULL, date_sent INTEGER NOT NULL,
                type INTEGER NOT NULL, read INTEGER NOT NULL, status INTEGER NOT NULL,
                category TEXT, deleted_at INTEGER NOT NULL)"""
        )
        db.execSQL("CREATE INDEX bin_deleted ON bin(deleted_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    data class Item(
        val id: Long, val address: String, val body: String, val date: Long, val outgoing: Boolean,
        val category: String?, val deletedAt: Long,
    )

    /** Moves these SMS to the bin (or deletes them, with no bin). Returns how many went. */
    fun moveSms(ids: Collection<Long>): Int {
        if (ids.isEmpty()) return 0
        val store = CategoryStore.get(context)
        val repo = SmsRepository(context)
        var moved = 0
        val keep = keepDays(context) > 0
        ids.chunked(200).forEach { chunk ->
            if (keep) copy("${Telephony.Sms._ID} IN (${chunk.joinToString(",")})", null)
            chunk.forEach { id -> if (repo.deleteMessage(MessageKind.SMS, id)) { store.deleteForMessage(MessageKind.SMS, id); moved++ } }
        }
        if (keep) schedulePurge()
        return moved
    }

    /** Moves a whole conversation: its SMS to the bin, then the thread (and any MMS) away. */
    fun moveThread(threadId: Long): Boolean {
        if (keepDays(context) > 0) {
            copy("${Telephony.Sms.THREAD_ID} = ?", arrayOf(threadId.toString()))
            schedulePurge()
        }
        return SmsRepository(context).deleteThread(threadId)
    }

    // Copies SMS rows (as selected) into the bin, with their category.
    private fun copy(selection: String, args: Array<String>?) {
        val projection = arrayOf(
            Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.DATE_SENT,
            Telephony.Sms.TYPE, Telephony.Sms.READ, Telephony.Sms.STATUS,
        )
        val rows = context.contentResolver.query(Telephony.Sms.CONTENT_URI, projection, selection, args, null)?.use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0) to ContentValues().apply {
                put("address", c.getString(1).orEmpty()); put("body", c.getString(2).orEmpty())
                put("date", c.getLong(3)); put("date_sent", c.getLong(4)); put("type", c.getInt(5))
                put("read", c.getInt(6)); put("status", c.getInt(7))
            }) }
        }.orEmpty()
        if (rows.isEmpty()) return
        val cats = CategoryStore.get(context).categoriesFor(rows.map { MessageKind.SMS to it.first })
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.beginTransaction()
        try {
            rows.forEach { (id, v) ->
                v.put("category", cats[MessageKind.SMS to id]); v.put("deleted_at", now)
                db.insert("bin", null, v)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun items(): List<Item> = readableDatabase.rawQuery(
        "SELECT id, address, body, date, type, category, deleted_at FROM bin ORDER BY deleted_at DESC, date DESC", null
    ).use { c ->
        buildList { while (c.moveToNext()) add(Item(
            c.getLong(0), c.getString(1), c.getString(2), c.getLong(3),
            c.getInt(4) != Telephony.Sms.MESSAGE_TYPE_INBOX, c.getString(5), c.getLong(6),
        )) }
    }

    /** Every row as it's stored, for backups. */
    fun rows(): List<Map<String, Any?>> = readableDatabase.rawQuery(
        "SELECT address, body, date, date_sent, type, read, status, category, deleted_at FROM bin", null
    ).use { c ->
        buildList { while (c.moveToNext()) add(mapOf(
            "address" to c.getString(0), "body" to c.getString(1), "date" to c.getLong(2), "date_sent" to c.getLong(3),
            "type" to c.getLong(4), "read" to c.getLong(5), "status" to c.getLong(6), "category" to c.getString(7), "deleted_at" to c.getLong(8),
        )) }
    }

    /** A row from a backup, unless it's already here (same sender, text and time). */
    fun restoreRow(o: Map<String, Any?>) {
        val address = o["address"] as? String ?: return
        val body = o["body"] as? String ?: return
        val date = o["date"] as? Long ?: return
        val there = readableDatabase.rawQuery("SELECT 1 FROM bin WHERE address = ? AND body = ? AND date = ?", arrayOf(address, body, date.toString()))
            .use { it.moveToFirst() }
        if (there) return
        writableDatabase.insert("bin", null, ContentValues().apply {
            put("address", address); put("body", body); put("date", date)
            put("date_sent", o["date_sent"] as? Long ?: 0L); put("type", (o["type"] as? Long ?: 1L).toInt())
            put("read", (o["read"] as? Long ?: 1L).toInt()); put("status", (o["status"] as? Long ?: -1L).toInt())
            put("category", o["category"] as? String); put("deleted_at", o["deleted_at"] as? Long ?: System.currentTimeMillis())
        })
    }

    fun count(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM bin", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /**
     * Puts messages back where they were (needs the default SMS app). Their
     * category comes back as the rules see it. Returns how many.
     */
    fun restore(ids: Collection<Long>): Int {
        if (ids.isEmpty()) return 0
        val db = writableDatabase
        var restored = 0
        ids.chunked(200).forEach { chunk ->
            val where = "id IN (${chunk.joinToString(",")})"
            val values = db.rawQuery("SELECT address, body, date, date_sent, type, read, status FROM bin WHERE $where", null).use { c ->
                buildList { while (c.moveToNext()) add(ContentValues().apply {
                    put(Telephony.Sms.ADDRESS, c.getString(0)); put(Telephony.Sms.BODY, c.getString(1))
                    put(Telephony.Sms.DATE, c.getLong(2)); if (c.getLong(3) > 0) put(Telephony.Sms.DATE_SENT, c.getLong(3))
                    put(Telephony.Sms.TYPE, c.getInt(4)); put(Telephony.Sms.READ, c.getInt(5)); put(Telephony.Sms.SEEN, 1)
                    put(Telephony.Sms.STATUS, c.getInt(6))
                }) }
            }
            val n = context.contentResolver.bulkInsert(Telephony.Sms.CONTENT_URI, values.toTypedArray())
            // Only once they're safely back.
            if (n == values.size) db.delete("bin", where, null)
            restored += n
        }
        if (restored > 0) Categorizer.syncAll(context)
        return restored
    }

    fun deleteForever(ids: Collection<Long>) {
        ids.chunked(500).forEach { writableDatabase.delete("bin", "id IN (${it.joinToString(",")})", null) }
    }

    fun empty() { writableDatabase.delete("bin", null, null) }

    /** Deletes for good what's been in the bin longer than the user chose (everything, with the bin off). */
    fun purge(now: Long = System.currentTimeMillis()): Int {
        val days = keepDays(context)
        val gone = if (days <= 0) writableDatabase.delete("bin", null, null)
        else writableDatabase.delete("bin", "deleted_at < ?", arrayOf((now - days * DAY).toString()))
        if (count() == 0) WorkManager.getInstance(context).cancelUniqueWork(WORK)
        return gone
    }

    // A daily check while anything is in the bin; it stops itself once it's empty.
    private fun schedulePurge() {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<RecycleBinWorker>(1, TimeUnit.DAYS).build(),
        )
    }
}

class RecycleBinWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        RecycleBin.get(applicationContext).purge()
        return Result.success()
    }
}
