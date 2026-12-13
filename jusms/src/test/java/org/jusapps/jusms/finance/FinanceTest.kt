package org.jusapps.jusms.finance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class FinanceTest {
    private val zone = TimeZone.getTimeZone("Asia/Kolkata")
    private fun at(y: Int, m: Int, d: Int, h: Int = 10) = Calendar.getInstance(zone).apply { clear(); set(y, m - 1, d, h, 0) }.timeInMillis
    private val now = at(2026, 12, 12)
    private fun txn(sender: String, body: String) = Ledger.parse("sms:1", now, sender, body)

    @Test fun cardSpend() {
        val t = txn("AX-AXISBK-S", "Spent INR 512.40 using Axis Bank Card no. XX9012 on 09-12-26 11:20:05 IST at AMAZON PAY IN. Avl Limit: INR 1,50,000.00. Not you? SMS BLOCK 9012 to 919000000000")!!
        assertEquals(Direction.DEBIT, t.direction); assertEquals(512.40, t.amount, 0.001); assertEquals("INR", t.currency)
        assertEquals("Axis Bank", t.bank); assertEquals("9012", t.account); assertEquals("AMAZON PAY IN", t.merchant)
        assertEquals(150000.0, t.balance!!, 0.01); assertTrue(t.balanceIsLimit); assertEquals("Card", t.mode)
    }

    @Test fun upiDebitWithBalance() {
        val t = txn("JD-HDFCBK-S", "Rs.250.00 debited from A/c **1234 on 10-12-26 to VPA zomato@hdfcbank (UPI Ref No 634112345678). Avl Bal Rs.9,876.50. Not you? Call 18002586161")!!
        assertEquals(Direction.DEBIT, t.direction); assertEquals(250.0, t.amount, 0.001); assertEquals("1234", t.account)
        assertEquals("ZOMATO", t.merchant); assertEquals("UPI", t.mode); assertEquals(SpendCategories.FOOD, t.category)
        assertEquals(9876.5, t.balance!!, 0.01); assertEquals("HDFC Bank", t.bank)
    }

    @Test fun creditAndSalary() {
        val t = txn("VM-ICICIB-S", "Dear Customer, Acct XX5678 is credited with INR 85,000.00 on 01-Dec-26 by NEFT from ACME PVT LTD SALARY DEC. Avl bal INR 1,02,340.11")!!
        assertEquals(Direction.CREDIT, t.direction); assertEquals(85000.0, t.amount, 0.001); assertEquals(SpendCategories.SALARY, t.category)
    }

    @Test fun cashback() {
        val t = txn("AX-AXISBK-S", "Congratulations! INR 250 cashback has been credited to your Axis Bank Credit Card no. XX9012 for NOV'26 spends.")!!
        assertEquals(Direction.CREDIT, t.direction); assertEquals(250.0, t.amount, 0.001); assertEquals(SpendCategories.REFUNDS, t.category)
    }

    @Test fun atmWithdrawal() {
        val t = txn("AD-SBIINB-S", "Rs 2000 withdrawn at ATM S1AW000123 from A/c XX9012 on 05Dec26. Avl Bal Rs 15000.")!!
        assertEquals(SpendCategories.CASH, t.category); assertEquals("SBI", t.bank)
    }

    @Test fun usdCard() {
        val t = txn("+18885551234", "Chase: You made a \$42.17 transaction with STARBUCKS on card ending in 1111.")!!
        assertEquals("USD", t.currency); assertEquals(42.17, t.amount, 0.001); assertEquals(SpendCategories.FOOD, t.category)
    }

    @Test fun notTransactions() {
        listOf(
            "Your OTP for transaction of Rs.1,250.00 at AMAZON is 482913. Do not share it with anyone.",
            "Rs 500 will be debited from your account on 15-12-26 towards your SIP.",
            "Your payment of Rs 300 to SWIGGY failed. Any amount debited will be refunded.",
            "Total amount due Rs 12,400. Minimum due Rs 620. Due date 22-Dec-26.",
            "RAHUL has requested money from you. Rs 300 request on UPI.",
            "Get Rs 100 cashback on your first bill payment! Apply now.",
        ).forEach { assertNull(it, txn("AX-EXMBNK-S", it)) }
    }

    @Test fun dedupeBankAndApp() {
        val a = Ledger.parse("sms:1", now, "JD-HDFCBK-S", "Rs.250.00 debited from A/c **1234 to VPA zomato@hdfcbank (UPI Ref No 634112345678).")!!
        val b = Ledger.parse("sms:2", now + 60_000, "AD-PHONPE-S", "Paid Rs.250 to Zomato from HDFC Bank a/c XX1234. UPI Ref 634112345678")!!
        assertEquals(1, Ledger.dedupe(listOf(a, b)).size)
        val c = Ledger.parse("sms:3", now + 3 * 3_600_000, "JD-HDFCBK-S", "Rs.250.00 debited from A/c **1234 to VPA zomato@hdfcbank (UPI Ref No 634112349999).")!!
        assertEquals(2, Ledger.dedupe(listOf(a, c)).size)
    }

    private fun due(body: String, sender: String = "AD-AIRTEL-S", at: Long = now) = Dues.parse("sms:9", 1, at, sender, body, null, zone)

    @Test fun dueDates() {
        val a = due("Your Airtel bill of Rs 558.14 is due on 22-Dec-2026. Pay now at airtel.in/pay")!!
        assertEquals(558.14, a.amount!!, 0.001); assertEquals(at(2026, 12, 22, 0), a.dueAt); assertEquals("Airtel", a.biller)
        val b = due("Credit card statement: Total amount due Rs 12,400.00, minimum due Rs 620.00. Pay by 05/01/2027.", "AX-AXISBK-S")!!
        assertEquals(12400.0, b.amount!!, 0.01); assertEquals(620.0, b.minimum!!, 0.01); assertEquals(at(2027, 1, 5, 0), b.dueAt)
        val c = due("Your broadband bill of Rs 799 is due in 10 days. Avoid late fees.")!!
        assertEquals(at(2026, 12, 22, 0), c.dueAt)
        val d = due("Your Netflix subscription expires tomorrow. Renew to keep watching.")!!
        assertEquals(at(2026, 12, 13, 0), d.dueAt)
    }

    @Test fun notDues() {
        assertNull(due("Thank you for your payment of Rs 558.14. Your bill is paid."))
        assertNull(due("Flat 50% off on all orders! Offer valid till 31-Dec. Shop now."))
        assertNull(due("Hi, are we still on for dinner tomorrow?", "+919876543210"))
    }

    @Test fun paidAndOverdue() {
        val bill = due("Your Airtel bill of Rs 558.14 is due on 22-Dec-2026.", at = at(2026, 12, 2))!!
        val reminder = due("Reminder: Airtel bill of Rs 558.14 due on 22-Dec-26.", at = at(2026, 12, 18))!!
        val paidLater = listOf("Airtel" to ("sms:20" to at(2026, 12, 19)))
        val list = Dues.combine(listOf(bill, reminder), paidLater, emptyList(), now, zone)
        assertEquals(1, list.size); assertEquals(DueStatus.PAID, list[0].status)
        val unpaid = Dues.combine(listOf(bill), emptyList(), emptyList(), at(2026, 12, 24), zone)
        assertEquals(DueStatus.OVERDUE, unpaid[0].status)
        val debit = Ledger.parse("sms:30", at(2026, 12, 20), "JD-HDFCBK-S", "Rs.558.14 debited from A/c **1234 to AIRTEL PAYMENTS on 20-12-26.")!!
        assertEquals(DueStatus.PAID, Dues.combine(listOf(bill), emptyList(), listOf(debit), now, zone)[0].status)
    }
}
