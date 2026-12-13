package org.jusapps.jusms.finance

import org.jusapps.jusms.classify.RuleClassifier

/*
 * Money read from bank, card and wallet texts, on the phone: every debit
 * and credit as a ledger entry with its account, merchant, payment mode and
 * spending category. Rules only: instant, exact and the same every time.
 */

enum class Direction { DEBIT, CREDIT }

data class Txn(
    /** The message's "kind:id". */
    val key: String,
    val at: Long,
    val amount: Double,
    /** ISO code: "INR", "USD"… */
    val currency: String,
    val direction: Direction,
    /** The bank, card issuer or wallet ("Axis Bank"), from the sender. */
    val bank: String,
    /** Last digits of the account or card ("9012"), if stated. */
    val account: String?,
    /** Who was paid or who paid ("AMAZON PAY"), if stated. */
    val merchant: String?,
    val mode: String?,
    /** The balance or available limit after it, if stated. */
    val balance: Double?,
    val balanceIsLimit: Boolean,
    val ref: String?,
    val category: String,
    val sender: String,
)

object Ledger {
    private const val CUR = "(rs\\.?|inr|₹|\\$|usd|€|eur|£|gbp|aed|sar|sgd|¥|jpy|php|idr|rp|myr|rm|ngn|₦|kes|ksh|zar|r\\$|brl|mxn|cad|aud)"
    private const val NUM = "(\\d[\\d,]*(?:\\.\\d{1,2})?)"
    private val amount = Regex("(?i)(?<![a-z])(?:$CUR\\s?$NUM|$NUM\\s?$CUR(?![a-z]))")

    private val debitWord = Regex("(?i)\\b(debited|spent|paid|withdrawn|withdrawal|sent|deducted|charged|purchase[d]?|transferred|dr\\b|debit(?:ed)? (?:of|for|by)|made an? .{0,24}?(?:transaction|purchase|payment))")
    private val creditWord = Regex("(?i)\\b(credited|received|refund(?:ed)?|deposited|cashback (?:of|credited)|cr\\b|reversed|reversal)")
    // Not money that moved: future, requests, failures, statements, offers.
    // (Codes are caught by the OTP rule; "never share your OTP" in a debit alert is fine.)
    private val notDone = Regex(
        "(?i)\\b(will be (?:debited|credited|charged)|to be (?:debited|charged)|is due|due (?:on|by|date)|payable|minimum (?:amount )?due|" +
            "total (?:amount )?due|statement (?:for|of|generated|is ready)|has requested|requested money|collect request|request (?:of|for) (?:rs|inr|₹)|" +
            "failed|declined|unsuccessful|could not be|not processed|insufficient|mandate (?:registered|created)|auto-?pay (?:is )?(?:set|scheduled|registered)|" +
            "get (?:rs|inr|₹|\\$)|win |eligible for|pre-?approved|apply now|limit (?:increased|enhanced) to)\\b",
    )
    private val balanceWord = Regex("(?i)(avl\\.?\\s*bal(?:ance)?|available\\s+bal(?:ance)?|a/c\\s+bal(?:ance)?|\\bbal(?:ance)?|avl\\.?\\s*(?:credit\\s+)?limit|available\\s+(?:credit\\s+)?limit)\\s*(?:is|:|-|of|rs|inr)?[\\s.:]*")
    private val accountRx = Regex(
        "(?i)(?:a/c|acct|account|card|ac|a/c no\\.?|account no\\.?|card no\\.?|ending|wallet)\\s*(?:no\\.?\\s*)?(?:ending\\s*(?:with|in)?\\s*)?[x*•.]*\\s*([x*•]{0,8}\\d{3,6})\\b",
    )
    private val maskedRx = Regex("(?i)\\b[x*]{2,}(\\d{3,6})\\b")
    private val refRx = Regex("(?i)\\b(?:ref(?:erence)?\\.?\\s*(?:no\\.?|number|#)?|txn\\s*(?:id|no\\.?)?|utr\\s*(?:no\\.?)?|rrn)\\s*[:.\\-]?\\s*([A-Z0-9]{6,22})")
    // Who: "at X on", "to X on", "Info: X", "towards X", "from X" (credits), "VPA x@y".
    private val merchantRx = listOf(
        Regex("(?i)\\b(?:at|transaction with|purchase with)\\s+([A-Z0-9][A-Z0-9 &'._*\\-]{1,40}?)(?=\\s+on\\b|\\s+via\\b|\\s+ref\\b|\\s*[.,;]|\\s+avl|\\s+using|\\s+txn|\\s+for\\b|$)"),
        Regex("(?i)\\b(?:to|towards|trf to|paid to|sent to)\\s+(?:vpa\\s+)?([A-Za-z0-9][A-Za-z0-9 &'._@*\\-]{1,40}?)(?=\\s+on\\b|\\s+via\\b|\\s+ref\\b|\\s+upi\\b|\\s*[.,;(]|\\s+avl|\\s+from\\b|\\s+using|$)"),
        Regex("(?i)\\binfo[:\\s-]+([A-Za-z0-9][A-Za-z0-9 &'._@*/\\-]{1,40}?)(?=\\s*[.,;]|\\s+avl|$)"),
        Regex("(?i)\\b(?:from|by)\\s+(?:vpa\\s+)?([A-Za-z0-9][A-Za-z0-9 &'._@*\\-]{1,40}?)(?=\\s+on\\b|\\s+via\\b|\\s+ref\\b|\\s+upi\\b|\\s*[.,;(]|\\s+avl|$)"),
    )
    private val merchantJunk = Regex("(?i)^(your|the|a/c|ac|account|card|bank|you|us|rs|inr|upi|imps|neft|beneficiary|self|xx\\d+|[x*]+\\d+)\\b")

    /**
     * The entry in one message, if it records money that moved. [sender] is
     * the address ("AX-AXISBK-S"); [groupName] its sender group, if any.
     */
    fun parse(key: String, at: Long, sender: String, body: String, groupName: String? = null): Txn? {
        val text = body.replace('\n', ' ').take(600)
        if (RuleClassifier.isOtp(text) || notDone.containsMatchIn(text)) return null
        val d = debitWord.find(text)
        val c = creditWord.find(text)
        if (d == null && c == null) return null
        // The first word that says which way decides ("credited … debited from" is a credit to you).
        val direction = when {
            d != null && (c == null || d.range.first < c.range.first) -> Direction.DEBIT
            else -> Direction.CREDIT
        }
        val verb = if (direction == Direction.DEBIT) d!! else c!!
        // The amount nearest the verb that isn't the balance.
        val balanceRanges = balanceWord.findAll(text).map { it.range.last + 1 }.toList()
        val amounts = amount.findAll(text).filter { m -> balanceRanges.none { b -> m.range.first in b..(b + 3) } }.toList()
        if (amounts.isEmpty()) return null
        val chosen = amounts.minBy { kotlin.math.abs(it.range.first - verb.range.first) }
        val value = number(chosen.groupValues[2].ifEmpty { chosen.groupValues[3] }) ?: return null
        if (value <= 0.0) return null
        val currency = currencyOf(chosen.groupValues[1].ifEmpty { chosen.groupValues[4] })

        val (balance, isLimit) = balanceIn(text)
        val account = accountRx.find(text)?.groupValues?.get(1)?.filter { it.isDigit() }?.takeLast(4)
            ?: maskedRx.find(text)?.groupValues?.get(1)?.takeLast(4)
        val merchant = merchantIn(text, direction)
        val mode = modeOf(text)
        val ref = refRx.find(text)?.groupValues?.get(1)?.takeIf { r -> r.any { it.isDigit() } }
        val bank = Banks.name(sender, groupName)
        return Txn(
            key, at, value, currency, direction, bank, account, merchant, mode, balance, isLimit, ref,
            SpendCategories.of(merchant, text, direction, mode), sender,
        )
    }

    /**
     * Drops the same payment reported twice (a bank's text and a payment
     * app's, or a repeat): same amount and direction within 10 minutes, on
     * the same account or where one doesn't say. Keeps the fuller one.
     */
    fun dedupe(entries: List<Txn>): List<Txn> {
        val sorted = entries.sortedBy { it.at }
        val out = ArrayList<Txn>()
        for (t in sorted) {
            val twin = out.lastOrNull { o ->
                t.at - o.at <= 10 * 60_000L && o.direction == t.direction && o.currency == t.currency &&
                    kotlin.math.abs(o.amount - t.amount) < 0.005 &&
                    (o.account == null || t.account == null || o.account == t.account) &&
                    (o.ref == null || t.ref == null || o.ref == t.ref)
            }
            if (twin == null) out += t
            else if (score(t) > score(twin)) out[out.indexOf(twin)] = t
        }
        return out
    }

    private fun score(t: Txn) = listOf(t.account, t.merchant, t.mode, t.ref, t.balance).count { it != null }

    private fun number(s: String): Double? = s.replace(",", "").toDoubleOrNull()

    fun currencyOf(sym: String): String = when (sym.lowercase().trimEnd('.')) {
        "rs", "inr", "₹" -> "INR"
        "$", "usd" -> "USD"
        "€", "eur" -> "EUR"
        "£", "gbp" -> "GBP"
        "aed" -> "AED"; "sar" -> "SAR"; "sgd" -> "SGD"
        "¥", "jpy" -> "JPY"; "php" -> "PHP"
        "idr", "rp" -> "IDR"; "myr", "rm" -> "MYR"
        "ngn", "₦" -> "NGN"; "kes", "ksh" -> "KES"; "zar" -> "ZAR"
        "r$", "brl" -> "BRL"; "mxn" -> "MXN"; "cad" -> "CAD"; "aud" -> "AUD"
        else -> "INR"
    }

    private fun balanceIn(text: String): Pair<Double?, Boolean> {
        val label = balanceWord.find(text) ?: return null to false
        val after = text.substring(label.range.last + 1).take(30)
        val m = amount.find(after)?.takeIf { it.range.first <= 3 }
        val v = m?.let { number(it.groupValues[2].ifEmpty { it.groupValues[3] }) }
            ?: Regex("^\\s*$NUM").find(after)?.groupValues?.get(1)?.let(::number)
        return v to label.value.contains("limit", ignoreCase = true)
    }

    private fun merchantIn(text: String, direction: Direction): String? {
        val rules = if (direction == Direction.DEBIT) merchantRx.take(3) else listOf(merchantRx[3], merchantRx[2])
        for (rx in rules) {
            for (m in rx.findAll(text)) {
                var v = m.groupValues[1].trim().trimEnd('.', '-', '*')
                if (v.contains('@')) v = v.substringBefore('@') // a UPI ID: its name part
                v = v.replace(Regex("\\s{2,}"), " ")
                if (v.length < 2 || merchantJunk.containsMatchIn(v) || v.count { it.isDigit() } > v.length / 2) continue
                if (amount.containsMatchIn(v)) continue
                return v.uppercase().take(28)
            }
        }
        return null
    }

    private fun modeOf(text: String): String? {
        val t = text.lowercase()
        return when {
            Regex("\\bupi\\b|vpa|@[a-z]{2,}").containsMatchIn(t) -> "UPI"
            Regex("\\batm\\b|cash withdraw").containsMatchIn(t) -> "ATM"
            Regex("\\bneft\\b").containsMatchIn(t) -> "NEFT"
            Regex("\\bimps\\b").containsMatchIn(t) -> "IMPS"
            Regex("\\brtgs\\b").containsMatchIn(t) -> "RTGS"
            Regex("\\b(nach|ecs|e-?mandate|auto-?debit|si\\b|standing instruction)").containsMatchIn(t) -> "Auto-debit"
            Regex("credit card|debit card|\\bcard\\b").containsMatchIn(t) -> "Card"
            Regex("wallet|paytm|phonepe|amazon pay|mobikwik").containsMatchIn(t) -> "Wallet"
            else -> null
        }
    }
}

/** Bank and wallet names from sender IDs ("AX-AXISBK-S" → "Axis Bank"). */
object Banks {
    private val known = linkedMapOf(
        "HDFCBK" to "HDFC Bank", "HDFC" to "HDFC Bank", "ICICIB" to "ICICI Bank", "ICICIT" to "ICICI Bank", "ICICI" to "ICICI Bank",
        "SBIINB" to "SBI", "SBIPSG" to "SBI", "SBICRD" to "SBI Card", "SBMSMS" to "SBI", "CBSSBI" to "SBI", "SBI" to "SBI",
        "AXISBK" to "Axis Bank", "AXIS" to "Axis Bank", "KOTAKB" to "Kotak Bank", "KOTAK" to "Kotak Bank",
        "IDFCFB" to "IDFC FIRST Bank", "YESBNK" to "Yes Bank", "PNBSMS" to "PNB", "BOIIND" to "Bank of India",
        "CANBNK" to "Canara Bank", "UNIONB" to "Union Bank", "INDUSB" to "IndusInd Bank", "AIRBNK" to "Airtel Payments Bank",
        "PAYTMB" to "Paytm Payments Bank", "FEDBNK" to "Federal Bank", "AUBANK" to "AU Bank", "RBLBNK" to "RBL Bank",
        "SCBANK" to "Standard Chartered", "CITIBK" to "Citi", "AMEXIN" to "Amex", "BOBTXN" to "Bank of Baroda",
        "BOBSMS" to "Bank of Baroda", "IOBCHN" to "IOB", "CENTBK" to "Central Bank", "DBSBNK" to "DBS Bank",
        "HSBCIN" to "HSBC", "ONECRD" to "OneCard", "SLCEIT" to "Slice", "JUPITR" to "Jupiter", "FIMONY" to "Fi",
        "PHONPE" to "PhonePe", "PAYTM" to "Paytm", "GPAY" to "Google Pay", "AMZNPY" to "Amazon Pay", "MOBIKW" to "MobiKwik",
    )

    fun name(sender: String, groupName: String? = null): String {
        val id = sender.trim().uppercase()
        // "AX-AXISBK-S" → "AXISBK"; a bare ID as it is.
        val core = Regex("^[A-Z]{2}-([A-Z0-9]{3,9})(?:-[PSTG])?$").find(id)?.groupValues?.get(1) ?: id
        known[core]?.let { return it }
        known.entries.firstOrNull { core.startsWith(it.key) }?.let { return it.value }
        if (groupName != null) return groupName
        return if (core.any { it.isLetter() }) core.lowercase().replaceFirstChar { it.uppercase() } else sender
    }
}

/** Spending categories from the merchant and the text; the user can change a merchant's. */
object SpendCategories {
    const val FOOD = "Food & dining"
    const val GROCERIES = "Groceries"
    const val SHOPPING = "Shopping"
    const val TRAVEL = "Travel"
    const val FUEL = "Fuel"
    const val BILLS = "Bills & recharges"
    const val ENTERTAINMENT = "Entertainment"
    const val HEALTH = "Health"
    const val INVESTMENTS = "Investments"
    const val EMI = "EMI & loans"
    const val CASH = "Cash"
    const val TRANSFERS = "Transfers"
    const val SALARY = "Salary"
    const val REFUNDS = "Refunds & cashback"
    const val INTEREST = "Interest"
    const val OTHER = "Other"

    val spending = listOf(FOOD, GROCERIES, SHOPPING, TRAVEL, FUEL, BILLS, ENTERTAINMENT, HEALTH, INVESTMENTS, EMI, CASH, TRANSFERS, OTHER)
    val income = listOf(SALARY, REFUNDS, INTEREST, TRANSFERS, OTHER)
    val all = (spending + income).distinct()

    private val rules = listOf(
        FOOD to "swiggy|zomato|restaurant|cafe|café|dominos|domino's|mcdonald|kfc|starbucks|pizza|burger|eats|dining|bakery|chaayos|haldiram|barbeque|food",
        GROCERIES to "bigbasket|blinkit|zepto|dmart|d-mart|grofers|instamart|jiomart|reliance fresh|more retail|grocery|supermarket|spencer|nature'?s basket|kirana",
        SHOPPING to "amazon(?! pay)|flipkart|myntra|ajio|meesho|nykaa|trends|lifestyle|shoppers stop|westside|decathlon|croma|reliance digital|ikea|tata cliq|mall|store|mart|retail",
        TRAVEL to "uber|ola\\b|rapido|irctc|makemytrip|goibibo|cleartrip|yatra|indigo|air india|vistara|akasa|spicejet|airline|metro|fastag|toll|redbus|ixigo|railway|cab|taxi|parking",
        FUEL to "petrol|fuel|hpcl|bpcl|iocl|indian oil|bharat petroleum|hindustan petroleum|shell|filling station|nayara",
        BILLS to "airtel|jio|vodafone|\\bvi\\b|bsnl|electricity|bescom|tata power|adani|msedcl|tneb|gas|water bill|broadband|dth|tata play|recharge|bill ?pay|bbps|postpaid|prepaid|act fibernet|hathway|insurance|lic\\b|premium",
        ENTERTAINMENT to "netflix|spotify|prime video|hotstar|disney|bookmyshow|pvr|inox|youtube|sony liv|zee5|jiocinema|apple\\.com|google play|steam|gaming",
        HEALTH to "pharmacy|apollo|medplus|1mg|pharmeasy|netmeds|hospital|clinic|diagnostic|lab|health|dental|medical|chemist|practo",
        INVESTMENTS to "zerodha|groww|mutual fund|\\bsip\\b|\\bnps\\b|upstox|indmoney|kuvera|\\bcoin\\b|folio|smallcase|angel one|icici direct|hdfc securities|demat|ppf|fixed deposit|\\bfd\\b|recurring deposit",
        EMI to "\\bemi\\b|loan|nach|ecs|bajaj fin|home credit|equated",
    )
    private val compiled = rules.map { (cat, rx) -> cat to Regex("(?i)($rx)") }

    fun of(merchant: String?, text: String, direction: Direction, mode: String?): String {
        val t = text.lowercase()
        if (direction == Direction.CREDIT) return when {
            Regex("salary|\\bsal\\b|payroll").containsMatchIn(t) -> SALARY
            Regex("refund|reversal|reversed|cashback|cash back").containsMatchIn(t) -> REFUNDS
            Regex("interest").containsMatchIn(t) -> INTEREST
            mode in setOf("UPI", "NEFT", "IMPS", "RTGS") -> TRANSFERS
            else -> OTHER
        }
        if (mode == "ATM") return CASH
        val where = merchant.orEmpty()
        compiled.firstOrNull { it.second.containsMatchIn(where) }?.let { return it.first }
        if (mode == "Auto-debit") return EMI
        compiled.firstOrNull { it.second.containsMatchIn(t) }?.let { return it.first }
        // UPI or bank transfers to a person's name: transfers.
        if (mode in setOf("UPI", "NEFT", "IMPS", "RTGS") && merchant != null && Regex("^[A-Z]+( [A-Z]+){0,3}$").matches(merchant)) return TRANSFERS
        return OTHER
    }
}
