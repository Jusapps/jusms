package org.jusapps.jusms.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.util.Log

/**
 * Full-text index of every message body and sender, for search.
 *
 * An FTS4 table in the categories database. Each row's docid encodes the
 * message (SMS or MMS, and its id); the thread and date ride along unindexed
 * so results need no second lookup. The unicode61 tokenizer folds case and
 * accents in every script; for scripts written without spaces (Chinese,
 * Japanese, Thai) search falls back to substring matching.
 */
object SearchIndex {
    private const val TAG = "SearchIndex"

    data class Doc(val kind: MessageKind, val id: Long, val threadId: Long, val date: Long, val address: String, val body: String) {
        val key: String get() = "${kind.key}:$id"
    }

    fun docId(kind: MessageKind, id: Long): Long = id * 2 + if (kind == MessageKind.MMS) 1 else 0
    private fun kindOf(docId: Long) = if (docId % 2 == 1L) MessageKind.MMS else MessageKind.SMS

    fun createTables(db: SQLiteDatabase) {
        val columns = "body, sender, address, thread_id, date, notindexed=address, notindexed=thread_id, notindexed=date"
        try {
            db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS msg_fts USING fts4($columns, tokenize=unicode61 \"remove_diacritics=1\")")
        } catch (e: Exception) {
            // Older SQLite builds without unicode61: the simple tokenizer still works for Latin text.
            Log.w(TAG, "unicode61 unavailable, using simple: $e")
            db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS msg_fts USING fts4($columns)")
        }
        db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS msg_terms USING fts4aux(msg_fts)")
    }

    /** Adds or replaces one message. [sender] is what the sender is searchable by (address, contact name). */
    fun put(db: SQLiteDatabase, kind: MessageKind, id: Long, threadId: Long, date: Long, address: String, sender: String, body: String) {
        db.insertWithOnConflict("msg_fts", null, ContentValues().apply {
            put("docid", docId(kind, id))
            put("body", body)
            put("sender", sender)
            put("address", address)
            put("thread_id", threadId)
            put("date", date)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun remove(db: SQLiteDatabase, kind: MessageKind, id: Long) {
        db.delete("msg_fts", "docid = ?", arrayOf(docId(kind, id).toString()))
    }

    fun removeThread(db: SQLiteDatabase, threadId: Long) {
        db.delete("msg_fts", "thread_id = ?", arrayOf(threadId.toString()))
    }

    fun indexed(db: SQLiteDatabase, kind: MessageKind): HashSet<Long> =
        db.rawQuery("SELECT docid FROM msg_fts", null).use { c ->
            HashSet<Long>().apply {
                while (c.moveToNext()) {
                    val d = c.getLong(0)
                    if (kindOf(d) == kind) add(d / 2)
                }
            }
        }

    fun count(db: SQLiteDatabase): Int = db.rawQuery("SELECT count(*) FROM msg_fts", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    private const val COLS = "docid, thread_id, date, address, body"

    private fun read(db: SQLiteDatabase, sql: String, args: Array<String>): List<Doc> =
        db.rawQuery(sql, args).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val d = c.getLong(0)
                    add(Doc(kindOf(d), d / 2, c.getLong(1), c.getLong(2), c.getString(3).orEmpty(), c.getString(4).orEmpty()))
                }
            }
        }

    /** Messages matching an FTS4 query, e.g. `paid* OR debited*`. Malformed queries match nothing. */
    fun match(db: SQLiteDatabase, fts: String, limit: Int = 5000): List<Doc> = runCatching {
        read(db, "SELECT $COLS FROM msg_fts WHERE msg_fts MATCH ? LIMIT $limit", arrayOf(fts))
    }.onFailure { Log.w(TAG, "match failed: ${it.javaClass.simpleName}") }.getOrDefault(emptyList())

    /** Substring match, for scripts without spaces between words. */
    fun contains(db: SQLiteDatabase, needle: String, limit: Int = 5000): List<Doc> {
        val escaped = needle.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return read(db, "SELECT $COLS FROM msg_fts WHERE body LIKE ? ESCAPE '\\' OR sender LIKE ? ESCAPE '\\' LIMIT $limit", arrayOf("%$escaped%", "%$escaped%"))
    }

    /** Newest messages in a date range, for queries that are only filters ("bills last month"). */
    fun recent(db: SQLiteDatabase, since: Long?, until: Long?, limit: Int = 2000): List<Doc> =
        read(
            db,
            "SELECT $COLS FROM msg_fts WHERE CAST(date AS INTEGER) >= ? AND CAST(date AS INTEGER) < ? ORDER BY CAST(date AS INTEGER) DESC LIMIT $limit",
            arrayOf((since ?: 0L).toString(), (until ?: Long.MAX_VALUE).toString()),
        )

    /** Indexed words starting with [prefix], with how many messages have them: for typo correction. */
    fun terms(db: SQLiteDatabase, prefix: String, limit: Int = 4000): List<Pair<String, Int>> = runCatching {
        db.rawQuery(
            "SELECT term, documents FROM msg_terms WHERE col = '*' AND term >= ? AND term < ? LIMIT $limit",
            arrayOf(prefix, prefix + "￿"),
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getInt(1)) } }
    }.getOrDefault(emptyList())
}
