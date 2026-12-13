package org.jusapps.jusms.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class QueryParserTest {
    // 15 Mar 2026, noon local time.
    private val now = Calendar.getInstance().apply { set(2026, Calendar.MARCH, 15, 12, 0, 0) }.timeInMillis

    @Test fun categoryAndDateAreFiltersNotWords() {
        val q = QueryParser.parse("amazon orders last month", now)
        assertEquals(listOf("amazon"), q.words)
        assertTrue("Deliveries" in q.categories)
        assertNotNull(q.since)
        assertNotNull(q.until)
        val start = Calendar.getInstance().apply { timeInMillis = q.since!! }
        assertEquals(Calendar.FEBRUARY, start.get(Calendar.MONTH))
    }

    @Test fun amounts() {
        assertEquals(500.0, QueryParser.parse("payments over 500", now).minAmount!!, 0.01)
        assertEquals(2000.0, QueryParser.parse("under 2k", now).maxAmount!!, 0.01)
        assertEquals(1234.56, QueryParser.amount("1.234,56", null)!!, 0.001)
        assertEquals(1234.56, QueryParser.amount("1,234.56", null)!!, 0.001)
        assertEquals(150000.0, QueryParser.amount("1,50,000", null)!!, 0.001)
    }

    @Test fun fillerWordsAreDropped() {
        val q = QueryParser.parse("how many messages did I get from the bank", now)
        assertTrue(q.words.none { it in setOf("how", "many", "messages", "did", "i", "get", "the") })
    }

    @Test fun quotedPhrase() {
        val q = QueryParser.parse("\"out for delivery\" today", now)
        assertEquals(listOf("out for delivery"), q.phrases)
        assertNotNull(q.since)
    }

    @Test fun multilingualCategories() {
        assertTrue("Transactions" in QueryParser.parse("pagos de marzo", now).categories)
        assertTrue("OTP" in QueryParser.parse("验证码", now).categories)
        assertTrue("Transactions" in QueryParser.parse("भुगतान", now).categories)
        assertTrue("OTP" in QueryParser.parse("código", now).categories)
    }

    @Test fun plainWordsStayWords() {
        val q = QueryParser.parse("swiggy", now)
        assertEquals(listOf("swiggy"), q.words)
        assertTrue(q.categories.isEmpty())
        assertNull(q.since)
    }

    @Test fun editDistance() {
        assertEquals(1, Searcher.editDistance("amazn", "amazon", 2))
        assertEquals(2, Searcher.editDistance("flipkrat", "flipkart", 2))
        assertNull(Searcher.editDistance("paytm", "amazon", 2))
    }
}
