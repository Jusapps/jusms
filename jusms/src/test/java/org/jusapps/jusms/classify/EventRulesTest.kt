package org.jusapps.jusms.classify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class EventRulesTest {
    private val zone = TimeZone.getTimeZone("Asia/Kolkata")
    // Tuesday 8 Dec 2026, 10:00.
    private val now = Calendar.getInstance(zone).apply { clear(); set(2026, 11, 8, 10, 0) }.timeInMillis
    private fun find(s: String) = EventRules.find(s, now, zone)

    @Test fun pickupDayMonthAndTime() =
        assertEquals(EventRules.When(2026, 12, 7, 9 * 60 + 1), find("Your pick up on 07-Dec has been scheduled for 09:01. Vehicle details will be sent 15 mins before trip."))

    @Test fun drop24h() = assertEquals(EventRules.When(2026, 12, 7, 16 * 60 + 30), find("Your drop on 07-Dec has been scheduled for 16:30."))

    @Test fun monthDayWithYearAndPm() = assertEquals(EventRules.When(2027, 1, 5, 15 * 60), find("Appointment on Jan 5, 2027 at 3 pm"))

    @Test fun januaryWithoutYearIsNext() = assertEquals(2027, find("Renewal due 5 Jan")?.year)

    @Test fun dayMonthWordsAndAmPm() = assertEquals(EventRules.When(2026, 12, 20, 9 * 60 + 30), find("See you on 20th December at 9:30 am"))

    @Test fun numericDayFirst() = assertEquals(EventRules.When(2026, 12, 12, null), find("Bill due by 12/12/2026"))

    @Test fun iso() = assertEquals(EventRules.When(2026, 12, 5, null), find("payment on 2026-12-05 is successful"))

    @Test fun tomorrow() = assertEquals(EventRules.When(2026, 12, 9, 18 * 60), find("Dinner tomorrow at 6 pm?"))

    @Test fun weekday() = assertEquals(EventRules.When(2026, 12, 11, null), find("Let's meet on Friday"))

    @Test fun timeAloneIsToday() = assertEquals(EventRules.When(2026, 12, 8, 17 * 60 + 30), find("Meeting at 5:30 pm, conference room B"))

    @Test fun timeAloneAlreadyPastIsNothing() = assertNull(find("Your table was ready at 9 am"))

    @Test fun bareClockAfterAt() = assertEquals(EventRules.When(2026, 12, 8, 14 * 60 + 15), find("Doctor's appointment at 14:15"))

    @Test fun militaryHours() = assertEquals(EventRules.When(2026, 12, 9, 18 * 60 + 30), find("Reporting tomorrow 1830 hrs at gate 2"))

    @Test fun rangeTakesItsStart() = assertEquals(EventRules.When(2026, 12, 10, 10 * 60), find("Technician visit on 10 Dec between 10-12 pm"))

    @Test fun pastBookingDateThenFutureShow() =
        assertEquals(EventRules.When(2026, 12, 15, 19 * 60), find("Booked on 01 Dec 11:02 am. Your show is on 15 Dec at 7:00 pm, screen 3"))

    @Test fun ordinalOfMonth() = assertEquals(EventRules.When(2026, 12, 20, 11 * 60), find("Interview on the 20th of December, 11 am"))

    @Test fun noonAndTonight() {
        assertEquals(EventRules.When(2026, 12, 8, 12 * 60), find("Lunch today at noon"))
        assertEquals(EventRules.When(2026, 12, 8, 20 * 60), find("Call me tonight"))
    }

    @Test fun wordsThatLookLikeMonthsOrDays() {
        assertNull(find("You got 5 marks more than last time"))
        assertNull(find("We sat there for 3 decisions"))
    }

    @Test fun amountsAndCodesAreNotDates() {
        assertNull(find("Rs.1.50 debited. OTP 4821"))
        assertNull(find("Your OTP is 482913"))
    }
}
