package org.jusapps.jusms.finance

import android.content.Context
import org.jusapps.jusms.classify.EventRules
import java.util.Calendar

/**
 * When a message is worth being reminded about, read from the message: a
 * bill's due date (reminded ahead of it), or an event's date and time
 * ([Reminders.lead] minutes before; the morning of the day when it has no
 * time). Rules first; the local model only when they find no date and
 * [useModel] (it names the event too, as for calendar events).
 */
object ReminderSuggest {
    /**
     * A reminder at [at]. [start] is the event's own time, when the message
     * gives one (so the lead can be changed); null for bills and all-day dates.
     */
    data class Suggestion(val title: String, val at: Long, val why: String, val start: Long? = null)

    /** The lead times offered for an event with a time, in minutes before it. */
    val LEADS = listOf(0, 5, 15, 30, 60, 120)

    fun leadLabel(minutes: Int): String = when {
        minutes == 0 -> "At the time"
        minutes < 60 -> "$minutes min before"
        minutes == 60 -> "1 hour before"
        else -> "${minutes / 60} hours before"
    }

    fun byRules(context: Context, body: String, receivedAt: Long, sender: String, now: Long = System.currentTimeMillis()): Suggestion? {
        Dues.parse("", 0, receivedAt, sender, body, null)?.let { bill -> return forBill(context, bill, now) }
        return eventByRules(context, body, receivedAt, now)
    }

    /** An event (not a bill) the rules read from [body]. */
    fun eventByRules(context: Context, body: String, receivedAt: Long, now: Long = System.currentTimeMillis()): Suggestion? {
        val w = EventRules.find(body, receivedAt) ?: return null
        return forEvent(context, firstWords(body), w.millis(), w.minutes == null, now)
    }

    /**
     * An event, at once (no model run): the model's stored read of the
     * message [msgKey] if it has one (it wins over the rules), else the rules'.
     */
    fun eventQuick(context: Context, msgKey: String?, body: String, receivedAt: Long, now: Long = System.currentTimeMillis()): Suggestion? {
        val read = msgKey?.let { org.jusapps.jusms.llm.Insights.cached(context, it, body) }
        if (read != null) return read.event?.let { forEvent(context, it.title, it.start, it.allDay, now) } ?: eventByRules(context, body, receivedAt, now)
        return eventByRules(context, body, receivedAt, now)
    }

    /** As [byRules], but with the model's stored read where there is one. */
    fun quick(context: Context, msgKey: String?, body: String, receivedAt: Long, sender: String, now: Long = System.currentTimeMillis()): Suggestion? {
        Dues.parse("", 0, receivedAt, sender, body, null)?.let { bill -> return forBill(context, bill, now) }
        return eventQuick(context, msgKey, body, receivedAt, now)
    }

    /** The reminder for a message: a bill's, else its event's (the model reads it if [useModel], once). */
    suspend fun suggest(context: Context, body: String, receivedAt: Long, sender: String, useModel: Boolean, msgKey: String? = null): Suggestion? {
        val now = System.currentTimeMillis()
        Dues.parse("", 0, receivedAt, sender, body, null)?.let { bill -> return forBill(context, bill, now) }
        if (!useModel || !org.jusapps.jusms.llm.Assist.available(context)) return eventQuick(context, msgKey, body, receivedAt, now)
        val e = org.jusapps.jusms.llm.Assist.findEvent(context, body, receivedAt, msgKey) ?: return null
        return forEvent(context, e.title, e.startMillis, e.allDay, now)
    }

    private fun forBill(context: Context, bill: Dues.Found, now: Long): Suggestion? {
        val at = Reminders.billTimes(context, bill.dueAt).map { it.second }.firstOrNull { it > now } ?: return null
        val title = "${bill.biller} bill" + (bill.amount?.let { " · " + Money.format(it, bill.currency) } ?: "")
        val days = ((bill.dueAt - Dues.startOfDay(at)) / Dues.DAY).toInt()
        return Suggestion(title, at, if (days > 0) "$days days before it's due" else "On the day it's due")
    }

    private fun forEvent(context: Context, title: String, start: Long, allDay: Boolean, now: Long): Suggestion? {
        if (allDay) {
            val morning = Calendar.getInstance().apply {
                timeInMillis = start
                set(Calendar.HOUR_OF_DAY, Reminders.hour(context)); set(Calendar.MINUTE, 0)
            }.timeInMillis
            return if (morning > now) Suggestion(title, morning, "The morning of the day") else null
        }
        val lead = Reminders.lead(context)
        return at(start, lead, now)?.let { (at, minutes) -> Suggestion(title, at, leadLabel(minutes), start) }
    }

    /**
     * When to remind of an event at [start], [lead] minutes ahead; if that's
     * already gone, the nearest shorter lead still ahead. With the minutes used.
     */
    fun at(start: Long, lead: Int, now: Long = System.currentTimeMillis()): Pair<Long, Int>? =
        (listOf(lead) + LEADS.filter { it < lead }.sortedDescending())
            .map { start - it * 60_000L to it }
            .firstOrNull { it.first > now }

    private fun firstWords(body: String) = body.replace('\n', ' ').trim().split(' ').take(7).joinToString(" ").take(60)
}
