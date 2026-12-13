package org.jusapps.jusms.finance

import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/** Amounts as people read them: the currency's symbol and grouping, no ".00". */
object Money {
    fun format(amount: Double, currency: String, signed: Boolean = false, direction: Direction? = null): String {
        // Indian grouping (1,00,000) for rupees; the phone's own otherwise.
        val locale = if (currency == "INR") Locale("en", "IN") else Locale.getDefault()
        val f = NumberFormat.getCurrencyInstance(locale).apply {
            runCatching { this.currency = Currency.getInstance(currency) }
            val whole = kotlin.math.abs(amount - Math.rint(amount)) < 0.005
            minimumFractionDigits = if (whole) 0 else 2
            maximumFractionDigits = if (whole) 0 else 2
        }
        val s = f.format(kotlin.math.abs(amount))
        return when {
            !signed -> s
            direction == Direction.CREDIT -> "+$s"
            else -> "−$s"
        }
    }

    /** Short form for charts and tight spots: ₹1.2L, ₹45K, $3.4M. */
    fun short(amount: Double, currency: String): String {
        val symbol = runCatching { Currency.getInstance(currency).getSymbol(if (currency == "INR") Locale("en", "IN") else Locale.getDefault()) }.getOrDefault(currency)
        val a = kotlin.math.abs(amount)
        fun one(v: Double) = if (v >= 100) "%.0f".format(v) else "%.1f".format(v).removeSuffix(".0")
        return symbol + when {
            currency == "INR" && a >= 1e7 -> one(a / 1e7) + "Cr"
            currency == "INR" && a >= 1e5 -> one(a / 1e5) + "L"
            a >= 1e6 -> one(a / 1e6) + "M"
            a >= 1e3 -> one(a / 1e3) + "K"
            else -> "%.0f".format(a)
        }
    }
}
