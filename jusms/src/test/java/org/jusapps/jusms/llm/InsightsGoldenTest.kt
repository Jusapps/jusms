package org.jusapps.jusms.llm

import org.junit.Assert.assertEquals
import org.junit.Test
import org.jusapps.jusms.classify.EventRules
import java.util.Calendar
import java.util.TimeZone

/**
 * Real answers of several on-device models (Qwen3.5 0.8B and 2B, Llama 3.2
 * 1B, SmolLM2 1.7B; greedy, the app's prompt and grammar) to made-up texts,
 * in resources/insights-golden.tsv, and what the app makes of each after
 * its checks, as it would show it: the model's read if it stands, else the
 * rules'. Every model must end up right: the code mustn't lean on one.
 */
class InsightsGoldenTest {
    private val zone = TimeZone.getTimeZone("Asia/Kolkata")
    // Tuesday 8 Dec 2026, 10:00.
    private val now = Calendar.getInstance(zone).apply { clear(); set(2026, 11, 8, 10, 0) }.timeInMillis
    private fun at(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0) =
        Calendar.getInstance(zone).apply { clear(); set(y, m - 1, d, h, min) }.timeInMillis

    private fun unescape(s: String) = s.replace("\\n", "\n").replace("\\\\", "\\")

    /** What the app shows for [want]'s message: "y,m,d,h,min", "allday:y,m,d", or "none" (no event, or one already over). */
    private fun shown(start: Long?, allDay: Boolean): String {
        if (start == null || start <= now) return "none"
        val c = Calendar.getInstance(zone).apply { timeInMillis = start }
        val day = "${c.get(Calendar.YEAR)},${c.get(Calendar.MONTH) + 1},${c.get(Calendar.DAY_OF_MONTH)}"
        return if (allDay) "allday:$day" else "$day,${c.get(Calendar.HOUR_OF_DAY)},${c.get(Calendar.MINUTE)}"
    }

    @Test fun everyModelEndsUpRight() {
        val lines = javaClass.classLoader!!.getResourceAsStream("insights-golden.tsv")!!.bufferedReader().readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
        val wrong = lines.mapNotNull { line ->
            val (model, text0, want, raw0) = line.split('\t')
            val text = unescape(text0)
            val e = Insights.parse(unescape(raw0), text, now, zone)
            val w = EventRules.find(text, now, zone)
            val got = shown(e?.start ?: w?.millis(zone), e?.allDay ?: (w?.minutes == null))
            if (got == want) null else "$model: \"$text\" want $want, got $got"
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
        assertEquals(125, lines.size)
    }
}
