package org.jusapps.jusms.classify

/**
 * Scam and phishing warning signs in one message, each with a reason a
 * person can read ("shortened link", "asks for your OTP or PIN").
 *
 * No single sign decides; their weights add up to a [Result.score] from 0
 * to 1. The sender changes the picture: a verified business sender ID
 * lowers it, an unknown or foreign number raises it.
 */
object SpamSignals {
    data class Result(val score: Float, val reasons: List<String>) {
        val likely: Boolean get() = score >= LIKELY
    }

    /** At this score the message is shown as a likely scam. */
    const val LIKELY = 0.55f

    private fun rx(p: String) = Regex(p, setOf(RegexOption.IGNORE_CASE))

    private val url = rx("(?:https?://|www\\.)[^\\s<>\"]+|\\b(?:[a-z0-9-]+\\.)+[a-z]{2,10}/[^\\s<>\"]*|\\b(?:[a-z0-9-]+\\.)+(?:xyz|top|click|icu|live|buzz|rest|cfd|sbs|monster|cyou|bond|lol|vip|win|loan|support|help|online|site|shop|info|link|ly)\\b")
    private val shorteners = setOf(
        "bit.ly", "tinyurl.com", "cutt.ly", "rb.gy", "t.ly", "is.gd", "v.gd", "shorturl.at", "tiny.cc", "ow.ly", "s.id",
        "rebrand.ly", "goo.su", "shorte.st", "bitly.ws", "u.to", "clck.ru", "qr.ae", "t.co", "lnkd.in", "surl.li", "tinu.be",
    )
    private val riskyTld = setOf(
        "xyz", "top", "click", "icu", "live", "buzz", "rest", "cfd", "sbs", "monster", "cyou", "bond", "lol", "vip", "win",
        "loan", "support", "help", "online", "site", "shop", "work", "zip", "mov", "info", "link", "pw", "tk", "ml", "ga", "cf", "gq",
    )
    private val brands = listOf(
        "sbi", "hdfc", "icici", "axis", "kotak", "pnb", "paytm", "phonepe", "gpay", "amazon", "amzn", "flipkart", "netflix",
        "paypal", "apple", "icloud", "google", "microsoft", "outlook", "whatsapp", "instagram", "facebook", "dhl", "fedex",
        "usps", "ups", "royalmail", "evri", "indiapost", "irs", "hmrc", "epfo", "uidai", "aadhaar", "incometax", "bank",
        "chase", "wellsfargo", "santander", "barclays", "hsbc", "nubank", "itau", "bradesco", "mpesa", "safaricom",
    )
    private val bait = rx("kyc|verif|update|secure|login|signin|reward|refund|support|help|pay|claim|unlock|confirm|account|bonus|gift|redeliver|toll")
    private val chatApp = rx("\\b(?:wa\\.me|chat\\.whatsapp\\.com|t\\.me|telegram\\.me)/")

    private data class Sign(val reason: String, val weight: Float, val pattern: Regex)

    private val wording = listOf(
        Sign(
            "asks for your OTP, PIN or password", 0.55f,
            rx("(?<!not |never |don't |do not )(?:share|send|tell|provide|give|reply with|forward)(?: us| me| the)?(?: your)? (?:otp|pin|cvv|password|passcode|verification code|one[- ]time password)"),
        ),
        Sign(
            "threatens to block your account or service", 0.4f,
            rx("(?:account|card|sim|number|wallet|upi|kyc|pan|aadhaar)[^.\\n]{0,40}(?:will be |is |has been |gets )?(?:blocked|suspended|deactivated|locked|closed|restricted|frozen|on hold)|kyc (?:update|expir\\w*|pending|incomplete)|(?:electricity|power|gas|water)[^.\\n]{0,30}(?:disconnected|cut off|disconnection)"),
        ),
        Sign(
            "fake delivery, toll or customs fee", 0.4f,
            rx("(?:package|parcel|shipment|delivery)[^.\\n]{0,30}(?:on hold|could not be delivered|unable to (?:be )?deliver\\w*|failed|pending|held)|redeliver\\w*|customs (?:fee|charge|duty)|unpaid (?:toll|fee|bill)|toll (?:balance|due|violation)|address (?:is )?incomplete"),
        ),
        Sign(
            "prize or lottery", 0.45f,
            rx("lottery|jackpot|you(?:'ve| have)? won|winner|claim (?:now|your)|free (?:iphone|gift)|gift ?card|lucky draw|premio|ganaste|has ganado|você ganhou|prêmio|vous avez gagné|gewonnen|hai vinto|anda menang|kazandınız|вы выиграли|ربحت|जीत|中奖|当選|당첨"),
        ),
        Sign(
            "job or investment offer", 0.4f,
            rx("part[- ]time (?:job|work)|work from home|earn (?:rs\\.?|₹|\\$|usd|upto|up to|daily|\\d)|daily (?:income|earning|payout)|investment plan|double your|guaranteed (?:return|profit)|stock tips|trading group|crypto (?:profit|signal)|task (?:job|based)|like (?:videos|youtube)"),
        ),
        Sign(
            "\"new number\" message", 0.45f,
            rx("h(?:i|ello|ey) m[ou]m|h(?:i|ello|ey) dad|this is my new number|my (?:phone|number) (?:broke|changed)|new number,? (?:save|text)"),
        ),
        Sign(
            "instant loan offer", 0.3f,
            rx("(?:loan|credit) (?:is )?(?:approved|sanctioned|pre-?approved)|instant loan|loan without (?:documents|cibil)"),
        ),
        Sign(
            "urgent deadline", 0.15f,
            rx("\\b(?:urgent|immediately|within (?:24|48) ?h(?:ou)?rs|today itself|tonight|last chance|final (?:notice|warning)|act now)\\b"),
        ),
    )
    private val bankish = rx("\\b(?:bank|kyc|account|a/c|debit card|credit card|upi|netbanking|pan card|aadhaar)\\b")
    private val callNumber = rx("(?:call|contact|whatsapp|dial|reach)[^\\n]{0,25}?(?:\\+?\\d[\\d -]{8,}\\d)")

    /**
     * [homeDialCode] is the country calling code of this phone's SIM ("91"),
     * if known: a number from another country is one more warning sign.
     */
    fun analyze(address: String, body: String, isContact: Boolean, homeDialCode: String? = null): Result {
        if (isContact) return Result(0f, emptyList())
        val text = body.take(2000)
        val reasons = ArrayList<String>()
        var score = 0f
        fun add(reason: String, weight: Float) {
            if (reason !in reasons) reasons += reason
            score += weight
        }

        val business = RuleClassifier.isBusinessSender(address)
        val links = url.findAll(text).map { it.value }.toList()
        for (l in links) linkSigns(l).forEach { (reason, weight) -> add(reason, weight) }
        if (chatApp.containsMatchIn(text) && !business) add("pushes you to WhatsApp or Telegram", 0.25f)

        for (s in wording) if (s.pattern.containsMatchIn(text)) add(s.reason, s.weight)
        // Urgency alone is normal (bills, OTPs); it only counts with another sign.
        if (reasons.size == 1 && reasons[0] == "urgent deadline") return Result(0f, emptyList())

        if (!business) {
            // The sender only adds weight to a message that already shows a sign:
            // a friend abroad sending a link is not a scam.
            val shown = score > 0f
            val digits = address.filter { it.isDigit() }
            if (shown && homeDialCode != null && address.trim().startsWith("+") && !digits.startsWith(homeDialCode)) {
                add("from an international number", 0.2f)
            }
            if (bankish.containsMatchIn(text) && (shown || callNumber.containsMatchIn(text))) {
                add("bank-style message from a personal number", 0.3f)
            }
            if (shown && callNumber.containsMatchIn(text)) add("asks you to call a mobile number", 0.2f)
            if (shown && links.isNotEmpty()) add("from an unknown number", 0.15f)
        } else {
            // Registered sender IDs are vetted by carriers (India's DLT, for one).
            score -= if (address.trim().matches(Regex("^[A-Za-z]{2}-[A-Za-z0-9]{3,9}(-[PSTG])?$"))) 0.25f else 0.1f
        }
        return Result(score.coerceIn(0f, 1f), if (score > 0f) reasons else emptyList())
    }

    // Calling codes for the most common SIM countries; others just skip that one sign.
    /** Warning signs in one link, with their weights: shared by the spam score and the link check. */
    fun linkSigns(l: String): List<Pair<String, Float>> {
        val out = ArrayList<Pair<String, Float>>()
        fun add(reason: String, weight: Float) { if (out.none { it.first == reason }) out += reason to weight }
        val host = l.lowercase().substringAfter("://").removePrefix("www.").substringBefore('/').substringBefore('?')
        val tld = host.substringAfterLast('.')
        when {
            Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?$").matches(host) -> add("link to a bare IP address", 0.5f)
            host.startsWith("xn--") || host.contains(".xn--") || l.substringBefore('/').contains('@') -> add("disguised web address", 0.5f)
            host in shorteners -> add("shortened link that hides where it goes", 0.3f)
            tld in riskyTld -> add("unusual web address (.$tld)", 0.3f)
        }
        // "sbi-kyc-update.in", "amazon-refund.xyz", "netflixverify.com": a brand
        // name with bait in the same part of the address. "pay.google.com" is fine.
        for (label in host.split('.').dropLast(1)) {
            val brand = brands.firstOrNull { b -> label.startsWith(b) || label.endsWith(b) || label.contains("-$b") } ?: continue
            if (label != brand && (label.contains('-') || bait.containsMatchIn(label.replace(brand, "")) || tld in riskyTld)) {
                add("web address imitating ${brand.uppercase()}", 0.5f)
                break
            }
        }
        if (l.lowercase().substringBefore('?').endsWith(".apk")) add("link to install an app file", 0.6f)
        return out
    }

    private val dialCodes = mapOf(
        "in" to "91", "us" to "1", "ca" to "1", "gb" to "44", "au" to "61", "nz" to "64", "ie" to "353", "za" to "27",
        "ng" to "234", "ke" to "254", "gh" to "233", "eg" to "20", "ae" to "971", "sa" to "966", "qa" to "974", "kw" to "965",
        "om" to "968", "bh" to "973", "pk" to "92", "bd" to "880", "lk" to "94", "np" to "977", "sg" to "65", "my" to "60",
        "id" to "62", "ph" to "63", "th" to "66", "vn" to "84", "cn" to "86", "hk" to "852", "tw" to "886", "jp" to "81",
        "kr" to "82", "de" to "49", "fr" to "33", "es" to "34", "it" to "39", "nl" to "31", "be" to "32", "ch" to "41",
        "at" to "43", "se" to "46", "no" to "47", "dk" to "45", "fi" to "358", "pl" to "48", "pt" to "351", "tr" to "90",
        "ru" to "7", "ua" to "380", "br" to "55", "mx" to "52", "ar" to "54", "cl" to "56", "co" to "57", "pe" to "51",
    )

    fun dialCodeFor(countryIso: String?): String? = countryIso?.lowercase()?.let { dialCodes[it] }
}
