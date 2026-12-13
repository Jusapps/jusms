package org.jusapps.jusms.classify

import org.jusapps.jusms.data.normalizeAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleClassifierTest {
    @Test
    fun globalSamples() {
        val wrong = ArrayList<String>()
        GlobalSamples.all.forEach { s ->
            val v = RuleClassifier.classify(s.sender, s.body, s.contact, outgoing = false)
            val ok = v.category == s.expected
            println("%-5s %-13s -> %-12s %3d%%  %s".format(if (ok) "ok" else "MISS", s.expected, v.category, (v.confidence * 100).toInt(), s.body.take(60)))
            if (!ok) wrong += "${s.sender}: expected ${s.expected}, got ${v.category}"
        }
        assertTrue("Wrong:\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test
    fun debitAlertMentioningOtpIsNotOtp() {
        val v = RuleClassifier.classify(
            "AX-HDFCBK-S",
            "Rs 1,200.00 spent on card XX4321 at SWIGGY on 01-12. Avl bal Rs 9,876. Never share your OTP or PIN.",
            isContact = false, outgoing = false,
        )
        assertEquals("Transactions", v.category)
    }

    @Test
    fun senderKeys() {
        assertEquals("HDFCBK", normalizeAddress("VM-HDFCBK-S"))
        assertEquals("HDFCBK", normalizeAddress("AD-HDFCBK"))
        assertEquals("AMAZON", normalizeAddress("AMAZON"))
        assertEquals(normalizeAddress("+44 7700 900123"), normalizeAddress("07700900123"))
        assertEquals(normalizeAddress("+33 6 12 34 56 78"), normalizeAddress("0612345678"))
        assertEquals(normalizeAddress("+919876543210"), normalizeAddress("9876543210"))
    }

    @Test
    fun registeredBankTextsAreNotSpam() {
        val bank = listOf(
            "Spent INR 512.40 using Axis Bank Card XX9012 on 09-12-26 at AMAZON PAY. Avl limit INR 150,000. Not you? SMS BLOCK 9012 to 919000000000",
            "Dear Customer, your KYC is pending. Please update it at the nearest branch to avoid your account being restricted. - Example Bank",
            "Your account will be blocked for debits if PAN is not linked by 31-12-2026. Link at https://examplebank.in/pan",
            "Rs.200.00 debited from A/c XX1234 for UPI txn. Ref 123456789012. Not you? Call 18001234 to block.",
        )
        bank.forEach { body ->
            val v = RuleClassifier.classify("AX-EXMBNK-S", body, isContact = false, outgoing = false)
            assertTrue("Registered sender called spam: $body", v.category != "Spam")
        }
        assertTrue(RuleClassifier.isRegisteredSender("JD-ICICIT-S"))
        assertTrue(RuleClassifier.isRegisteredSender("VM-GOVTIN-G"))
        assertTrue(!RuleClassifier.isRegisteredSender("VM-SHOPPR-P"))
        assertTrue(!RuleClassifier.isRegisteredSender("+919876543210"))
    }

    @Test
    fun scamsFromNumbersStillSpam() {
        val v = RuleClassifier.classify("+919876543210", "Your bank account will be suspended today. Verify your details at secure-bank-login.co", false, false)
        assertEquals("Spam", v.category)
    }

    @Test
    fun modelSpamNeedsBacking() {
        // A plain bank debit from a registered ID: the model's Spam doesn't stand.
        assertTrue(!AiClassifier.spamAllowed("AX-EXMBNK-S", "Rs 500 debited from A/c XX1234 on 01-12. Avl bal Rs 9,000.", false))
        // From an unknown number the model may say Spam.
        assertTrue(AiClassifier.spamAllowed("+15551234567", "Hello there", false))
    }
}
