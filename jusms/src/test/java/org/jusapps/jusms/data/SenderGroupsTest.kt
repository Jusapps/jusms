package org.jusapps.jusms.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SenderGroupsTest {
    @Test fun dltVariantsShareAKey() {
        assertEquals("JIONET", senderKey("JD-JIONET-S"))
        assertEquals("JIONET", senderKey("JE-JIONET-S"))
        assertEquals("JIONET", senderKey("jm-jionet-t"))
        assertEquals("AMAZON", senderKey("AMAZON"))
        assertEquals("24273", senderKey("24273"))
        assertNull(senderKey("+919876543210"))
    }

    @Test fun suggestsCompanies() {
        val s = SenderGroups.suggest(listOf("JIONET", "JIOSVC", "JIOFBR", "JIOPAY", "AIRSLF", "AIRTEL", "HDFCBK", "AMAZON"), emptySet(), emptySet())
        assertEquals("JIO", s.first().prefix)
        assertEquals("Jio", s.first().name)
        assertEquals(listOf("JIOFBR", "JIONET", "JIOPAY", "JIOSVC"), s.first().keys)
        assertTrue(s.any { it.prefix == "AIR" })
        assertTrue(s.none { "HDFCBK" in it.keys || "AMAZON" in it.keys })
    }

    @Test fun skipsGroupedAndDismissed() {
        val keys = listOf("JIONET", "JIOSVC", "AIRSLF", "AIRTEL")
        assertTrue(SenderGroups.suggest(keys, setOf("JIONET"), setOf("AIR")).isEmpty())
    }

    @Test fun namesFromMessages() {
        assertEquals("Jio", SenderGroups.nameFromMessages("JIO", listOf("Thank you, Team Jio", "Your JioHome plan", "Jio recharge done")))
        assertEquals("Airtel", SenderGroups.nameFromMessages("AIR", listOf("Just open Airtel app", "Airtel Xstream offer", "Pay your bill")))
        assertNull(SenderGroups.nameFromMessages("HDF", listOf("Your account was debited")))
    }

    @Test fun templates() {
        assertTrue(SenderGroups.similar(
            "Dear Customer, 768322 is your one time password (OTP). Please enter the OTP to proceed.",
            "Dear Customer, 414796 is your one time password (OTP). Please enter the OTP to proceed.",
        ))
        assertTrue(SenderGroups.similar(
            "Rs 239 recharge successful on 9876543210. Validity till 12-01-2027. Ref RCH8811.",
            "Rs 299 recharge successful on 9876543210. Validity till 03-02-2027. Ref RCH9930.",
        ))
        assertFalse(SenderGroups.similar("Your order has shipped", "Your order has shipped"))
        assertFalse(SenderGroups.similar(
            "Dear Customer, 768322 is your one time password (OTP). Please enter the OTP to proceed.",
            "Dear Customer, your bill of Rs 499 is due on 12-12. Pay now to avoid late fee charges.",
        ))
    }
}
