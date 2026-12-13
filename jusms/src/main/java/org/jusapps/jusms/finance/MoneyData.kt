package org.jusapps.jusms.finance

import android.content.Context
import org.jusapps.jusms.data.CategoryStore
import org.jusapps.jusms.data.MessageKind
import org.jusapps.jusms.data.SmsRepository

/** Everything Money and Due show, read from the texts at one moment. */
data class MoneySnapshot(
    /** Every entry, oldest first, deduplicated, with the user's changes. */
    val txns: List<Txn>,
    /** Bills, by due date; dismissed ones left out. */
    val dues: List<Due>,
    /** The ledger's main currency (the most used). */
    val currency: String,
    val builtAt: Long,
)

/**
 * Builds [MoneySnapshot]s from the categorised texts. One is kept until the
 * store changes ([version]), so the Due and Money tabs share it.
 */
object MoneyData {
    /** How far back the ledger reads: a little over a year, for year-on-year months. */
    private const val HISTORY_DAYS = 400L
    private val LEDGER_CATEGORIES = listOf("Transactions", "Bills", "Updates")
    private val DUE_CATEGORIES = listOf("Bills", "Transactions", "Updates")

    @Volatile private var cached: Pair<Long, MoneySnapshot>? = null

    fun load(context: Context, version: Long, now: Long = System.currentTimeMillis()): MoneySnapshot {
        cached?.let { (v, snap) -> if (v == version) return snap }
        val snap = build(context, now)
        cached = version to snap
        return snap
    }

    fun invalidate() { cached = null }

    private fun build(context: Context, now: Long): MoneySnapshot {
        val store = CategoryStore.get(context)
        val repo = SmsRepository(context)
        val since = now - HISTORY_DAYS * Dues.DAY
        val filed = store.filedIn((LEDGER_CATEGORIES + DUE_CATEGORIES).distinct(), since).filter { it.kind == MessageKind.SMS }
        val bodies = repo.smsByIds(filed.map { it.id })
        val groups = HashMap<String, String?>()
        fun group(address: String) = groups.getOrPut(address) { store.groupName(address) }

        val excluded = store.excludedFromLedger()
        val merchantCats = store.merchantCategories()
        val raw = ArrayList<Txn>()
        val found = ArrayList<Dues.Found>()
        val confirmations = ArrayList<Pair<String, Pair<String, Long>>>()
        for (f in filed) {
            val m = bodies[f.id] ?: continue
            val key = "${f.kind.key}:${f.id}"
            Ledger.parse(key, m.date, m.address, m.body, group(m.address))?.let { t ->
                if (key !in excluded) {
                    val own = t.merchant?.let { merchantCats[it] }
                    raw += if (own != null) t.copy(category = own) else t
                }
            }
            Dues.parse(key, f.threadId, m.date, m.address, m.body, group(m.address))?.let { found += it }
            if (Dues.isPaymentConfirmation(m.body)) confirmations += Banks.name(m.address, group(m.address)) to (key to m.date)
        }
        val txns = Ledger.dedupe(raw)
        val states = store.dueStates()
        val dues = Dues.combine(found, confirmations, txns.filter { it.direction == Direction.DEBIT }, now)
            .mapNotNull { d ->
                when (states[d.id]) {
                    "dismissed" -> null
                    "paid" -> d.copy(status = DueStatus.PAID)
                    else -> d
                }
            }
        val currency = txns.groupingBy { it.currency }.eachCount().maxByOrNull { it.value }?.key ?: "INR"
        return MoneySnapshot(txns, dues, currency, now)
    }
}
