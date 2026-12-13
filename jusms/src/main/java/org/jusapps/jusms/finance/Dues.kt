package org.jusapps.jusms.finance

import org.jusapps.jusms.classify.EventRules
import java.util.Calendar
import java.util.TimeZone

/*
 * Bills and payments due, read from texts ("due on 22 Dec", "pay by
 * 15/12/2026", "due in 10 days", "expires tomorrow"), and whether a later
 * text says they were paid. Rules only, on the phone.
 */

enum class DueStatus { UPCOMING, OVERDUE, PAID }

data class Due(
    /** Stable id: the biller and the due day ("Airtel|20261222"). */
    val id: String,
    /** The newest message about it ("sms:123"). */
    val key: String,
    val threadId: Long,
    val at: Long,
    val biller: String,
    val amount: Double?,
    val minimum: Double?,
    val currency: String,
    /** Midnight (local) of the due day. */
    val dueAt: Long,
    val status: DueStatus,
    /** The message that says it was paid, if any. */
    val paidKey: String? = null,
)

object Dues {
    private val dueWord = Regex(
        "(?i)\\b(due (?:date|on|by|in)?|pay(?:able)? (?:by|before|on or before)|last date(?: for payment| to pay)?|" +
            "payment (?:is )?due|bill (?:is )?due|expir(?:es|y|ing)(?: on| in| by)?|renew (?:by|before)|valid (?:till|until|upto)|before)\\b",
    )
    private val inDays = Regex("(?i)\\b(?:due|expir\\w*|pay(?:able)?|renew\\w*)\\s+(?:with)?in\\s+(\\d{1,3})\\s+days?\\b")
    private val paidWord = Regex(
        "(?i)\\b(payment (?:of .{1,25})?(?:has been |is )?(?:received|successful|credited|processed)|received (?:your |the )?payment|" +
            "thank you for (?:your |the )?payment|thanks for (?:your |the )?payment|bill (?:has been |is )?paid|paid successfully|payment successful)\\b",
    )
    private val minimumRx = Regex("(?i)\\b(?:min(?:imum)?\\.?\\s*(?:amount\\s*)?(?:due|payable|amt))[^\\d₹$]{0,12}")
    private val totalRx = Regex("(?i)\\b(?:total\\s*(?:amount\\s*)?(?:due|payable|outstanding)|amount\\s*(?:due|payable)|bill\\s*amount|amt\\s*due|outstanding)[^\\d₹$]{0,12}")
    // Offers and promotions say "valid till" too: not bills.
    private val promo = Regex("(?i)\\b(offer|discount|cashback up ?to|% off|coupon|sale|deal|win|free|voucher|upgrade now|apply now|pre-?approved)\\b")
    private val money = Regex("(?i)(rs\\.?|inr|₹|\\$|usd|€|eur|£|gbp|aed|sar|sgd)\\s?(\\d[\\d,]*(?:\\.\\d{1,2})?)|(\\d[\\d,]*(?:\\.\\d{1,2})?)\\s?(rs|inr|usd|eur|gbp)\\b")

    data class Found(val key: String, val threadId: Long, val at: Long, val biller: String, val amount: Double?, val minimum: Double?, val currency: String, val dueAt: Long)

    /** A bill due in one message, if it states one. */
    fun parse(key: String, threadId: Long, at: Long, sender: String, body: String, groupName: String?, zone: TimeZone = TimeZone.getDefault()): Found? {
        val text = body.replace('\n', ' ').take(600)
        if (paidWord.containsMatchIn(text)) return null
        val word = dueWord.find(text) ?: return null
        val amount = amountAfter(totalRx, text) ?: money.find(text)?.let { value(it) }
        // A bill has an amount or says plainly it's a payment due.
        if (amount == null && !Regex("(?i)bill|payment|premium|emi|renew|recharge|subscription").containsMatchIn(text)) return null
        if (promo.containsMatchIn(text) && amount == null) return null
        if (promo.containsMatchIn(text) && !Regex("(?i)bill|statement|due date|emi|premium|payment due").containsMatchIn(text)) return null
        val dueAt = inDays.find(text)?.let { m -> startOfDay(at, zone) + m.groupValues[1].toLong() * DAY }
            ?: EventRules.find(text.substring(word.range.first), at, zone)?.let { w -> startOfDay(w.millis(zone), zone) }
            ?: return null
        // Too far back or ahead to be this message's due date.
        if (dueAt < startOfDay(at, zone) - 2 * DAY || dueAt > at + 400 * DAY) return null
        val minimum = amountAfter(minimumRx, text)
        val currency = money.find(text)?.let { Ledger.currencyOf(it.groupValues[1].ifEmpty { it.groupValues[4] }) } ?: "INR"
        return Found(key, threadId, at, Banks.name(sender, groupName), amount, minimum, currency, dueAt)
    }

    /** Whether [body] says a payment was received or made (to mark a due paid). */
    fun isPaymentConfirmation(body: String): Boolean = paidWord.containsMatchIn(body)

    /**
     * One entry per bill: reminders for the same bill (same biller, due within
     * two days of each other) merge into the newest. Then each is checked
     * against later texts from the biller and debits of the same amount.
     */
    fun combine(found: List<Found>, confirmations: List<Pair<String, Pair<String, Long>>>, debits: List<Txn>, now: Long, zone: TimeZone = TimeZone.getDefault()): List<Due> {
        val merged = ArrayList<Found>()
        for (f in found.sortedBy { it.at }) {
            val i = merged.indexOfFirst { it.biller == f.biller && kotlin.math.abs(it.dueAt - f.dueAt) <= 2 * DAY }
            if (i < 0) merged += f
            else merged[i] = f.copy(amount = f.amount ?: merged[i].amount, minimum = f.minimum ?: merged[i].minimum)
        }
        val today = startOfDay(now, zone)
        return merged.map { f ->
            // Paid: the biller confirms a payment after the bill text, or a debit
            // of the bill's amount (or its minimum) goes out after it.
            val paidBy = confirmations.firstOrNull { (biller, msg) -> biller == f.biller && msg.second > f.at && msg.second < f.dueAt + 10 * DAY }?.second?.first
                ?: debits.firstOrNull { t ->
                    t.at > f.at && t.at < f.dueAt + 10 * DAY &&
                        listOfNotNull(f.amount, f.minimum).any { a -> kotlin.math.abs(t.amount - a) < 1.0 }
                }?.key
            val status = when {
                paidBy != null -> DueStatus.PAID
                f.dueAt < today -> DueStatus.OVERDUE
                else -> DueStatus.UPCOMING
            }
            Due(idOf(f.biller, f.dueAt, zone), f.key, f.threadId, f.at, f.biller, f.amount, f.minimum, f.currency, f.dueAt, status, paidBy)
        }.sortedBy { it.dueAt }
    }

    fun idOf(biller: String, dueAt: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(zone).apply { timeInMillis = dueAt }
        return "%s|%04d%02d%02d".format(biller, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    private fun amountAfter(label: Regex, text: String): Double? {
        val l = label.find(text) ?: return null
        val m = money.find(text, l.range.first)?.takeIf { it.range.first - l.range.last <= 16 } ?: return null
        return value(m)
    }

    private fun value(m: MatchResult): Double? = (m.groupValues[2].ifEmpty { m.groupValues[3] }).replace(",", "").toDoubleOrNull()

    const val DAY = 86_400_000L

    fun startOfDay(t: Long, zone: TimeZone = TimeZone.getDefault()): Long = Calendar.getInstance(zone).apply {
        timeInMillis = t
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}
