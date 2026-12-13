package org.jusapps.jusms.classify

import java.net.IDN

/**
 * Checks a link before it opens: where it really goes, and the signs that it
 * may be a scam. Only web pages (http, https) can be opened. Schemes that run
 * code or open other apps (javascript:, data:, intent:, file:, content:...)
 * never are.
 *
 * Plain Kotlin (no android.net.Uri), so it runs in unit tests.
 */
object LinkSafety {
    enum class Level { Ok, Caution, Danger, Blocked }

    data class Verdict(
        /** What would open, with hidden characters removed. */
        val url: String,
        /** The host the browser would really go to, in plain letters ("xn--…" for international ones). */
        val host: String,
        /** The host in international letters, when it has any. */
        val hostUnicode: String?,
        /** The part that names the site ("example.co.in"), to show in bold. */
        val site: String,
        val level: Level,
        val reasons: List<String>,
    )

    /** Zero-width and direction-control characters: invisible, and able to make a link read as something else. */
    private val hidden = Regex("[\\u00AD\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u2064\\u2066-\\u2069\\uFEFF]")
    private val schemeRx = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):")
    private val ipv4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    fun check(raw: String, senderIsContact: Boolean, senderIsBusiness: Boolean, filedAsSpam: Boolean): Verdict {
        val reasons = ArrayList<String>()
        var weight = 0f
        fun add(reason: String, w: Float) { if (reason !in reasons) { reasons += reason; weight += w } }

        if (hidden.containsMatchIn(raw)) add("Contains hidden characters that can disguise where the link goes", 0.6f)
        var url = raw.replace(hidden, "").trim()
        val explicit = schemeRx.find(url)?.groupValues?.get(1)?.lowercase()
        // "example.com/x" has no scheme; "localhost:8080" would read as one, so only known ones count.
        if (explicit == null || (explicit !in setOf("http", "https") && !url.contains("://") && Regex("^[^:/]+:\\d").containsMatchIn(url))) {
            url = "https://$url"
        }
        val scheme = schemeRx.find(url)?.groupValues?.get(1)?.lowercase().orEmpty()
        val afterScheme = url.substring(scheme.length + 1)
        if (scheme != "http" && scheme != "https" || !afterScheme.startsWith("//")) {
            return Verdict(
                url, "", null, "", Level.Blocked,
                listOf("“$scheme:” links can run code or open other apps, so Jusms never opens them. You can still copy it."),
            )
        }
        val authority = afterScheme.removePrefix("//").substringBefore('/').substringBefore('?').substringBefore('#')
        val userInfo = authority.substringBeforeLast('@', "").takeIf { authority.contains('@') }
        val hostPort = authority.substringAfterLast('@')
        val port = if (hostPort.startsWith("[")) hostPort.substringAfter("]:", "") else hostPort.substringAfter(':', "")
        val hostRaw = (if (hostPort.startsWith("[")) hostPort.substringBefore("]") + "]" else hostPort.substringBefore(':'))
            .trimEnd('.').lowercase()
        if (hostRaw.isBlank()) {
            return Verdict(url, "", null, "", Level.Blocked, listOf("This isn't a complete web address. You can still copy it."))
        }

        val ascii = runCatching { IDN.toASCII(hostRaw, IDN.ALLOW_UNASSIGNED) }.getOrDefault(hostRaw).lowercase()
        val unicode = runCatching { IDN.toUnicode(ascii, IDN.ALLOW_UNASSIGNED) }.getOrDefault(hostRaw)
        if (ascii.split('.').any { it.startsWith("xn--") }) {
            add("Uses international letters that can look like a different site", 0.5f)
        }
        if (userInfo != null) add("The text before “@” is not the website. This link really goes to $ascii", 0.6f)
        if (ipv4.matches(ascii) || ascii.startsWith("[")) add("Goes to a bare IP address instead of a named website", 0.5f)
        if (port.isNotEmpty() && port != "80" && port != "443") add("Uses an unusual port ($port)", 0.3f)
        if (scheme == "http") add("Not a secure (https) connection", 0.1f)
        SpamSignals.linkSigns("$scheme://$ascii${url.substring(url.indexOf(authority) + authority.length)}").forEach { (reason, w) ->
            // Said more precisely above.
            if (reason != "disguised web address" && reason != "link to a bare IP address") add(reason.replaceFirstChar { it.uppercase() }, w)
        }
        when {
            filedAsSpam -> add("The message was filed as spam", 0.6f)
            !senderIsContact && !senderIsBusiness -> add("Sent by a number that isn't in your contacts", 0.1f)
        }

        val level = when {
            weight >= 0.5f -> Level.Danger
            reasons.isNotEmpty() -> Level.Caution
            else -> Level.Ok
        }
        return Verdict(url, ascii, unicode.takeIf { it != ascii }, site(ascii), level, reasons)
    }

    /** The registrable part of a host, roughly: "pay.sbi.co.in" → "sbi.co.in", "a.b.example.com" → "example.com". */
    fun site(host: String): String {
        if (ipv4.matches(host) || host.startsWith("[")) return host
        val labels = host.split('.')
        if (labels.size <= 2) return host
        val last = labels[labels.size - 1]
        val second = labels[labels.size - 2]
        // co.in, com.au, org.uk, gov.in, ac.jp …
        val take = if (last.length == 2 && second.length <= 3) 3 else 2
        return labels.takeLast(take).joinToString(".")
    }
}
