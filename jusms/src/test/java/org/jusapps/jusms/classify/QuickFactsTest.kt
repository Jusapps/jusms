package org.jusapps.jusms.classify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickFactsTest {
    private val now = 1_000_000_000L
    private fun msg(i: Int, body: String, ago: Long = i * 60_000L, outgoing: Boolean = false) =
        QuickFacts.Msg("sms:$i", body, now - ago, outgoing, null)
    private fun facts(vararg m: QuickFacts.Msg, code: (QuickFacts.Msg) -> String? = { null }) =
        QuickFacts.find(m.toList(), now, code).associateBy { it.kind }

    @Test fun debitAndBalanceFromBankSms() {
        val f = facts(msg(1, "Rs. 512.00 debited from Airtel Payments Bank a/c Txn ID 634100001111 Bal:4321.50 Call 180023400 for help"))
        assertEquals("Debited Rs. 512.00", f[QuickFacts.Kind.Debit]?.text)
        assertEquals("Balance 4321.50", f[QuickFacts.Kind.Balance]?.text)
    }

    @Test fun creditIsNotDebit() {
        val f = facts(msg(1, "Airtel Payments Bank a/c is credited with Rs.250.00. Txn ID: 765500002222."))
        assertEquals("Credited Rs.250.00", f[QuickFacts.Kind.Credit]?.text)
        assertNull(f[QuickFacts.Kind.Debit])
    }

    @Test fun cardSpendAndLimit() {
        val f = facts(msg(1, "Spent INR 318.25 using Axis Bank Credit Card no. XX9012 on 07-12-26 18:05:31 IST at WWWBIGBASKE. Avl limit: INR 120000.00."))
        assertEquals("Debited INR 318.25", f[QuickFacts.Kind.Debit]?.text)
        assertEquals("Limit INR 120000.00", f[QuickFacts.Kind.Balance]?.text)
    }

    @Test fun newestWinsPerKind() {
        val f = facts(
            msg(1, "Rs.100 debited from a/c"),
            msg(5, "Rs.900 debited from a/c"),
        )
        assertEquals("Debited Rs.100", f[QuickFacts.Kind.Debit]?.text)
        assertEquals("sms:1", f[QuickFacts.Kind.Debit]?.key)
    }

    @Test fun billDueWithDate() {
        val f = facts(msg(1, "Your electricity bill of Rs 1,250.00 is due on 15-Dec. Pay now to avoid late fee."))
        assertEquals("Due Rs 1,250.00 by 15-Dec", f[QuickFacts.Kind.Due]?.text)
        assertNull(f[QuickFacts.Kind.Debit])
    }

    @Test fun otherCurrencies() {
        val f = facts(msg(1, "You paid $12.50 at Starbucks. Available balance: $230.10"))
        assertEquals("Debited $12.50", f[QuickFacts.Kind.Debit]?.text)
        assertEquals("Balance $230.10", f[QuickFacts.Kind.Balance]?.text)
    }

    @Test fun failedPaymentIsNoDebit() {
        assertNull(facts(msg(1, "Payment of Rs 500 debited failed and will be reversed"))[QuickFacts.Kind.Debit])
    }

    @Test fun codeOnlyWhileFresh() {
        val code: (QuickFacts.Msg) -> String? = { "380246" }
        assertEquals("Code 380246", facts(msg(1, "380246 is your OTP"), code = code)[QuickFacts.Kind.Code]?.text)
        assertNull(facts(msg(1, "380246 is your OTP", ago = 30 * 60_000L), code = code)[QuickFacts.Kind.Code])
    }

    @Test fun deliveryStatusAndOutgoingIgnored() {
        val f = facts(
            msg(1, "Rs.50 debited", outgoing = true),
            msg(2, "Your order has been shipped and is in transit"),
        )
        assertEquals("Shipped", f[QuickFacts.Kind.Delivery]?.text)
        assertNull(f[QuickFacts.Kind.Debit])
    }
}
