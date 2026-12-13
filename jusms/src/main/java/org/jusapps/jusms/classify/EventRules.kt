package org.jusapps.jusms.classify

import java.util.Calendar
import java.util.TimeZone

/**
 * Dates and times a message states outright ("07-Dec", "7 December 2026",
 * "Dec 7", "07/12/26", "2026-12-07", "today", "tomorrow", "on Friday";
 * "09:01", "9:01 am", "4 pm", "16:30", "1630 hrs", "10-11 am", "noon"),
 * read by rules: instant and exact. The model is asked only when these
 * find nothing.
 *
 * Numeric dates are read day first (07/12 is 7 December), as in most of
 * the world; year first when it has four digits. A time with no date
 * ("meeting at 5:30 pm") is today's, if it's still ahead when the text
 * came. With several dates, the first not already past wins (a booking
 * made on the 10th for the 15th is about the 15th), and the time is the
 * one stated with it.
 */
object EventRules {
    /** The date found, as y/m/d, and the time of day in minutes if one is given. */
    data class When(val year: Int, val month: Int, val day: Int, val minutes: Int?) {
        fun millis(zone: TimeZone = TimeZone.getDefault()): Long = Calendar.getInstance(zone).apply {
            clear()
            set(year, month - 1, day, (minutes ?: 0) / 60, (minutes ?: 0) % 60)
        }.timeInMillis
    }

    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    // Whole month names or their usual short forms only: "5 marks" or "3 decisions" aren't dates.
    private const val MON = "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?(?![a-z])"
    // A year: four digits; two only after "-", "/", "." or an apostrophe ("07-Dec-26", "7 Dec '26"), so
    // "20th December, 11 am" isn't 2011. Never a clock's hour ("Dec 11:02").
    private const val YEAR = "(?:[-/ ,.]+(\\d{4})|(?:[-/.]| ?')(\\d{2}))\\b(?![:.]\\d)"
    private val dayMonth = Regex("(?i)\\b(\\d{1,2})(?:st|nd|rd|th)?[-/ .]?(?:of )?$MON(?:$YEAR)?")
    private val monthDay = Regex("(?i)\\b$MON[ -](\\d{1,2})(?:st|nd|rd|th)?\\b(?![:.]\\d)(?:,? (\\d{4}))?")
    private val iso = Regex("\\b(\\d{4})-(\\d{1,2})-(\\d{1,2})\\b")
    private val numeric = Regex("\\b(\\d{1,2})[/.-](\\d{1,2})(?:[/.-](\\d{4}|\\d{2}))?\\b")
    private val relative = Regex("(?i)\\b(today|tonight|tomorrow|tmrw|tmr|day after tomorrow)\\b")
    // Whole weekday names; short ones ("sat", "wed") only after "on", "this" or "next", as they're words too.
    private val weekday = Regex("(?i)\\b(?:(?:on|this|next|coming) )?(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b|\\b(?:on|this|next|coming) (mon|tue|tues|wed|thu|thur|thurs|fri|sat|sun)\\b\\.?")
    private val tonight = Regex("(?i)\\btonight\\b")
    private val meridian = "(am|pm|a\\.m\\.?|p\\.m\\.?)"
    private val clock = Regex("(?i)\\b(\\d{1,2})[:.](\\d{2})(?![\\d/.-]\\d)\\s*(?:$meridian|hrs|hours|h\\b)?")
    private val range = Regex("(?i)\\b(\\d{1,2})(?:[:.](\\d{2}))?\\s*(?:-|–|to)\\s*(\\d{1,2})(?:[:.](\\d{2}))?\\s*$meridian")
    // A range with no am/pm ("morning 8-11"): read only beside a part of the day that says which.
    private val bareRange = Regex("(?i)\\b(\\d{1,2})(?:[:.](\\d{2}))?\\s*(?:-|–|to)\\s*(\\d{1,2})(?:[:.](\\d{2}))?\\b(?![:./-]?\\d)")
    private val partOfDay = Regex("(?i)\\b(morning|afternoon|evening|night)\\b")
    private val hourOnly = Regex("(?i)\\b(\\d{1,2})\\s*$meridian(?![a-z])")
    private val military = Regex("(?i)\\b([01]\\d|2[0-3])([0-5]\\d)\\s*(?:hrs|hours|h)\\b")
    private val named = Regex("(?i)\\b(noon|midday|midnight)\\b")
    // A clock with no am/pm, read only after a word that says it's a time.
    private val timeWord = Regex("(?i)(?:\\bat|\\bby|\\bfrom|\\bbefore|\\btill|\\buntil|\\bfor|\\bscheduled|\\baround|\\babout|\\babt|\\bto|@)\\s*$")
    // A bare hour ("at 5", "around 8"), after a word that says it's a time, and not a count ("at 5 stores").
    private val bareHour = Regex(
        "(?i)(?:\\bat|\\bby|\\baround|\\babout|\\babt|\\bbefore|\\btill|\\buntil|@)\\s*(\\d{1,2})(?![\\d:./-])" +
            "(?!\\s*(?:%|am\\b|pm\\b|a\\.m|p\\.m|mins?\\b|minutes?|hours?|hrs?\\b|days?\\b|weeks?|months?|years?|kms?\\b|kgs?\\b|people|persons?|pax|members?|items?|units?|places?|locations?|stores?|branches|seats?|tickets?|times\\b|x\\b|rs\\b|inr\\b|lakhs?|crores?|k\\b))"
    )
    // Words that put a time without am/pm in the evening ("dinner at 8").
    private val evening = Regex("(?i)\\b(tonight|evening|night|dinner|party|pm|p\\.m)\\b")

    /** The date in [body] (with its time, if any), relative to [now] (when the text came). */
    fun find(body: String, now: Long, zone: TimeZone = TimeZone.getDefault()): When? {
        val today = Calendar.getInstance(zone).apply { timeInMillis = now }
        val times = timesIn(body)
        val date = dateIn(body, today)
        if (date == null) {
            // A time alone: today's, while it's still ahead.
            val (_, m) = times.firstOrNull() ?: return null
            val w = When(today.get(Calendar.YEAR), today.get(Calendar.MONTH) + 1, today.get(Calendar.DAY_OF_MONTH), m)
            return w.takeIf { it.millis(zone) > now }
        }
        val (at, ymd) = date
        // The time stated with the date: the first after it, else the last before it.
        val time = (times.firstOrNull { it.first >= at } ?: times.lastOrNull { it.first < at })?.second
            // "Tonight" with no time: the evening.
            ?: if (tonight.containsMatchIn(body)) 20 * 60 else null
        return When(ymd.first, ymd.second, ymd.third, time)
    }

    /**
     * What a short phrase states by itself (the words the model quotes):
     * its date as y/m/d, and its time in minutes, each null when it gives none.
     * No guessing: a time alone isn't given today's date here.
     */
    fun parts(phrase: String, now: Long, zone: TimeZone = TimeZone.getDefault()): Pair<Triple<Int, Int, Int>?, Int?> {
        val today = Calendar.getInstance(zone).apply { timeInMillis = now }
        val time = timesIn(phrase).firstOrNull()?.second ?: if (tonight.containsMatchIn(phrase)) 20 * 60 else null
        return dateIn(phrase, today)?.second to time
    }

    /** The date found and where in [body] it starts. */
    private fun dateIn(body: String, today: Calendar): Pair<Int, Triple<Int, Int, Int>>? {
        val thisYear = today.get(Calendar.YEAR)
        fun year(text: String?, month: Int, day: Int): Int = when {
            text == null -> {
                // No year: this year's, unless that's over a month gone (in
                // December, "5 Jan" is next January's).
                val c = (today.clone() as Calendar).apply { set(thisYear, month - 1, day.coerceIn(1, 28)) }
                if (today.timeInMillis - c.timeInMillis > 31L * 24 * 3600 * 1000) thisYear + 1 else thisYear
            }
            text.length == 2 -> 2000 + text.toInt()
            else -> text.toInt()
        }
        fun ok(y: Int, m: Int, d: Int) = m in 1..12 && d in 1..31 && y in 2000..2100
        fun month(name: String) = months.indexOf(name.lowercase().take(3)) + 1

        val found = mutableListOf<Pair<Int, Triple<Int, Int, Int>>>()
        iso.findAll(body).forEach { m ->
            val (y, mo, d) = m.destructured
            if (ok(y.toInt(), mo.toInt(), d.toInt())) found += m.range.first to Triple(y.toInt(), mo.toInt(), d.toInt())
        }
        dayMonth.findAll(body).forEach { m ->
            val d = m.groupValues[1].toInt(); val mo = month(m.groupValues[2])
            val y = year(m.groupValues[3].ifEmpty { m.groupValues[4] }.ifEmpty { null }, mo, d)
            if (ok(y, mo, d)) found += m.range.first to Triple(y, mo, d)
        }
        monthDay.findAll(body).forEach { m ->
            val mo = month(m.groupValues[1]); val d = m.groupValues[2].toInt()
            val y = year(m.groupValues[3].ifEmpty { null }, mo, d)
            if (ok(y, mo, d)) found += m.range.first to Triple(y, mo, d)
        }
        numeric.findAll(body).filter { m ->
            // Not a time (09.01), an amount (1.50) or part of a longer number.
            val before = body.getOrNull(m.range.first - 1); val after = body.getOrNull(m.range.last + 1)
            m.groupValues[3].isNotEmpty() || (before != '.' && after != '.' && m.value.contains('/'))
        }.forEach { m ->
            val d = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt()
            val y = year(m.groupValues[3].ifEmpty { null }, mo, d)
            if (ok(y, mo, d)) found += m.range.first to Triple(y, mo, d)
        }
        relative.findAll(body).forEach { m ->
            val add = when (m.value.lowercase()) { "tomorrow", "tmrw", "tmr" -> 1; "day after tomorrow" -> 2; else -> 0 }
            val c = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, add) }
            found += m.range.first to Triple(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        }
        weekday.findAll(body).forEach { m ->
            val names = listOf("sun", "mon", "tue", "wed", "thu", "fri", "sat")
            val want = names.indexOf(m.groupValues[1].ifEmpty { m.groupValues[2] }.lowercase().take(3)) + 1
            val c = (today.clone() as Calendar)
            var ahead = (want - c.get(Calendar.DAY_OF_WEEK) + 7) % 7
            if (m.value.lowercase().startsWith("next") && ahead == 0) ahead = 7
            c.add(Calendar.DAY_OF_YEAR, ahead)
            found += m.range.first to Triple(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        }
        if (found.isEmpty()) return null
        // Where several overlap ("day after tomorrow" and "tomorrow"), the one that starts first.
        val inOrder = found.sortedBy { it.first }
        val startOfToday = (today.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        fun past(ymd: Triple<Int, Int, Int>) = Calendar.getInstance(today.timeZone).apply {
            clear(); set(ymd.first, ymd.second - 1, ymd.third)
        }.before(startOfToday)
        return inOrder.firstOrNull { !past(it.second) } ?: inOrder.first()
    }

    /** Every time of day in [body], as (where it starts, minutes past midnight), in order. */
    internal fun timesIn(body: String): List<Pair<Int, Int>> {
        val out = mutableListOf<Pair<Int, Int>>()
        val taken = mutableListOf<IntRange>()
        fun add(range: IntRange, minutes: Int) {
            if (taken.any { it.first <= range.last && range.first <= it.last }) return
            taken += range; out += range.first to minutes
        }
        fun h24(h: Int, ampm: String): Int = when {
            ampm.startsWith("p") && h < 12 -> h + 12
            ampm.startsWith("a") && h == 12 -> 0
            else -> h
        }
        // An hour with no am/pm: people mean 1 to 6 in the afternoon, and later
        // ones too in the evening ("dinner at 8").
        fun guess(h: Int): Int = when {
            h in 1..6 -> h + 12
            h in 7..11 && evening.containsMatchIn(body) -> h + 12
            else -> h
        }
        // "10-11 am", "2 to 4 pm", "10:30 - 11:30 am": the start, with the end's am/pm.
        range.findAll(body).forEach { m ->
            val h1 = m.groupValues[1].toInt(); val m1 = m.groupValues[2].ifEmpty { "0" }.toInt()
            val h2 = m.groupValues[3].toInt(); val ampm = m.groupValues[5].lowercase()
            if (h1 !in 1..12 || h2 !in 1..12 || m1 > 59) return@forEach
            // "10-12 pm" and "11-1 pm" start in the morning; "2-4 pm" in the afternoon.
            val start = if (ampm.startsWith("p") && (h2 == 12 || h1 > h2)) h1 else h24(h1, ampm)
            add(m.range, start * 60 + m1)
        }
        bareRange.findAll(body).forEach { m ->
            val part = partOfDay.findAll(body).minByOrNull { minOf(kotlin.math.abs(it.range.first - m.range.last), kotlin.math.abs(m.range.first - it.range.last)) }
                ?.takeIf { minOf(kotlin.math.abs(it.range.first - m.range.last), kotlin.math.abs(m.range.first - it.range.last)) <= 12 }
                ?: return@forEach
            val h1 = m.groupValues[1].toInt(); val m1 = m.groupValues[2].ifEmpty { "0" }.toInt(); val h2 = m.groupValues[3].toInt()
            if (h1 !in 1..12 || h2 !in 1..12 || m1 > 59) return@forEach
            val pm = part.value.lowercase() != "morning"
            add(m.range, (if (pm && h1 < 12) h1 + 12 else h1) * 60 + m1)
        }
        clock.findAll(body).forEach { m ->
            val h = m.groupValues[1].toInt(); val min = m.groupValues[2].toInt()
            val ampm = m.groupValues[3].lowercase()
            if (min > 59 || h > 23) return@forEach
            val suffixed = m.value.trimEnd().let { v -> ampm.isNotEmpty() || v.endsWith("hrs", true) || v.endsWith("hours", true) || v.endsWith("h", true) }
            val cue = timeWord.containsMatchIn(body.substring(0, m.range.first))
            // "07.12" could be a date or an amount; a dot needs am/pm, hrs or "at" to be a time.
            if (m.groupValues[0].contains('.') && !suffixed && !cue) return@forEach
            // A bare "5:30" is a time after "at", "by" or "@", or when it's a proper 24-hour clock.
            if (!suffixed && !cue && m.groupValues[1].length < 2 && h < 10) return@forEach
            if (ampm.isNotEmpty() && h !in 1..12) return@forEach
            // "09:01", "16:30", "06:40 hrs": a 24-hour clock. "5:30" alone: a guess.
            val clock24 = suffixed || h >= 13 || h == 0 || m.groupValues[1].startsWith("0")
            add(m.range, (if (clock24) h24(h, ampm) else guess(h)) * 60 + min)
        }
        military.findAll(body).forEach { m -> add(m.range, m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()) }
        hourOnly.findAll(body).forEach { m ->
            val h = m.groupValues[1].toInt()
            if (h in 1..12) add(m.range, h24(h, m.groupValues[2].lowercase()) * 60)
        }
        bareHour.findAll(body).forEach { m ->
            val h = m.groupValues[1].toInt()
            if (h in 1..12) add(m.groups[1]!!.range, guess(h) * 60)
        }
        named.findAll(body).forEach { m -> add(m.range, if (m.value.lowercase() == "midnight") 23 * 60 + 59 else 12 * 60) }
        return out.sortedBy { it.first }
    }
}
