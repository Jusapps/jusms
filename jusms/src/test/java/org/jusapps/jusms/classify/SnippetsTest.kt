package org.jusapps.jusms.classify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnippetsTest {
    private fun values(body: String, category: String? = null) =
        Snippets.find(body, category).map { "${it.label}:${it.value}" }

    @Test fun otpCodes() {
        assertEquals("482913", RuleClassifier.otpCode("482913 is your OTP for login. Do not share."))
        assertEquals("583920", RuleClassifier.otpCode("G-583920 es tu código de verificación de Google."))
        assertEquals("482913", RuleClassifier.otpCode("Your OTP for transaction of INR 5,000.00 at AMAZON is 482913."))
        assertEquals("482913", RuleClassifier.otpCode("【淘宝】验证码 482913，5分钟内有效"))
        assertEquals("4821", RuleClassifier.otpCode("Ваш код подтверждения: 4821."))
    }

    @Test fun upiReference() {
        val v = values("INR 2,500.00 debited from A/c XX1234 on 05-12-26 to VPA abc@okaxis. UPI Ref 123456789012. Not you? Call 18002586161.", "Transactions")
        assertTrue(v.toString(), "Ref:123456789012" in v)
        assertTrue(v.toString(), v.none { it.endsWith("XX1234") })
    }

    @Test fun orderTrackingPnr() {
        assertTrue("Order:402-1234567-7654321" in values("Your order 402-1234567-7654321 has shipped.", "Deliveries"))
        assertTrue("Tracking:1Z999AA10123456784" in values("Tracking number: 1Z999AA10123456784", "Deliveries"))
        assertTrue("PNR:4521367890" in values("PNR 4521367890, Train 12627, Coach S4, Seat 32", "Deliveries"))
        assertTrue("Booking:ABC123" in values("Booking ref: ABC123. Flight AI 101 departs 08:40.", "Deliveries"))
    }

    @Test fun couponsAndLinks() {
        val v = values("Flash sale! Use code SAVE50 for 50% off. Shop at zara.com/in/sale", "Promotions")
        assertTrue(v.toString(), "Coupon:SAVE50" in v)
        assertTrue(v.toString(), v.any { it.startsWith("Link:zara.com/in/sale") })
    }

    @Test fun noLinksForSpam() {
        val v = values("USPS: Your package is on hold. Update here: usps-redelivery.top/abc", "Spam")
        assertTrue(v.toString(), v.none { it.startsWith("Link") })
    }

    @Test fun otpWordings() {
        assertEquals("Code:551093", values("Dear Customer, 551093 is the OTP to verify your number.", "OTP").first())
        assertEquals("Code:482913", values("G-482913 is your Google verification code.", "OTP").first())
        assertEquals("Code:384756", values("384756 is your Acme Bank verification code.", "OTP").first())
    }

    @Test fun plainChatHasNothing() {
        assertEquals(emptyList<String>(), values("Hey, are we still on for dinner tonight?", "Personal"))
    }
}
