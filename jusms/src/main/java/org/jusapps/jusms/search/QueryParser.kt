package org.jusapps.jusms.search

import java.util.Calendar
import java.util.Locale

/**
 * What a search box query means: the words to look for, and the filters
 * people type in plain language ("amazon orders last month", "payments
 * above 500", "otp from hdfc yesterday", "factura de luz", "पिछले महीने बिल").
 *
 * Multilingual by design: dates, amounts, categories and filler words are
 * recognised in the major languages SMS arrive in. Whatever isn't a filter
 * stays a word to search for.
 */
data class SearchQuery(
    val raw: String,
    /** Words to find, lowercased, filler removed. */
    val words: List<String>,
    /** "Exact phrases" the user quoted. */
    val phrases: List<String>,
    /** Built-in categories the query names ("orders" -> Deliveries). */
    val categories: Set<String>,
    val since: Long?,
    val until: Long?,
    val minAmount: Double?,
    val maxAmount: Double?,
    /** "from X": a sender, group or contact name fragment. */
    val sender: String?,
    val hasLink: Boolean,
    /** What was understood, as chips: "Last month", "Over 500", "Deliveries", "From amazon". */
    val chips: List<String>,
) {
    val isEmpty: Boolean get() = words.isEmpty() && phrases.isEmpty() && categories.isEmpty() &&
        since == null && minAmount == null && maxAmount == null && sender == null && !hasLink
}

object QueryParser {
    private fun rx(p: String) = Regex(p, setOf(RegexOption.IGNORE_CASE))

    /** Category words in many languages; the key is the built-in category. */
    val categoryWords: Map<String, List<String>> = mapOf(
        "OTP" to listOf(
            "otp", "otps", "code", "codes", "verification", "password", "passcode", "pin",
            "código", "codigo", "códigos", "verificación", "verificação", "contraseña", "senha",
            "code de vérification", "bestätigungscode", "codice", "ओटीपी", "कोड", "验证码", "認証コード", "인증번호",
            "код", "doğrulama", "kode", "رمز",
        ),
        "Transactions" to listOf(
            "payment", "payments", "paid", "pay", "debit", "debited", "credit", "credited", "spent", "spend",
            "transaction", "transactions", "txn", "transfer", "transfers", "upi", "received", "refund", "refunds",
            "pago", "pagos", "pagamento", "pagamentos", "transferencia", "transferência", "paiement", "virement",
            "zahlung", "überweisung", "pagamento", "भुगतान", "लेनदेन", "डेबिट", "क्रेडिट", "付款", "支付", "转账",
            "支払い", "振込", "결제", "이체", "платеж", "платёж", "перевод", "ödeme", "pembayaran", "transfer", "دفع", "تحويل",
        ),
        "Bills" to listOf(
            "bill", "bills", "due", "dues", "invoice", "invoices", "emi", "recharge", "renewal", "premium", "utility", "utilities",
            "factura", "facturas", "fatura", "faturas", "conta de luz", "facture", "factures", "rechnung", "rechnungen",
            "bolletta", "बिल", "रिचार्ज", "账单", "請求", "請求書", "청구서", "요금", "счет", "счёт", "tagihan", "فاتورة",
        ),
        "Deliveries" to listOf(
            "order", "orders", "delivery", "deliveries", "parcel", "parcels", "package", "packages", "shipment", "shipped",
            "courier", "tracking", "booking", "bookings", "ticket", "tickets", "pnr", "flight", "flights", "train", "trains",
            "ride", "rides", "cab", "travel", "trip", "trips",
            "pedido", "pedidos", "envío", "envio", "entrega", "entregas", "encomenda", "viaje", "viagem", "vuelo", "voo",
            "commande", "commandes", "livraison", "colis", "vol", "bestellung", "lieferung", "paket", "flug", "ordine", "consegna",
            "ऑर्डर", "डिलीवरी", "टिकट", "订单", "快递", "机票", "注文", "配達", "予約", "주문", "배송", "예약",
            "заказ", "доставка", "билет", "sipariş", "kargo", "pesanan", "pengiriman", "tiket", "طلب", "توصيل", "شحنة",
        ),
        "Promotions" to listOf(
            "offer", "offers", "sale", "sales", "discount", "discounts", "coupon", "coupons", "promo", "promos", "cashback", "deal", "deals",
            "oferta", "ofertas", "promoción", "promoção", "desconto", "descuento", "offre", "offres", "promotion", "angebot", "rabatt",
            "offerta", "sconto", "ऑफर", "छूट", "优惠", "折扣", "割引", "セール", "할인", "скидка", "акция", "indirim", "diskon", "promo", "عرض", "خصم",
        ),
        "Spam" to listOf(
            "spam", "scam", "scams", "fraud", "phishing", "fake", "estafa", "fraude", "golpe", "arnaque", "betrug", "truffa",
            "धोखा", "फ्रॉड", "诈骗", "垃圾", "詐欺", "迷惑", "사기", "스팸", "мошенничество", "спам", "dolandırıcılık", "penipuan", "احتيال",
        ),
        "Personal" to listOf(
            "personal", "friends", "friend", "family", "chat", "chats", "people",
            "amigos", "amigo", "família", "familia", "amis", "famille", "freunde", "familie", "amici",
            "दोस्त", "परिवार", "朋友", "家人", "友達", "家族", "친구", "가족", "друзья", "семья", "arkadaş", "teman", "keluarga", "أصدقاء",
        ),
        "Updates" to listOf("updates", "alerts", "notices", "avisos", "alertas", "alertes", "mitteilungen", "अपडेट", "通知", "お知らせ", "알림", "уведомления"),
    )

    // Filler in many languages: never searched for on its own.
    private val filler = setOf(
        "the", "a", "an", "my", "me", "i", "for", "of", "in", "on", "at", "to", "with", "and", "or", "all", "show", "find", "search",
        "messages", "message", "sms", "texts", "text", "any", "some", "about", "did", "do", "get", "got", "is", "was", "are", "were",
        "it", "its", "by", "be", "been", "has", "have", "had", "how", "many", "much", "what", "when", "where", "which", "who", "why",
        "that", "this", "these", "those", "there", "as", "so", "if", "but", "not", "can", "could", "should", "would", "will", "from",
        "you", "your", "we", "our", "us", "they", "them", "he", "she", "his", "her", "him", "am", "ok", "okay", "please", "pls", "want",
        "before", "after", "than", "then", "into", "up", "out", "just", "also", "very", "more", "most", "such", "only", "own", "same", "too",
        "el", "la", "los", "las", "un", "una", "mis", "mi", "del", "de", "en", "y", "o", "mensajes", "mensaje",
        "o", "os", "as", "um", "uma", "meu", "minha", "meus", "minhas", "do", "da", "dos", "das", "no", "na", "mensagens",
        "le", "les", "des", "du", "un", "une", "mes", "mon", "ma", "et", "ou",
        "der", "die", "das", "ein", "eine", "meine", "mein", "und", "oder", "nachrichten",
        "il", "lo", "gli", "i", "miei", "messaggi",
        "का", "की", "के", "में", "को", "और", "मेरे", "मेरा", "मेरी", "सभी", "संदेश", "मैसेज",
        "的", "了", "我", "我的", "消息", "短信", "の", "を", "に", "は", "私", "メッセージ", "의", "을", "를", "내", "메시지",
        "мои", "мой", "мне", "и", "в", "на", "сообщения", "benim", "ve", "mesajlar", "saya", "dan", "pesan", "رسائل",
    )

    private val months = listOf(
        listOf("january", "jan", "enero", "janeiro", "janvier", "januar", "gennaio", "जनवरी"),
        listOf("february", "feb", "febrero", "fevereiro", "février", "februar", "febbraio", "फरवरी"),
        listOf("march", "mar", "marzo", "março", "mars", "märz", "मार्च"),
        listOf("april", "apr", "abril", "avril", "aprile", "अप्रैल"),
        listOf("may", "mayo", "maio", "mai", "maggio", "मई"),
        listOf("june", "jun", "junio", "junho", "juin", "juni", "giugno", "जून"),
        listOf("july", "jul", "julio", "julho", "juillet", "juli", "luglio", "जुलाई"),
        listOf("august", "aug", "agosto", "août", "aout", "अगस्त"),
        listOf("september", "sep", "sept", "septiembre", "setembro", "septembre", "settembre", "सितंबर"),
        listOf("october", "oct", "octubre", "outubro", "octobre", "oktober", "ottobre", "अक्टूबर"),
        listOf("november", "nov", "noviembre", "novembro", "novembre", "नवंबर"),
        listOf("december", "dec", "diciembre", "dezembro", "décembre", "dezember", "dicembre", "दिसंबर"),
    )

    private val today = rx("\\b(?:today|hoy|hoje|aujourd'hui|heute|oggi|hari ini|bugün)\\b|आज|今天|今日|오늘|сегодня|اليوم")
    private val yesterday = rx("\\b(?:yesterday|ayer|ontem|hier|gestern|ieri|kemarin|dün)\\b|कल|昨天|昨日|어제|вчера|أمس")
    private val thisWeek = rx("\\bthis week\\b|\\besta semana\\b|\\bcette semaine\\b|\\bdiese woche\\b|\\bquesta settimana\\b|इस हफ्ते|इस सप्ताह|本周|这周|今週|이번 주|на этой неделе|bu hafta|minggu ini")
    private val lastWeek = rx("\\blast week\\b|\\bpast week\\b|\\bla semana pasada\\b|\\bsemana passada\\b|\\bla semaine dernière\\b|\\bletzte woche\\b|\\bsettimana scorsa\\b|पिछले हफ्ते|पिछले सप्ताह|上周|上星期|先週|지난주|на прошлой неделе|geçen hafta|minggu lalu")
    private val thisMonth = rx("\\bthis month\\b|\\beste mes\\b|\\beste mês\\b|\\bce mois\\b|\\bdiesen monat\\b|\\bquesto mese\\b|इस महीने|本月|这个月|今月|이번 달|в этом месяце|bu ay|bulan ini")
    private val lastMonth = rx("\\blast month\\b|\\bpast month\\b|\\bel mes pasado\\b|\\bmês passado\\b|\\ble mois dernier\\b|\\bletzten monat\\b|\\bletzter monat\\b|\\bmese scorso\\b|पिछले महीने|上个月|上月|先月|지난달|в прошлом месяце|geçen ay|bulan lalu|الشهر الماضي")
    private val thisYear = rx("\\bthis year\\b|\\beste año\\b|\\beste ano\\b|\\bcette année\\b|\\bdieses jahr\\b|इस साल|今年|올해|в этом году|bu yıl|tahun ini")
    private val lastYear = rx("\\blast year\\b|\\bel año pasado\\b|\\bano passado\\b|\\bl'année dernière\\b|\\bletztes jahr\\b|पिछले साल|去年|작년|в прошлом году|geçen yıl|tahun lalu")
    private val lastN = rx("(?:\\b(?:last|past)|\\búltimos|\\búltimas|\\bderniers|\\bdernières|\\bletzten|\\bultimi|पिछले)\\s+(\\d{1,3})\\s*(days?|weeks?|months?|días|dias|semanas|meses|jours|semaines|mois|tage|wochen|monate|giorni|settimane|mesi|दिन|हफ्ते|सप्ताह|महीने)")
    private val year = Regex("(?<!\\d)(20\\d{2})(?!\\d)")

    private const val NUM = "(\\d{1,3}(?:[,.]\\d{2,3})+|\\d+(?:\\.\\d+)?)\\s*(k|K|lakh|lakhs|lac|L|cr|crore|m|M|mil)?"
    private const val CUR = "(?:rs\\.?|inr|₹|\\$|usd|eur|€|gbp|£|aed|sar|r\\$|brl|mxn|ngn|₦|kes|ksh|idr|rp|php|₱|¥|jpy|cny|rmb|krw|₩|try|₺|rub|₽|zar|egp|pkr|bdt|৳|lkr|npr)"
    private val over = rx("(?:\\b(?:above|over|more than|greater than|at least|min|minimum|más de|mayor (?:a|que)|acima de|mais de|plus de|au moins|über|mehr als|mindestens|oltre|più di|lebih dari|en az)|>=?|से ज्यादा|से अधिक|以上|超过|이상|больше|свыше|fazla)\\s*$CUR?\\s*$NUM\\s*$CUR?(?:\\s*(?:से ज्यादा|से अधिक|以上|이상|fazla))?")
    private val under = rx("(?:\\b(?:below|under|less than|at most|max|maximum|menos de|abaixo de|moins de|unter|weniger als|höchstens|meno di|kurang dari|en fazla)|<=?|से कम|以下|少于|이하|меньше|до)\\s*$CUR?\\s*$NUM\\s*$CUR?(?:\\s*(?:से कम|以下|이하))?")
    private val between = rx("\\b(?:between|entre|zwischen|tra)\\s*$CUR?\\s*$NUM\\s*$CUR?\\s*(?:and|y|e|et|und|-|to)\\s*$CUR?\\s*$NUM\\s*$CUR?")
    private val exact = rx("$CUR\\s*$NUM|$NUM\\s*$CUR")
    private val fromRx = rx("(?:\\b(?:from|sent by|von|desde|par)\\s+(\"[^\"]+\"|[\\p{L}\\p{N}&.'-]+))|([\\p{L}\\p{N}&.'-]+)\\s+से\\s+(?:आए|आया|भेजे)")
    private val links = rx("\\b(?:with links?|links?|enlaces?|liens?|links?|लिंक|链接|リンク|링크|ссылк\\w*)\\b")
    private val quoted = Regex("\"([^\"]+)\"")
    private val tokenRx = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}\\p{M}@._'/-]*")

    fun amount(n: String, suffix: String?): Double? {
        val clean = if (Regex("^\\d{1,3}(?:,\\d{2,3})+(?:\\.\\d+)?$").matches(n)) n.replace(",", "")
        else if (Regex("^\\d{1,3}(?:\\.\\d{3})+,\\d{1,2}$").matches(n)) n.replace(".", "").replace(",", ".") // 1.234,56
        else if (Regex("^\\d{1,3}(?:\\.\\d{3})+$").matches(n)) n.replace(".", "") // 1.000.000 (European)
        else n.trimEnd('.', ',').replace(",", ".")
        val v = clean.toDoubleOrNull() ?: return null
        return v * when (suffix?.lowercase()) {
            "k" -> 1_000.0
            "lakh", "lakhs", "lac", "l" -> 100_000.0
            "cr", "crore" -> 10_000_000.0
            "m", "mil" -> 1_000_000.0
            else -> 1.0
        }
    }

    fun parse(input: String, now: Long = System.currentTimeMillis(), customCategories: Collection<String> = emptyList()): SearchQuery {
        var q = " " + input.trim() + " "
        val chips = ArrayList<String>()
        val phrases = quoted.findAll(q).map { it.groupValues[1].trim().lowercase() }.filter { it.isNotEmpty() }.toList()
        q = q.replace(quoted, " ")

        fun cut(r: Regex): MatchResult? = r.find(q)?.also { m -> q = q.removeRange(m.range).let { " $it " } }

        // Amounts first: "under 500" must not leave "500" as a word.
        var minA: Double? = null
        var maxA: Double? = null
        cut(between)?.let { m ->
            minA = amount(m.groupValues[1], m.groupValues[2].ifEmpty { null })
            maxA = amount(m.groupValues[3], m.groupValues[4].ifEmpty { null })
        }
        cut(over)?.let { m -> minA = amount(m.groupValues[1], m.groupValues[2].ifEmpty { null }) }
        cut(under)?.let { m -> maxA = amount(m.groupValues[1], m.groupValues[2].ifEmpty { null }) }
        if (minA == null && maxA == null) {
            cut(exact)?.let { m ->
                val n = m.groupValues[1].ifEmpty { m.groupValues[3] }
                val s = m.groupValues[2].ifEmpty { m.groupValues[4] }.ifEmpty { null }
                amount(n, s)?.let { v -> minA = v; maxA = v }
            }
        }
        when {
            minA != null && maxA != null && minA == maxA -> chips += "Amount ${fmt(minA!!)}"
            minA != null && maxA != null -> chips += "${fmt(minA!!)}–${fmt(maxA!!)}"
            minA != null -> chips += "Over ${fmt(minA!!)}"
            maxA != null -> chips += "Under ${fmt(maxA!!)}"
        }

        // Dates.
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        fun startOfDay(c: Calendar) = (c.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        var since: Long? = null
        var until: Long? = null
        val day = 86_400_000L
        val sod = startOfDay(cal).timeInMillis
        val ln = cut(lastN)
        if (ln != null) {
            val n = ln.groupValues[1].toInt()
            val unit = ln.groupValues[2].lowercase()
            val days = when {
                unit.startsWith("week") || unit.startsWith("seman") || unit.startsWith("wochen") || unit.startsWith("settiman") || unit == "हफ्ते" || unit == "सप्ताह" -> n * 7
                unit.startsWith("month") || unit.startsWith("mes") || unit == "mois" || unit.startsWith("monat") || unit == "mesi" || unit == "महीने" -> n * 30
                else -> n
            }
            since = sod - (days - 1) * day
            chips += "Last $n ${if (days == n) "days" else if (days == n * 7) "weeks" else "months"}"
        } else if (cut(lastWeek) != null) {
            val c = startOfDay(cal).apply { set(Calendar.DAY_OF_WEEK, firstDayOfWeek); add(Calendar.WEEK_OF_YEAR, -1) }
            since = c.timeInMillis; until = c.timeInMillis + 7 * day; chips += "Last week"
        } else if (cut(thisWeek) != null) {
            val c = startOfDay(cal).apply { set(Calendar.DAY_OF_WEEK, firstDayOfWeek) }
            since = c.timeInMillis; chips += "This week"
        } else if (cut(lastMonth) != null) {
            val c = startOfDay(cal).apply { set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, -1) }
            since = c.timeInMillis
            until = (c.clone() as Calendar).apply { add(Calendar.MONTH, 1) }.timeInMillis
            chips += "Last month"
        } else if (cut(thisMonth) != null) {
            since = startOfDay(cal).apply { set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis; chips += "This month"
        } else if (cut(lastYear) != null) {
            val c = startOfDay(cal).apply { set(Calendar.DAY_OF_YEAR, 1); add(Calendar.YEAR, -1) }
            since = c.timeInMillis; until = (c.clone() as Calendar).apply { add(Calendar.YEAR, 1) }.timeInMillis; chips += "Last year"
        } else if (cut(thisYear) != null) {
            since = startOfDay(cal).apply { set(Calendar.DAY_OF_YEAR, 1) }.timeInMillis; chips += "This year"
        } else if (cut(yesterday) != null) {
            since = sod - day; until = sod; chips += "Yesterday"
        } else if (cut(today) != null) {
            since = sod; chips += "Today"
        } else {
            // A month name, maybe with a year: "march", "march 2025", "dezembro".
            val tokens = tokenRx.findAll(q.lowercase()).map { it.value }.toList()
            val mIndex = tokens.firstNotNullOfOrNull { t -> months.indexOfFirst { t in it }.takeIf { it >= 0 }?.let { it to t } }
            // "may" and "mar" are also words; only count them next to a year or alone-ish queries.
            val yr = year.find(q)?.groupValues?.get(1)?.toInt()
            if (mIndex != null && (mIndex.second.length > 3 || yr != null) && !(mIndex.second == "may" && yr == null)) {
                val (m, word) = mIndex
                val c = startOfDay(cal).apply {
                    set(Calendar.DAY_OF_MONTH, 1); set(Calendar.MONTH, m)
                    if (yr != null) set(Calendar.YEAR, yr) else if (timeInMillis > now) add(Calendar.YEAR, -1)
                }
                since = c.timeInMillis; until = (c.clone() as Calendar).apply { add(Calendar.MONTH, 1) }.timeInMillis
                q = q.replace(Regex("(?<![\\p{L}])" + Regex.escape(word) + "(?![\\p{L}])", RegexOption.IGNORE_CASE), " ")
                if (yr != null) q = q.replace(yr.toString(), " ")
                chips += c.getDisplayName(Calendar.MONTH, Calendar.LONG, Locale.getDefault()).orEmpty() + (if (yr != null) " $yr" else "")
            } else if (yr != null) {
                val c = startOfDay(cal).apply { set(Calendar.YEAR, yr); set(Calendar.DAY_OF_YEAR, 1) }
                since = c.timeInMillis; until = (c.clone() as Calendar).apply { add(Calendar.YEAR, 1) }.timeInMillis
                q = q.replace(yr.toString(), " ")
                chips += yr.toString()
            }
        }

        // Sender.
        var sender: String? = null
        fromRx.find(q)?.let { m ->
            sender = (m.groupValues[1].ifEmpty { m.groupValues[2] }).trim('"').trim()
            q = q.removeRange(m.range).let { " $it " }
            chips += "From $sender"
        }

        val hasLink = cut(links) != null
        if (hasLink) chips += "Has a link"

        // Categories: multi-word phrases first, then single words.
        val lower = q.lowercase()
        val categories = LinkedHashSet<String>()
        val consumed = HashSet<String>()
        val tokens = tokenRx.findAll(lower).map { it.value.trim('.', '\'', '/', '-') }.filter { it.isNotEmpty() }.toList()
        for ((cat, words) in categoryWords) {
            for (w in words) {
                val hit = if (w.contains(' ')) lower.contains(w) else w in tokens ||
                    // Unspaced scripts: the word may sit inside a run.
                    (w.any { it.code > 0x2E80 } && lower.contains(w))
                if (hit) { categories += cat; consumed += w.split(' ') }
            }
        }
        for (c in customCategories) {
            if (c.lowercase() in tokens || (c.contains(' ') && lower.contains(c.lowercase()))) { categories += c; consumed += c.lowercase().split(' ') }
        }
        chips += categories

        val words = tokens.filter { it !in filler && it !in consumed && (it.length > 1 || it.any { c -> c.code > 0x2E80 }) }.distinct()
        return SearchQuery(input, words, phrases, categories, since, until, minA, maxA, sender, hasLink, chips)
    }

    private fun fmt(v: Double): String = if (v % 1.0 == 0.0) "%,d".format(v.toLong()) else "%,.2f".format(v)
}
