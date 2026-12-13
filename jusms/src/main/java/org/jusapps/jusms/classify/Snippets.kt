package org.jusapps.jusms.classify

/** Something in a message worth copying with one tap. */
data class Snippet(val label: String, val value: String, val kind: Kind) {
    enum class Kind { CODE, REFERENCE, COUPON, LINK }
}

/**
 * Finds the copyable parts of a message: the OTP code, reference and
 * transaction IDs, order, tracking, PNR and booking numbers, coupon codes
 * and links. Multilingual where the keywords differ by language.
 */
object Snippets {
    private const val MAX = 4

    private data class IdKind(val label: String, val pattern: String)

    // Specific kinds first: "Booking ref: X" is a booking, not a generic ref.
    private val idKinds = listOf(
        IdKind("Order", "order(?: id| no\\.?| number)?|pedido|commande|bestellung|ordine|pesanan|sipariş|заказ|订单号?|注文番号|주문번호"),
        IdKind("Tracking", "awb|tracking(?: id| no\\.?| number)?|consignment(?: no\\.?)?|shipment(?: id)?|rastreio|código de rastreo|sendungsnummer|kargo takip|运单号|快递单号"),
        IdKind("PNR", "pnr(?: no\\.?)?"),
        IdKind("Booking", "booking(?: id| ref(?:erence)?| no\\.?)?|confirmation(?: no\\.?| number| code)|reserva|réservation|buchungsnummer"),
        IdKind("Ticket", "ticket(?: id| no\\.?)?|case(?: id| no\\.?)|sr(?: no\\.?)?|service request(?: number)?|complaint(?: no\\.?)?|request id"),
        IdKind("Invoice", "invoice(?: no\\.?)?|bill(?: no\\.?| number)|factura|fatura|facture|rechnung"),
        IdKind("Policy", "policy(?: no\\.?| number)?|póliza|apólice"),
        IdKind("Customer", "customer id|cust(?:omer)? no\\.?|account id|consumer no\\.?|ca no\\.?"),
        IdKind("Ref", "upi ref(?:erence)?|ref(?:erence)?|utr|rrn|txn(?: id)?|transaction id|trans(?:action)? ref|referencia|referência|référence|referenz|riferimento|参考号|交易号"),
    )

    private val idRegexes = idKinds.map { k ->
        k.label to Regex(
            "(?<![\\p{L}])(?:${k.pattern})\\s*(?:#|:|-|no\\.?|is|=)?\\s*[:#-]?\\s*((?=[A-Z0-9/-]*\\d)[A-Z0-9][A-Z0-9/-]{3,29})",
            setOf(RegexOption.IGNORE_CASE),
        )
    }

    private val coupon = Regex(
        "(?<![\\p{L}])(?:use|apply|coupon|promo(?: code)?|code|voucher|cupón|cupom|gutscheincode)\\s*(?:code)?\\s*[:\"'-]?\\s*\"?([A-Z][A-Z0-9]{3,14})\\b",
        RegexOption.IGNORE_CASE,
    )
    private val link = Regex("(?:https?://|www\\.)[^\\s<>\"]+|\\b[a-z0-9-]+\\.(?:com|in|co|me|ly|link|app|io|org|net)/[^\\s<>\"]*", RegexOption.IGNORE_CASE)

    private fun clean(v: String) = v.trimEnd('.', ',', ')', '/', '-')

    fun find(body: String, category: String?): List<Snippet> {
        val out = LinkedHashMap<String, Snippet>()
        fun add(s: Snippet) {
            if (s.value.length >= 4 && s.value !in out && out.size < MAX) out[s.value] = s
        }
        val code = RuleClassifier.otpCode(body)
        if (code != null) add(Snippet("Code", code, Snippet.Kind.CODE))

        for ((label, rx) in idRegexes) {
            for (m in rx.findAll(body)) {
                val v = clean(m.groupValues[1])
                // IDs carry a digit; masked account numbers (XX1234) and amounts aren't IDs.
                if (v.none { it.isDigit() } || v == code) continue
                if (v.startsWith("XX", ignoreCase = true) || v.startsWith("**")) continue
                if (v.all { it.isDigit() || it == ',' || it == '.' } && v.length < 6) continue
                add(Snippet(label, v, Snippet.Kind.REFERENCE))
            }
        }
        if (category == "Promotions" || category == null || category == "Updates") {
            coupon.find(body)?.groupValues?.get(1)?.let { v ->
                // Coupons are uppercase codes, not words.
                if (v == v.uppercase() && v.any { it.isLetter() } && v != code) add(Snippet("Coupon", v, Snippet.Kind.COUPON))
            }
        }
        // Links in spam are the bait: never offer them.
        if (category != "Spam") {
            link.findAll(body).take(1).forEach { add(Snippet("Link", clean(it.value), Snippet.Kind.LINK)) }
        }
        return out.values.toList()
    }
}
