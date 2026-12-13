package org.jusapps.jusms.data

import org.jusapps.jusms.classify.RuleClassifier

/**
 * The key a business sender is grouped by, or null for people.
 *
 * India's DLT headers wrap the real sender in an operator/region prefix and
 * a message-type suffix: JD-JIONET-S, JE-JIONET-S and JM-JIONET-T are all
 * JIONET. Elsewhere a sender ID is its own key ("Uber", "AMAZON"), and a
 * short code is its digits.
 */
fun senderKey(address: String): String? =
    if (RuleClassifier.isBusinessSender(address)) normalizeAddress(address).filter { it.isLetterOrDigit() }.ifEmpty { null } else null

/** A sender group's display name from a key or prefix: "JIONET" -> "Jionet", "JIO" -> "Jio". */
fun groupTitle(key: String): String =
    if (key.any { it.isDigit() }) key else key.lowercase().replaceFirstChar { it.uppercase() }

object SenderGroups {
    /** Several sender keys that look like one company, e.g. JIONET, JIOSVC and JIOPAY. */
    data class Suggestion(val prefix: String, val name: String, val keys: List<String>)

    private const val MIN_PREFIX = 3

    /**
     * Groups of [keys] that share a leading name of three letters or more,
     * biggest first. Keys already in a group and dismissed prefixes are
     * skipped. Only a suggestion: the user confirms, renames, or unticks a
     * sender that doesn't belong (AIRTEL and AIRINDIA share a prefix too).
     */
    fun suggest(keys: Collection<String>, grouped: Set<String>, dismissed: Set<String>): List<Suggestion> {
        val candidates = keys.asSequence()
            .filter { it !in grouped && it.length >= 5 && it.take(MIN_PREFIX).all { c -> c.isLetter() } }
            .distinct()
            .toList()
        return candidates.groupBy { it.take(MIN_PREFIX) }
            .values
            .filter { it.size >= 2 }
            .map { members ->
                val prefix = commonPrefix(members)
                Suggestion(prefix, groupTitle(prefix), members.sorted())
            }
            .filter { it.prefix !in dismissed }
            .sortedByDescending { it.keys.size }
    }

    /**
     * The company's own name for a group, from its messages: the most common
     * word starting with [prefix] ("Team Jio", "open Airtel app"), or null.
     */
    fun nameFromMessages(prefix: String, texts: List<String>): String? {
        if (prefix.length < MIN_PREFIX) return null
        val word = Regex("(?<![\\p{L}])(" + Regex.escape(prefix) + "\\p{L}{0,9})(?![\\p{L}])", RegexOption.IGNORE_CASE)
        return texts.flatMap { t -> word.findAll(t).map { it.groupValues[1] }.toList() }
            .groupingBy { it.lowercase() }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
            ?.replaceFirstChar { it.uppercase() }
    }

    private fun commonPrefix(keys: List<String>): String {
        var p = keys.first()
        for (k in keys) while (!k.startsWith(p)) p = p.dropLast(1)
        return p.trimEnd { !it.isLetter() }
    }

    private val linkRx = Regex("(?:https?://|www\\.)\\S+|\\b\\S+\\.(?:com|in|co|me|ly|link|app|io|org|net)/\\S*", RegexOption.IGNORE_CASE)
    // Anything with a digit in it: amounts, dates, codes, masked numbers, reference IDs.
    private val variable = Regex("[\\p{L}*]*\\d[\\p{L}\\d.,:/*#-]*")
    private val space = Regex("\\s+")

    /**
     * A message with its changing parts blanked out. Two messages with the
     * same template ("Your OTP is 4821" / "Your OTP is 9930") match.
     */
    fun template(body: String): String {
        synchronized(templates) { templates[body] }?.let { return it }
        val t = body.lowercase()
            .replace(linkRx, "<link>")
            .replace(variable, "#")
            .replace(space, " ")
            .trim()
        synchronized(templates) { templates[body] = t }
        return t
    }

    // Recent templates by body: a big chat rebuilds its rows often (filters,
    // unfolding) and the regexes are the slow part. Least recently used go.
    private val templates = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 6000
    }

    /** Whether two messages are the same template, long enough not to match by chance. */
    fun similar(a: String, b: String): Boolean {
        val ta = template(a)
        return ta.length >= 24 && ta == template(b)
    }
}
