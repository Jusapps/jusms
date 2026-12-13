package org.jusapps.jusms.classify

import java.lang.Character.UnicodeScript

/**
 * Fast keyword rules: the first pass for every message, and the only one
 * when no model is chosen. Each verdict carries a confidence; the uncertain
 * ones (below [Categorizer.CONFIDENT]) are queued for the on-device model,
 * which reads any language.
 *
 * Built for SMS worldwide:
 * - senders: alphanumeric IDs (banks, shops, apps in most countries),
 *   short codes (3 to 8 digits: US, UK, EU, LatAm...), India's DLT headers
 *   ("VM-HDFCBK-S", whose -P suffix marks promotions) and long numbers
 *   (people, and businesses that text from them, like US 10DLC);
 * - money in any common currency, symbol or ISO code, either side of the
 *   amount, including mobile money (M-Pesa, Pix, UPI, GCash...);
 * - keywords in English, Spanish, Portuguese, French, German, Italian,
 *   Dutch, Indonesian/Malay, Turkish, Russian, Arabic, Hindi, Chinese,
 *   Japanese, Korean, Thai and Vietnamese;
 * - opt-out footers ("Reply STOP", "STOP al", "SAIR") as a marketing mark;
 * - common smishing: fake parcel holds, unpaid tolls, account locks, prizes,
 *   "Hi Mum, new number".
 */
object RuleClassifier {
    data class Verdict(val category: String, val confidence: Float)

    // ---- Matching helpers ----

    /** Scripts written without spaces between words: no word boundaries there. */
    private val unspaced = setOf(
        UnicodeScript.HAN, UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA, UnicodeScript.THAI,
        UnicodeScript.LAO, UnicodeScript.KHMER, UnicodeScript.MYANMAR, UnicodeScript.HANGUL,
    )

    private fun isUnspaced(word: String) = word.codePoints().anyMatch { cp ->
        runCatching { UnicodeScript.of(cp) in unspaced }.getOrDefault(false)
    }

    /**
     * Any of [words] (regex fragments) as a whole word, Unicode-aware; words
     * in unspaced scripts match anywhere.
     */
    private fun kw(vararg words: String): Regex {
        val (bare, bounded) = words.partition { isUnspaced(it) }
        val parts = buildList {
            if (bounded.isNotEmpty()) add("(?<![\\p{L}\\p{M}\\p{N}])(?:${bounded.joinToString("|")})(?![\\p{L}\\p{M}\\p{N}])")
            if (bare.isNotEmpty()) add("(?:${bare.joinToString("|")})")
        }
        return Regex(parts.joinToString("|"), setOf(RegexOption.IGNORE_CASE))
    }

    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    // ---- Lexicon ----

    private val currencyCodes = listOf(
        "usd", "eur", "gbp", "inr", "rs\\.?", "aed", "sar", "qar", "kwd", "bhd", "omr", "jod", "egp", "mad",
        "jpy", "cny", "rmb", "hkd", "twd", "sgd", "myr", "rm", "idr", "rp\\.?", "php", "thb", "vnd", "krw",
        "aud", "nzd", "cad", "mxn", "brl", "r\\$", "ars", "cop", "clp", "pen", "zar", "ngn", "kes", "ksh\\.?",
        "ghs", "tzs", "ugx", "tl", "rub", "руб\\.?", "uah", "pln", "zł", "czk", "kč", "huf", "ft",
        "sek", "nok", "dkk", "kr\\.?", "chf", "ils", "pkr", "bdt", "tk", "lkr", "npr", "amt", "amount",
    )
    private const val currencySymbols = "[$€£¥₹₩₦₱₺₽₫฿₪₴₸₵₲₡]"
    private val amount = "\\d[\\d,.\\s]{0,14}\\d|\\d"
    private val money = Regex(
        "(?:(?<![\\p{L}])(?:${currencyCodes.joinToString("|")})(?![\\p{L}])|$currencySymbols)\\s?(?:$amount)" +
            "|(?:$amount)\\s?(?:$currencySymbols|(?<![\\p{L}])(?:${currencyCodes.joinToString("|")})(?![\\p{L}])|元|円|원|บาท|đ|dh|so'm|ريال|ر\\.س|درهم|د\\.إ|دينار|جنيه|ليرة|روپے|रुपये|रु\\.?|টাকা|৳)",
        RegexOption.IGNORE_CASE,
    )

    /** Words for "code" near the digits of an OTP. */
    private val codeWords = listOf(
        "otp", "one[- ]?time (?:password|passcode|code|pin)", "verification code", "security code", "login code",
        "sign[- ]in code", "passcode", "auth(?:entication)? code", "confirmation code", "access code", "code", "pin", "tac",
        "c[oó]digo(?: de (?:verifica[cç][aã]o|verificaci[oó]n|seguridad|seguran[cç]a|acceso|acesso|confirmaci[oó]n))?",
        "code de (?:v[ée]rification|confirmation|s[ée]curit[ée])", "best[äa]tigungscode", "sicherheitscode",
        "codice(?: di verifica)?", "verificatiecode", "kode(?: verifikasi| otp)?", "doğrulama kodu", "kod",
        "код(?: подтверждения)?", "пароль", "رمز(?: التحقق)?", "كود", "ओटीपी", "सत्यापन कोड",
        "mã(?: xác (?:thực|nhận)| otp)?",
        "验证码", "驗證碼", "校验码", "認証コード", "確認コード", "ワンタイムパスワード", "인증번호", "인증 번호", "รหัส",
    )
    private val otpCodeFirst = Regex(
        "(?:${codeWords.joinToString("|")})[^\\n]{0,60}?(?:\\s(?:is|es|é|est|ist|è|adalah|là)|[:：]|-|是|は)\\s*\\d{4,8}(?!\\d)",
        RegexOption.IGNORE_CASE,
    )
    private val otpDigitsFirst = Regex(
        "(?<!\\d)\\d{4,8}(?!\\d)\\s*(?:-|is|es|é|est|ist|as|adalah|là|が|은|는)?\\s*(?:your |the |tu |seu |sua |votre |ihr |il tuo |je |kamu |anda )?" +
            // A brand before the keyword: "is your Google verification code".
            "(?:[\\p{L}&.'-]{2,20} ){0,2}?" +
            "(?:otp|one[- ]?time password|verification code|c[oó]digo|code|codice|kode|kod|код|رمز|验证码|驗證碼|認証コード|인증번호|รหัส|mã)",
        RegexOption.IGNORE_CASE,
    )
    private val otpUse = Regex("(?:use|usa|utilize|utilisez|verwende|gunakan)\\s+(?:otp\\s+|code\\s+)?\\d{4,8}(?!\\d)", RegexOption.IGNORE_CASE)
    // CJK: keyword and digits with no words in between, in either order.
    private val otpCjk = Regex("(?:验证码|驗證碼|校验码|認証コード|確認コード|인증번호|รหัส)[^\\d]{0,12}\\d{4,8}|\\d{4,8}[^\\d]{0,12}(?:验证码|驗證碼|認証コード|인증번호)")

    /** Money that actually moved (past tense or a completed record). */
    private val txnDone = kw(
        "debited", "credited", "spent", "withdrawn", "deducted", "received", "transferred", "refunded", "reversed",
        "charged", "has been paid", "was paid", "you made a", "transaction (?:of|with|at|for)", "authori[sz]ed", "payment (?:of|received|successful|confirmed)", "purchase (?:of|at|on)",
        "sent to", "paid to", "confirmed\\. ?(?:ksh|tsh|ugx|ghs)", "you have received", "cash ?out", "top[- ]?up successful",
        // es / pt
        "compra (?:aprobada|realizada|de|en|no|aprovada)", "cargo", "abono", "retiro", "transferencia (?:recibida|enviada|realizada)",
        "pago (?:recibido|realizado|aprobado)", "débito", "crédito (?:de|em|recibido)", "pix (?:recebido|enviado|realizado)",
        "transferência (?:recebida|enviada|realizada)", "pagamento (?:recebido|realizado|aprovado)", "saque",
        // fr / de / it / nl
        "débité", "crédité", "virement (?:reçu|effectué|émis)", "paiement (?:accepté|effectué|reçu)", "retrait",
        "abbuchung", "gutschrift", "überweisung (?:erhalten|ausgeführt)", "zahlung (?:erhalten|erfolgt|von)", "belastet",
        "addebito", "accredito", "bonifico (?:ricevuto|eseguito)", "pagamento (?:effettuato|di)", "prelievo",
        "afgeschreven", "bijgeschreven", "betaling (?:ontvangen|van)",
        // id / tr / ru / ar / hi
        "transaksi", "pembayaran (?:berhasil|sebesar)", "dana masuk", "telah (?:didebit|dikredit|ditransfer)",
        "harcama", "ödeme (?:alındı|yapıldı)", "hesabınıza", "списание", "списано", "зачисление", "зачислено",
        "оплата", "перевод (?:получен|выполнен)", "покупка", "تم خصم", "تم إيداع", "تم تحويل", "عملية شراء", "تم الدفع",
        "डेबिट", "क्रेडिट", "जमा", "निकाले",
        // zh / ja / ko / th / vi
        "支出", "收入", "消费", "转账", "入账", "扣款", "ご利用", "引き落とし", "振込", "입금", "출금", "승인", "결제",
        "โอนเงิน", "ถอนเงิน", "เงินเข้า", "chuyển khoản", "giao dịch", "số dư", "thanh toán",
    )
    /** Banking words that suggest a transaction even without a past tense. */
    private val txnWord = kw(
        "txn", "transaction", "upi", "imps", "neft", "rtgs", "a/c", "acct", "account", "card", "avl bal", "available balance",
        "balance", "wallet", "m-?pesa", "pix", "gcash", "paytm", "venmo", "zelle", "iban", "saldo", "solde", "kontostand",
        "cuenta", "conta", "compte", "konto", "conto", "rekening", "hesap", "счёт", "счет", "карта", "رصيد", "حساب",
        "बैलेंस", "खाता", "余额", "残高", "잔액", "ยอดเงิน", "tài khoản",
    )
    private val billWord = kw(
        "due", "bill", "invoice", "statement", "minimum amount", "min amt", "outstanding", "overdue", "pay by",
        "payable", "emi", "installment", "instalment", "autopay", "auto-?debit", "recharge", "validity", "renew(?:al)?",
        "premium", "plan (?:expir\\w*|ends)", "expires? on", "last day to pay",
        "factura", "vence", "vencimiento", "recibo", "fatura", "boleto", "vencimento", "facture", "échéance",
        "rechnung", "fällig", "bolletta", "fattura", "scadenza", "tagihan", "jatuh tempo", "son ödeme",
        "задолженность", "к оплате", "فاتورة", "مستحق", "बिल", "账单", "請求", "청구", "ใบแจ้งหนี้", "hóa đơn",
    )
    private val promoWord = kw(
        "offer", "sale", "\\d+ ?% ?off", "discount", "cashback", "coupon", "promo(?:tion)?", "deal", "limited time",
        "hurry", "buy now", "shop now", "order now", "exclusive", "upto", "up to \\d+ ?%", "avail", "pre-?approved",
        "free", "lowest", "best price", "voucher", "flash sale", "black friday", "cyber monday", "new arrivals",
        "oferta", "descuento", "promoción", "gratis", "rebaja", "desconto", "promoção", "grátis", "liquidação",
        "offre", "réduction", "soldes", "gratuit", "angebot", "rabatt", "gutschein", "kostenlos", "sconto",
        "offerta", "korting", "aanbieding", "diskon", "potongan", "indirim", "kampanya", "скидк\\w*", "акци\\w*",
        "عرض", "تخفيض", "خصم \\d+ ?%", "ऑफर", "छूट", "优惠", "折扣", "セール", "割引", "할인", "이벤트",
        "ส่วนลด", "โปรโมชั่น", "khuyến mãi", "giảm giá",
    )
    /** Marketing opt-out footers required in many countries. */
    private val optOut = rx(
        "(?:reply|text|txt|send|sms)\\s+stop|stop\\s+to\\s+(?:opt[- ]?out|unsubscribe|end|cancel)|opt[- ]?out|unsubscribe|" +
            "stop\\s+al\\s+\\d|stop\\s+au\\s+\\d|envie\\s+sair|responda\\s+sair|baja\\s+al|stop\\s+an\\s+\\d|" +
            "dnd|\\bnostop\\b|отписаться|退订|配信停止|수신거부"
    )
    private val deliveryWord = kw(
        "shipped", "out for delivery", "delivered", "dispatched", "order (?:placed|confirmed|#|id|no\\.?|number)", "your order",
        "tracking", "track your", "awb", "courier", "arriving", "picked up", "pickup", "parcel", "package", "consignment",
        "shipment", "your (?:cab|ride|driver|trip|taxi)", "driver is", "pnr", "booking (?:id|ref|confirmed|reference)",
        "e-?ticket", "boarding", "check-?in", "flight", "gate", "train", "reservation",
        "pedido", "envío", "enviado", "entregado", "en camino", "paquete", "reserva", "encomenda", "entregue",
        "rastreio", "a caminho", "colis", "livré", "livraison", "commande", "expédié", "paket", "sendung", "zugestellt",
        "bestellung", "versandt", "lieferung", "pacco", "spedizione", "consegnato", "ordine", "pakket", "bezorgd",
        "pesanan", "dikirim", "kurir", "kargo", "sipariş", "teslim", "заказ", "посылк\\w*", "доставк\\w*", "طلبك", "شحنة",
        "توصيل", "ऑर्डर", "डिलीवर", "快递", "包裹", "订单", "配達", "注文", "お荷物", "배송", "주문", "택배",
        "พัสดุ", "จัดส่ง", "đơn hàng", "giao hàng",
    )
    private val spamWord = kw(
        "lottery", "jackpot", "you(?:'ve| have)? won", "winner", "prize", "claim (?:now|your)", "gift ?card", "free (?:iphone|gift)",
        "kyc (?:update|expir\\w*|pending|suspend\\w*)", "account (?:will be )?(?:blocked|suspended|locked|restricted|on hold)",
        "verify your (?:account|identity)", "unusual (?:activity|sign-?in)", "unpaid (?:toll|fee|bill)", "toll (?:balance|due)",
        "(?:package|parcel|delivery) (?:is )?(?:on hold|could not be delivered|unable to be delivered|pending)",
        "redelivery", "customs fee", "electricity (?:will be )?(?:disconnected|cut)", "loan (?:approved|sanctioned)",
        "work from home", "part[- ]time job", "earn (?:rs|₹|\\$|usd)", "investment plan", "double your", "crypto",
        "hi m[ou]m", "hello m[ou]m", "new number", "this is my new number",
        "premio", "ganaste", "has ganado", "você ganhou", "prêmio", "vous avez gagné", "gewonnen", "hai vinto",
        "selamat anda", "anda menang", "kazandınız", "вы выиграли", "مبروك ربحت", "जीत", "中奖", "当選", "당첨",
    )
    private val link = rx("(?:https?://|www\\.|bit\\.ly|tinyurl|t\\.co/|\\b[a-z0-9-]+\\.(?:[a-z]{2,6})/[^\\s]*)")

    /** India DLT header: 2-letter prefix, sender, optional type suffix. */
    private val dlt = Regex("^[A-Z]{2}-[A-Z0-9]{3,9}(?:-([PSTG]))?$")

    // ---- Classification ----

    /** Alphanumeric sender IDs and short codes (3 to 8 digits) are businesses. */
    private val amountDigits = Regex("\\d[\\d,.\\s]*\\d|\\d")

    /** Money amounts in [text], in any currency ("Rs 1,200.00", "€12,50", "1.234,56 TL"). */
    fun amounts(text: String): List<Double> =
        money.findAll(text).mapNotNull { m ->
            amountDigits.find(m.value)?.value?.replace(" ", "")?.let { org.jusapps.jusms.search.QueryParser.amount(it, null) }
        }.toList()

    /**
     * A registered sender ID for service, transactional or government texts
     * ("AX-AXISBK-S", "-T", "-G"): carriers verify these headers and their
     * message templates, so scams don't come from them (they use phone
     * numbers or promotional "-P" headers).
     */
    fun isRegisteredSender(address: String): Boolean =
        dlt.find(address.trim().uppercase())?.groupValues?.getOrNull(1) in setOf("S", "T", "G")

    fun isBusinessSender(address: String): Boolean {
        val a = address.trim()
        if (a.any { it.isLetter() }) return true
        val digits = a.count { it.isDigit() }
        return digits in 3..8 && !a.startsWith("+")
    }

    /** The code an OTP message gives, if any. */
    fun otpCode(text: String): String? {
        val digits = Regex("(?<!\\d)\\d{4,8}(?!\\d)")
        otpCodeFirst.find(text)?.let { m -> return digits.findAll(m.value).lastOrNull()?.value }
        otpCjk.find(text)?.let { m -> return digits.find(m.value)?.value }
        (otpDigitsFirst.find(text) ?: otpUse.find(text))?.let { m -> return digits.find(m.value)?.value }
        return null
    }

    fun isOtp(text: String): Boolean =
        otpCodeFirst.containsMatchIn(text) || otpDigitsFirst.containsMatchIn(text) ||
            otpUse.containsMatchIn(text) || otpCjk.containsMatchIn(text)

    fun classify(address: String, body: String, isContact: Boolean, outgoing: Boolean, homeDialCode: String? = null): Verdict {
        if (outgoing) return Verdict("Personal", 0.6f)
        val text = body.take(2000)
        val business = isBusinessSender(address)
        val dltType = dlt.find(address.trim().uppercase())?.groupValues?.getOrNull(1)?.ifEmpty { null }
        val hasMoney = money.containsMatchIn(text)
        val hasDone = txnDone.containsMatchIn(text)
        val hasBank = txnWord.containsMatchIn(text)
        val hasPromo = promoWord.containsMatchIn(text)
        val hasOptOut = optOut.containsMatchIn(text)
        val hasLink = link.containsMatchIn(text)
        val hasSpam = spamWord.containsMatchIn(text)
        val scam = SpamSignals.analyze(address, text, isContact, homeDialCode)

        // Overwhelming scam signs beat everything, even a code in the text.
        if (scam.score >= 0.9f) return Verdict("Spam", 0.95f)
        // Codes next: the most time-critical and the clearest.
        if (isOtp(text)) return Verdict("OTP", 0.95f)

        if (!business) {
            if (isContact) return Verdict("Personal", 0.95f)
            // Smishing usually comes from long numbers.
            if (scam.score >= 0.8f) return Verdict("Spam", 0.92f)
            if (scam.likely) return Verdict("Spam", 0.75f)
            if (hasSpam) return Verdict("Spam", if (hasLink) 0.9f else 0.75f)
            if (hasLink && hasPromo) return Verdict("Spam", 0.6f)
            if (hasLink && scam.score > 0f && (hasMoney || deliveryWord.containsMatchIn(text))) return Verdict("Spam", 0.6f)
            // Some signs, not enough: let the model look.
            if (scam.score >= 0.3f) return Verdict("Spam", 0.55f)
            // Banks and businesses also text from long numbers (US 10DLC, WhatsApp-style).
            if (hasMoney && hasDone) return Verdict("Transactions", 0.7f)
            if (billWord.containsMatchIn(text)) return Verdict("Bills", 0.6f)
            if (hasOptOut || hasPromo) return Verdict("Promotions", 0.6f)
            return Verdict("Personal", 0.7f)
        }

        // A registered (verified) sender is Spam only on overwhelming signs (above):
        // banks' own texts say "account blocked", "KYC pending", "Not you? SMS BLOCK".
        val registered = dltType in setOf("S", "T", "G")
        if (!registered) {
            if (scam.score >= 0.8f) return Verdict("Spam", 0.8f)
            if (hasSpam && hasLink) return Verdict("Spam", 0.7f)
            if (scam.likely) return Verdict("Spam", 0.6f)
        }

        if (hasMoney && (hasDone || hasBank)) {
            if (hasDone && !(hasPromo && !hasBank)) return Verdict("Transactions", 0.9f)
            if (billWord.containsMatchIn(text)) return Verdict("Bills", 0.8f)
            if (hasPromo || hasOptOut) return Verdict("Promotions", 0.6f)
            return Verdict("Transactions", 0.65f)
        }
        if (billWord.containsMatchIn(text)) {
            return Verdict("Bills", if (hasPromo || hasOptOut) 0.6f else if (hasMoney) 0.85f else 0.7f)
        }
        if (deliveryWord.containsMatchIn(text)) {
            return Verdict("Deliveries", if (hasPromo || hasOptOut) 0.6f else 0.85f)
        }
        if (dltType == "P") return Verdict("Promotions", 0.9f)
        if (hasPromo && hasOptOut) return Verdict("Promotions", 0.9f)
        if (hasPromo) return Verdict("Promotions", if (hasLink) 0.8f else 0.7f)
        if (hasOptOut) return Verdict("Promotions", 0.65f)
        if (dltType == "G") return Verdict("Updates", 0.85f)
        if (hasSpam && !registered) return Verdict("Spam", 0.55f)
        return Verdict("Updates", 0.55f)
    }
}
