package org.jusapps.jusms.classify

/**
 * The few facts worth seeing first in a business conversation, read from
 * its messages by rules (no model: instant, and nothing made up): the
 * latest balance, last debit and credit, a bill that's due, a fresh code
 * and the latest delivery status. Each points at the message it came from.
 */
object QuickFacts {
    enum class Kind { Balance, Debit, Credit, Due, Code, Delivery }

    /** [key] is the message's "kind:id"; [at] its time. */
    data class Fact(val kind: Kind, val text: String, val key: String, val at: Long, val value: String? = null)

    /** One message, as the rules need it. */
    data class Msg(val key: String, val body: String, val at: Long, val outgoing: Boolean, val category: String?)

    // An amount with its currency, either side: "Rs.604.00", "INR 175", "₹1,500", "$12.50", "12.50 USD".
    private const val CUR = "(?:rs\\.?|inr|₹|\\$|usd|€|eur|£|gbp|aed|sar|sgd|¥|jpy|php|idr|rp|myr|rm|ngn|₦|kes|ksh|zar|r\\$|brl|mxn)"
    // Digits with thousands commas (1,250 or 1,00,000) and up to two decimals.
    private const val NUM = "(\\d[\\d,]*(?:\\.\\d{1,2})?)"
    private val amount = Regex("(?i)(?:$CUR\\s?$NUM|$NUM\\s?$CUR)(?![\\d])")

    private val balance = Regex("(?i)(avl\\.?\\s*bal(?:ance)?|available\\s+bal(?:ance)?|a/c\\s+bal(?:ance)?|\\bbal(?:ance)?|avl\\.?\\s*limit|available\\s+(?:credit\\s+)?limit)\\s*(?:is|:|-|of)?\\s*")
    private val debit = Regex("(?i)\\b(debited|spent|paid|withdrawn|sent|purchase|deducted|charged)\\b")
    private val credit = Regex("(?i)\\b(credited|received|refund(?:ed)?|deposited|cashback)\\b")
    private val due = Regex("(?i)\\b(due|pay\\s+by|payable\\s+by|last\\s+date|due\\s+date)\\b")
    private val dateText = Regex("(?i)\\b(\\d{1,2}[-/.](?:\\d{1,2}|jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*(?:[-/.]\\d{2,4})?|\\d{1,2}\\s(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*(?:\\s\\d{2,4})?|(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\s\\d{1,2})\\b")
    private val delivery = Regex("(?i)\\b(out for delivery|delivered|shipped|dispatched|picked up|in transit|arriving (?:today|tomorrow)|ready for (?:pickup|delivery))\\b")
    private val failed = Regex("(?i)\\b(failed|declined|unsuccessful|reversed)\\b")

    /** How long a one-time code stays worth showing. */
    const val CODE_FRESH_MS = 10 * 60_000L

    /**
     * The facts in [messages] (any order), newest first per kind. [now]
     * decides whether a code is still fresh; [codeOf] finds a code in a
     * message (the app's own code finder).
     */
    fun find(messages: List<Msg>, now: Long, codeOf: (Msg) -> String?): List<Fact> {
        val out = LinkedHashMap<Kind, Fact>()
        for (m in messages.sortedByDescending { it.at }.take(300)) {
            if (m.outgoing) continue
            val b = m.body
            if (Kind.Code !in out && now - m.at <= CODE_FRESH_MS) {
                codeOf(m)?.let { out[Kind.Code] = Fact(Kind.Code, "Code $it", m.key, m.at, it) }
            }
            if (Kind.Balance !in out) balanceIn(b)?.let { (label, value) -> out[Kind.Balance] = Fact(Kind.Balance, "$label $value", m.key, m.at, value) }
            val money = amount.find(b)?.value?.trim()
            if (money != null && !failed.containsMatchIn(b)) {
                val d = debit.find(b)
                val c = credit.find(b)
                // Whichever word comes first says which way the money went.
                val isDebit = d != null && (c == null || d.range.first < c.range.first)
                val isCredit = c != null && !isDebit
                if (isDebit && Kind.Debit !in out && !due.containsMatchIn(b)) out[Kind.Debit] = Fact(Kind.Debit, "Debited $money", m.key, m.at, money)
                if (isCredit && Kind.Credit !in out) out[Kind.Credit] = Fact(Kind.Credit, "Credited $money", m.key, m.at, money)
                if (Kind.Due !in out && due.containsMatchIn(b) && !isCredit) {
                    val by = dateText.find(b, due.find(b)!!.range.first)?.value
                    out[Kind.Due] = Fact(Kind.Due, "Due $money" + (by?.let { " by $it" } ?: ""), m.key, m.at, money)
                }
            }
            if (Kind.Delivery !in out) delivery.find(b)?.let { out[Kind.Delivery] = Fact(Kind.Delivery, it.value.replaceFirstChar { c -> c.uppercase() }, m.key, m.at) }
            if (out.size == Kind.entries.size) break
        }
        return Kind.entries.mapNotNull { out[it] }
    }

    /** "Bal ₹10,079.05" or "Limit INR 304,712.13" from a message, if it states one. */
    private fun balanceIn(body: String): Pair<String, String>? {
        val label = balance.find(body) ?: return null
        val after = body.substring(label.range.last + 1).take(30)
        val value = amount.find(after)?.takeIf { it.range.first <= 2 }?.value?.trim()
            ?: Regex("^\\s*$NUM").find(after)?.groupValues?.get(1)
            ?: return null
        val word = if (label.value.contains("limit", ignoreCase = true)) "Limit" else "Balance"
        return word to value
    }
}
