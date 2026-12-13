package org.jusapps.jusms.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** The model's answers are checked against the message: made-up texts and answers. */
class InsightsTest {
    private val zone = TimeZone.getTimeZone("Asia/Kolkata")
    // Tuesday 8 Dec 2026, 10:00.
    private val now = Calendar.getInstance(zone).apply { clear(); set(2026, 11, 8, 10, 0) }.timeInMillis
    private fun at(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0) =
        Calendar.getInstance(zone).apply { clear(); set(y, m - 1, d, h, min) }.timeInMillis
    private fun parse(raw: String, body: String) = Insights.parse(raw, body, now, zone)

    @Test fun slotRange() {
        val e = parse(
            "title: Technician visit\nwords: 14-Dec between 4-6 PM\ndate: 2026-12-14\ntime: 16:00",
            "Your technician visit is on 14-Dec between 4-6 PM. Ref XY12",
        )!!
        assertEquals(at(2026, 12, 14, 16), e.start); assertFalse(e.allDay)
    }

    @Test fun quoteNotInMessageIsAGuess() = assertNull(
        parse("title: Dinner\nwords: Friday at 8 pm\ndate: 2026-12-11\ntime: 20:00", "See you soon, let me know when you're free")
    )

    @Test fun inventedTimeIsDropped() {
        val e = parse("title: Renewal\nwords: 15 Dec\ndate: 2026-12-15\ntime: 09:00", "Your plan renews on 15 Dec. Thank you")!!
        assertEquals(at(2026, 12, 15), e.start); assertTrue(e.allDay)
    }

    @Test fun rulesReadTheQuoteOverTheModel() {
        // The model got am/pm wrong; the quote says 7:30 pm.
        val e = parse("title: Movie\nwords: today at 7:30 pm\ndate: 2026-12-08\ntime: 07:30", "Movie today at 7:30 pm, screen 2")!!
        assertEquals(at(2026, 12, 8, 19, 30), e.start)
    }

    @Test fun wordsTheRulesDontKnow() {
        // "evening" has no digits: the model's time stands, as the quote says one.
        val e = parse("title: Party\nwords: Saturday evening\ndate: 2026-12-12\ntime: 18:00", "Party at mine Saturday evening, bring snacks")!!
        assertEquals(at(2026, 12, 12, 18), e.start)
    }

    @Test fun hourWithoutAmPm() {
        val e = parse("title: Coffee\nwords: tomorrow at 5\ndate: 2026-12-09\ntime: 17:00", "Can we meet tomorrow at 5 for coffee?")!!
        assertEquals(at(2026, 12, 9, 17), e.start)
        // A number that isn't the hour doesn't make a time.
        val f = parse("title: Coffee\nwords: tomorrow, table for 4\ndate: 2026-12-09\ntime: 19:00", "Booked tomorrow, table for 4")!!
        assertTrue(f.allDay)
    }

    @Test fun punctuationAsideIsQuoted() {
        assertTrue(Insights.quoted("14 Dec, 4 PM", "Delivery on 14 Dec 4 PM"))
        assertFalse(Insights.quoted("15 Dec 4 PM", "Delivery on 14 Dec 4 PM"))
    }

    @Test fun noneAndNonsense() {
        assertNull(parse("none", "Rs 500 paid to a shop"))
        assertNull(parse("title: Old\nwords: 2019-01-05\ndate: 2019-01-05\ntime: none", "Account opened 2019-01-05"))
    }
}
