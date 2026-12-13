package org.jusapps.jusms.llm

import android.content.Context
import android.util.Log
import org.json.JSONObject
import org.jusapps.jusms.classify.EventRules
import org.jusapps.jusms.data.CategoryStore
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * What the on-device model reads from a message, once, kept with it: for
 * now, its event (appointment, slot, deadline) and when. Reminders, the
 * calendar and notifications all use this one record, so a message is
 * read at most once (or again when the user asks).
 *
 * The model must quote the words its date and time come from. A quote
 * that isn't in the message is a guess, and is thrown away. The rules
 * then read the quote (exact where they can), and the model's own date
 * or time is used only for what the quote says in words the rules don't
 * know ("the day after the match", "evening"), and only if the quote names
 * a day. A time the quote doesn't state isn't taken: a small model would
 * invent "09:00".
 *
 * Its answer wins over the rules' reading of the whole message, which
 * stays the instant first answer and the fallback without a model.
 */
object Insights {
    private const val TAG = "Insights"

    /** An event read from a message. [quote]: the message's own words for when. */
    data class Event(val title: String, val start: Long, val allDay: Boolean, val quote: String)

    /** The model's read of a message; [event] null when it found none. */
    data class Insight(val event: Event?)

    /**
     * When the model reads new messages by itself: the user's choice. Off:
     * the rules alone decide; on tap: only when the user asks (✨ AI).
     */
    enum class Mode(val label: String, val detail: String) {
        AUTO("Automatic", "Reads new messages with a date or time as they arrive, and uses what it reads"),
        ON_TAP("When I tap ✨ AI", "Notifications get a ✨ AI button; saves battery"),
        OFF("Off", "The rules only"),
    }

    fun mode(context: Context): Mode = runCatching {
        Mode.valueOf(prefs(context).getString("read_mode", Mode.ON_TAP.name)!!)
    }.getOrDefault(Mode.ON_TAP)

    fun setMode(context: Context, mode: Mode) { prefs(context).edit().putString("read_mode", mode.name).apply() }

    private fun prefs(context: Context) = context.getSharedPreferences("ai", Context.MODE_PRIVATE)

    /** Whether [body] has something for the model to read (a cheap check, before asking it). */
    fun worthReading(body: String) = Assist.mentionsDate(body) || EventRules.find(body, System.currentTimeMillis()) != null

    /** The stored read of the message [msgKey], if it was read (and is still the same text). */
    fun cached(context: Context, msgKey: String, body: String): Insight? =
        runCatching { CategoryStore.get(context).insight(msgKey) }.getOrNull()?.let { decode(it, body) }

    /**
     * The model's read of [body]: stored, or read now ([force]: read again).
     * Null without a model, or if it couldn't run.
     */
    suspend fun read(context: Context, msgKey: String?, body: String, receivedAt: Long, force: Boolean = false): Insight? {
        if (!force && msgKey != null) cached(context, msgKey, body)?.let { return it }
        val model = ModelManager.activeModel(context) ?: return null
        val started = System.currentTimeMillis()
        val zone = TimeZone.getDefault()
        val day = java.text.SimpleDateFormat("EEEE, yyyy-MM-dd", Locale.ENGLISH).apply { timeZone = zone }.format(java.util.Date(receivedAt))
        val raw = LlamaEngine.complete(context, model, PROMPT.format(day), body.take(800), GRAMMAR, maxTokens = 96) ?: return null
        val insight = Insight(parse(raw, body, receivedAt, zone))
        Log.i(TAG, "read in ${System.currentTimeMillis() - started} ms: " + if (insight.event != null) "event" else "none")
        if (msgKey != null) runCatching { CategoryStore.get(context).putInsight(msgKey, encode(insight, body), model.name) }
        return insight
    }

    private const val PROMPT = """You find the appointment, booking, meeting, delivery or deadline in an SMS and when it is.
The SMS arrived on %s. Work out "today", "tomorrow", weekdays and dates without a year from that.
Answer in exactly this form:
title: what it is, in a few words
words: the date and time words, copied from the SMS
date: YYYY-MM-DD
time: HH:MM on a 24-hour clock, or none if the SMS gives no time of day
If the SMS is not about something happening at a date or time (a payment made, a code, an advert, a thank-you), answer: none

Example. An SMS that arrived on Tuesday, 2026-03-03:
"Your haircut at Style Studio is booked for Fri 6 Mar at 4:15 PM."
title: Haircut at Style Studio
words: Fri 6 Mar at 4:15 PM
date: 2026-03-06
time: 16:15"""

    private const val GRAMMAR = """root ::= "title: " t "\nwords: " q "\ndate: " d "\ntime: " tm | "none"
t ::= [^\n]{3,40}
q ::= [^\n]{2,80}
d ::= "20" [0-9] [0-9] "-" [01] [0-9] "-" [0-3] [0-9]
tm ::= ([01] [0-9] | "2" [0-3]) ":" [0-5] [0-9] | "none""""

    private val thinking = Regex("<think>[\\s\\S]*?</think>|</?think>")
    // Words that name a day: only then may the model's own date stand (else it read
    // a date into a code or a "thank you").
    private val dateWord = Regex(
        "(?i)\\b(today|tonight|tomorrow|tmrw|tmr|day after|next|this|coming|weekend|week|month|" +
            "(?:mon|tues?|wed(?:nes)?|thu(?:rs?)?|fri|sat(?:ur)?|sun)(?:day)?|jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|" +
            "aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\b|\\b\\d{1,2}(?:st|nd|rd|th)\\b"
    )
    // Words that say a time of day without digits: only then may the model's own time stand.
    private val dayPart = Regex("(?i)\\b(morning|afternoon|evening|night|tonight|noon|midday|midnight|eod|end of (the )?day|o'?clock)\\b")

    /**
     * The event in the model's answer [raw], checked against [body]: null
     * for "none", a quote not in the message, or a date that makes no sense.
     */
    fun parse(raw: String, body: String, receivedAt: Long, zone: TimeZone = TimeZone.getDefault()): Event? {
        val text = raw.replace(thinking, "").trim()
        if (text == "none" || text.isEmpty()) return null
        val f = text.lines().associate { it.substringBefore(':').trim() to it.substringAfter(':', "").trim() }
        val title = f["title"]?.trim()?.trimEnd('.')?.takeIf { it.length >= 3 } ?: return null
        val quote = f["words"]?.trim()?.trim('"', '\'')?.takeIf { it.isNotEmpty() } ?: return null
        if (!quoted(quote, body)) return null
        // The quote must itself say when: a model that quotes "Driver Ravi" pointed at the wrong words.
        val (quoteDate, quoteTime) = EventRules.parts(quote, receivedAt, zone)
        if (quoteDate == null && quoteTime == null && !dateWord.containsMatchIn(quote) && !dayPart.containsMatchIn(quote)) return null
        // The rules read the quote with a few words around it: a small model
        // trims ("tomorrow around 8" of "day after tomorrow around 8").
        val phrase = around(quote, body)
        val (ruleDate, ruleTime) = EventRules.parts(phrase, receivedAt, zone)
        val modelDate = f["date"]?.split('-')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 }?.let { Triple(it[0], it[1], it[2]) }
        val modelTime = f["time"]?.takeIf { it != "none" }?.split(':')?.mapNotNull { it.toIntOrNull() }
            ?.takeIf { it.size == 2 && it[0] in 0..23 && it[1] in 0..59 }?.let { it[0] * 60 + it[1] }
        // The date: as the rules read the quote; the model's where the quote names a day
        // in words the rules don't know; else the rules' date for the whole text; else the model's.
        val date = ruleDate
            ?: modelDate?.takeIf { dateWord.containsMatchIn(phrase) }
            ?: EventRules.find(body, receivedAt, zone)?.let { Triple(it.year, it.month, it.day) }
            ?: modelDate?.takeIf { ruleTime != null }
            ?: return null
        // The quote's own time; the model's only where the quote says one in words ("evening").
        val time = ruleTime ?: modelTime?.takeIf { dayPart.containsMatchIn(phrase) }
        val start = Calendar.getInstance(zone).apply {
            clear(); set(date.first, date.second - 1, date.third, (time ?: 0) / 60, (time ?: 0) % 60)
        }.timeInMillis
        // A date far from when the text came is a misreading.
        val day = 86_400_000L
        if (start < receivedAt - 2 * day || start > receivedAt + 400 * day) return null
        return Event(title, start, time == null, quote)
    }

    /** Where [quote] is in [body] (case, spacing and punctuation aside), or null. */
    private fun find(quote: String, body: String): IntRange? {
        val words = quote.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        return Regex(words.joinToString("[^\\p{L}\\p{N}]+") { Regex.escape(it) }, RegexOption.IGNORE_CASE).find(body)?.range
    }

    /** [quote] as it stands in [body], with up to three words before it and two after. */
    internal fun around(quote: String, body: String): String {
        val r = find(quote, body) ?: return quote
        val before = Regex("(?:\\S+\\s+){0,3}$").find(body.substring(0, r.first))?.value.orEmpty()
        val after = Regex("^\\s*(?:\\S+\\s*){0,2}").find(body.substring(r.last + 1))?.value.orEmpty()
        return (before + body.substring(r) + after).trim()
    }

    /** Whether the model's [quote] is in [body]: as is, or (punctuation aside) word for word. */
    internal fun quoted(quote: String, body: String): Boolean {
        if (find(quote, body) != null) return true
        val words = quote.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return false
        val bodyWords = body.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.toSet()
        return words.all { it in bodyWords }
    }

    // Stored with a fingerprint of the text: a message id reused for another text isn't misread.
    internal fun encode(insight: Insight, body: String): String = JSONObject().apply {
        put("v", 1)
        put("h", body.hashCode())
        insight.event?.let { e ->
            put("event", JSONObject().put("title", e.title).put("start", e.start).put("allDay", e.allDay).put("quote", e.quote))
        }
    }.toString()

    internal fun decode(json: String, body: String): Insight? = runCatching {
        val o = JSONObject(json)
        if (o.optInt("h") != body.hashCode()) return null
        val e = o.optJSONObject("event")
        Insight(e?.let { Event(it.getString("title"), it.getLong("start"), it.getBoolean("allDay"), it.getString("quote")) })
    }.getOrNull()
}
