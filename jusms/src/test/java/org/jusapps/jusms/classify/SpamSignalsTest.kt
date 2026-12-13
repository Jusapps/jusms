package org.jusapps.jusms.classify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpamSignalsTest {
    private fun scam(sender: String, body: String, home: String? = "91") = SpamSignals.analyze(sender, body, false, home)
    private fun verdict(sender: String, body: String) = RuleClassifier.classify(sender, body, false, false, "91").category

    @Test fun scams() {
        val cases = listOf(
            "+919876501234" to "Dear customer your SBI account will be blocked today. Update KYC now: http://sbi-kyc-update.xyz/login",
            "+919812345678" to "Your electricity connection will be disconnected tonight at 9.30 pm. Please contact our officer 9876543210 immediately.",
            "+12025550143" to "USPS: Your package could not be delivered due to incomplete address. Update here: https://usps.redeliver-help.top/track",
            "+639171234567" to "Part time job! Earn Rs 5000 daily by liking YouTube videos. Contact https://wa.me/639171234567",
            "+919900112233" to "Congratulations! You have won Rs 25,00,000 in KBC lucky draw. Claim now bit.ly/3kbcwin",
            "+447700900123" to "Hi Mum, my phone broke, this is my new number. Can you text me on WhatsApp?",
            "+918877665544" to "Your HDFC credit card reward points expire today. Redeem: http://hdfc-rewards.in/r and install app http://hdfc-rewards.in/app.apk",
            "+919811122233" to "Bank officer here. Please share the OTP received on your mobile to stop the unauthorised transaction.",
        )
        cases.forEach { (sender, body) ->
            val r = scam(sender, body)
            println("%.2f %s  %s".format(r.score, r.reasons, body.take(50)))
            assertTrue("should be likely: $body -> ${r.score} ${r.reasons}", r.likely)
            assertEquals(body, "Spam", verdict(sender, body))
        }
    }

    @Test fun genuineMessagesAreNotFlagged() {
        val cases = listOf(
            "AX-HDFCBK-S" to "Rs 1,200.00 debited from a/c XX4321 on 01-12 to VPA swiggy@icici. Not you? Call 18002586161. Never share your OTP or PIN.",
            "JD-JIONET-S" to "Dear Customer, 768322 is your one time password (OTP). Please enter the OTP to proceed. Do not share it with anyone.",
            "AMAZON" to "Your order 402-1234567-7654321 has shipped. Track: https://amzn.in/d/abc123",
            "VM-PAYTMB-P" to "Get flat 10% cashback on electricity bill payment. Use code BILL10. T&C apply. https://p.paytm.me/xCTH/abc",
            "+919876543210" to "Running late, will reach by 8. Order food if you're hungry",
            "+14155550123" to "Hey! Here's the link to the photos from Saturday https://photos.app.goo.gl/AbC123",
            "Google" to "G-482913 is your Google verification code. Don't share it with anyone.",
            "+12025550100" to "Your Chase card payment of \$45.20 is due tomorrow. Pay at chase.com/pay",
        )
        cases.forEach { (sender, body) ->
            val r = scam(sender, body)
            println("%.2f %s  %s".format(r.score, r.reasons, body.take(50)))
            assertFalse("should not be likely: $body -> ${r.score} ${r.reasons}", r.likely)
            assertTrue(body, verdict(sender, body) != "Spam")
        }
    }

    @Test fun contactsAreNeverFlagged() =
        assertEquals(0f, SpamSignals.analyze("+919876501234", "KYC pending, account will be blocked http://sbi-kyc.xyz", true, "91").score)

    @Test fun brandLookalikes() {
        assertTrue(scam("+919000000000", "Login at https://amazon-refund.in/claim").reasons.any { "AMAZON" in it })
        assertFalse(scam("+919000000000", "Pay with https://pay.google.com/x").reasons.any { "imitating" in it })
        assertFalse(scam("+919000000000", "See https://www.hdfcbank.com/personal").reasons.any { "imitating" in it })
    }
}
