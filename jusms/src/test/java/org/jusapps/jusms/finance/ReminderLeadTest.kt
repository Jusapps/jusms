package org.jusapps.jusms.finance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderLeadTest {
    private val min = 60_000L
    private val now = 1_000_000_000_000L

    @Test fun leadAheadIsKept() = assertEquals(now + 30 * min to 30, ReminderSuggest.at(now + 60 * min, 30, now))

    @Test fun leadGoneFallsBackToShorter() = assertEquals(now + 5 * min to 15, ReminderSuggest.at(now + 20 * min, 30, now))

    @Test fun atTheTimeAsLastResort() = assertEquals(now + 3 * min to 0, ReminderSuggest.at(now + 3 * min, 30, now))

    @Test fun pastEventIsNothing() = assertNull(ReminderSuggest.at(now - min, 30, now))

    @Test fun labels() {
        assertEquals("At the time", ReminderSuggest.leadLabel(0))
        assertEquals("15 min before", ReminderSuggest.leadLabel(15))
        assertEquals("1 hour before", ReminderSuggest.leadLabel(60))
        assertEquals("2 hours before", ReminderSuggest.leadLabel(120))
    }
}
