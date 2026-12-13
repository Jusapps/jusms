package org.jusapps.jusms.search

import android.content.Context
import org.jusapps.jusms.classify.RuleClassifier
import org.jusapps.jusms.data.CategoryStore
import org.jusapps.jusms.data.Contacts
import org.jusapps.jusms.data.MessageKind
import org.jusapps.jusms.data.SearchIndex
import org.jusapps.jusms.data.senderKey
import kotlin.math.ln

data class SearchHit(
    val kind: MessageKind,
    val id: Long,
    val threadId: Long,
    val address: String,
    val date: Long,
    val body: String,
    val category: String?,
    /** Word stems that matched, for highlighting. */
    val matched: Set<String>,
    /** Found only through the model's related words, not the typed ones. */
    val related: Boolean,
    val score: Double,
    /** A received message not yet read: the row shows the unread dot. */
    val unread: Boolean = false,
) {
    val key: String get() = "${kind.key}:$id"
}

data class SearchResult(
    val query: SearchQuery,
    val hits: List<SearchHit>,
    /** Typed word -> the indexed word searched instead ("amazn" -> "amazon"). */
    val corrected: Map<String, String>,
    /** Related words the on-device model added. */
    val related: List<String>,
    /** The category filter found nothing, so it was dropped. */
    val relaxed: Boolean,
)

/**
 * Message search over [SearchIndex]: the parsed filters (dates, amounts,
 * categories, sender, links), every typed word as a prefix with a few
 * synonyms, typo correction against the index's own vocabulary, sender
 * names (contacts, sender IDs, sender groups), and optionally related
 * words from the on-device model ([QueryExpander]).
 *
 * Ranking: rarer words count more (idf); messages matching more of the
 * query rank higher; ties go to the newest.
 */
object Searcher {
    private const val MAX_HITS = 200

    // A few always-on synonyms; the model adds more when it's on.
    private val synonyms: Map<String, List<String>> = mapOf(
        "money" to listOf("paid", "debited", "credited", "transfer", "upi", "sent", "received"),
        "salary" to listOf("salary", "payroll", "credited"),
        "rent" to listOf("rent", "landlord"),
        "landlord" to listOf("rent"),
        "cab" to listOf("uber", "ola", "ride", "lyft", "bolt", "grab"),
        "taxi" to listOf("uber", "ola", "ride", "lyft", "bolt", "grab"),
        "food" to listOf("swiggy", "zomato", "restaurant", "ubereats", "doordash", "deliveroo", "grabfood", "ifood", "rappi"),
        "flight" to listOf("airline", "boarding", "pnr", "indigo", "check-in"),
        "doctor" to listOf("clinic", "hospital", "appointment", "dr"),
        "electricity" to listOf("power", "bescom", "electric"),
    )

    private val unspaced = Regex("[\\u0E00-\\u0E7F\\u0E80-\\u0EFF\\u1000-\\u109F\\u1780-\\u17FF\\u3040-\\u30FF\\u3400-\\u4DBF\\u4E00-\\u9FFF\\uAC00-\\uD7AF]")
    private val link = Regex("(?:https?://|www\\.)\\S+|\\b\\S+\\.(?:com|in|co|me|ly|link|app|io|org|net)/\\S*", RegexOption.IGNORE_CASE)

    private fun ftsEscape(w: String) = w.replace("\"", "").replace("*", "")

    fun search(context: Context, raw: String, related: List<String> = emptyList()): SearchResult {
        val store = CategoryStore.get(context)
        val db = store.readableDatabase
        val custom = store.categories().filter { !it.builtin }.map { it.name }
        val q = QueryParser.parse(raw, customCategories = custom)
        val total = SearchIndex.count(db).coerceAtLeast(1)

        // Each typed word is a group: the word or any of its variants, as prefixes.
        data class Group(val label: String, val variants: List<String>, val weight: Double, val related: Boolean)
        val corrected = LinkedHashMap<String, String>()
        val groups = ArrayList<Group>()
        val groupNames = store.senderGroups()
        for (w in q.words) {
            val variants = LinkedHashSet<String>().apply {
                add(w)
                synonyms[w]?.let { addAll(it) }
                // A sender group's name finds its sender IDs: "jio" -> JIONET, JIOSVC...
                groupNames.filter { (_, name) -> name.equals(w, true) }.keys.forEach { add(it.lowercase()) }
            }
            groups += Group(w, variants.toList(), 1.0, false)
        }
        if (related.isNotEmpty()) {
            groups += Group("related", related.map { it.lowercase() }.filter { it !in q.words }.distinct(), 0.6, true)
        }

        // Find each group's messages.
        val docs = HashMap<String, SearchIndex.Doc>()
        val matchedBy = HashMap<String, MutableSet<Int>>()
        val stems = HashMap<String, MutableSet<String>>()
        val dfs = HashMap<Int, Int>()
        fun collect(index: Int, found: List<SearchIndex.Doc>, stem: String) {
            found.forEach { d ->
                docs[d.key] = d
                matchedBy.getOrPut(d.key) { HashSet() } += index
                stems.getOrPut(d.key) { HashSet() } += stem
            }
        }
        groups.forEachIndexed { i, g ->
            var count = 0
            for (v in g.variants) {
                val found = if (unspaced.containsMatchIn(v)) SearchIndex.contains(db, v) else SearchIndex.match(db, "${ftsEscape(v)}*")
                if (found.isEmpty() && !g.related && v == g.label && v.length >= 4 && !unspaced.containsMatchIn(v)) {
                    // Nothing for the word as typed: try the closest word in the index.
                    nearest(db, v)?.let { fix ->
                        corrected[v] = fix
                        val fixed = SearchIndex.match(db, "${ftsEscape(fix)}*")
                        collect(i, fixed, fix)
                        count += fixed.size
                    }
                } else {
                    collect(i, found, v)
                    count += found.size
                }
            }
            dfs[i] = count
        }
        // Quoted phrases must match exactly.
        var phraseKeys: Set<String>? = null
        for (p in q.phrases) {
            val found = if (unspaced.containsMatchIn(p)) SearchIndex.contains(db, p) else SearchIndex.match(db, "\"${ftsEscape(p)}\"")
            found.forEach { d -> docs[d.key] = d; stems.getOrPut(d.key) { HashSet() } += p }
            val keys = found.map { it.key }.toSet()
            phraseKeys = phraseKeys?.intersect(keys) ?: keys
        }

        // Only filters ("bills last month", "over 500"): the newest messages in range.
        if (groups.isEmpty() && q.phrases.isEmpty()) {
            SearchIndex.recent(db, q.since, q.until).forEach { docs[it.key] = it }
        }

        val candidates = docs.values.filter { d -> phraseKeys == null || d.key in phraseKeys!! }
        val categories = store.categoriesFor(candidates.map { it.kind to it.id })

        fun passes(d: SearchIndex.Doc, withCategory: Boolean): Boolean {
            if (q.since != null && d.date < q.since) return false
            if (q.until != null && d.date >= q.until) return false
            if (withCategory && q.categories.isNotEmpty() && categories[d.kind to d.id] !in q.categories) return false
            if (q.sender != null && !senderMatches(context, d.address, q.sender, groupNames)) return false
            if (q.hasLink && !link.containsMatchIn(d.body)) return false
            if (q.minAmount != null || q.maxAmount != null) {
                val amounts = RuleClassifier.amounts(d.body)
                val exact = q.minAmount != null && q.minAmount == q.maxAmount
                if (amounts.none { a ->
                        if (exact) kotlin.math.abs(a - q.minAmount!!) < 0.5
                        else (q.minAmount == null || a >= q.minAmount) && (q.maxAmount == null || a <= q.maxAmount)
                    }) return false
            }
            return true
        }
        var relaxed = false
        var kept = candidates.filter { passes(it, true) }
        if (kept.isEmpty() && q.categories.isNotEmpty() && candidates.isNotEmpty()) {
            kept = candidates.filter { passes(it, false) }
            relaxed = kept.isNotEmpty()
        }

        val typed = groups.indices.filter { !groups[it].related }
        val hits = kept.map { d ->
            val by = matchedBy[d.key].orEmpty()
            var score = by.sumOf { i -> groups[i].weight * ln(1.0 + total.toDouble() / (dfs[i] ?: 1).coerceAtLeast(1)) }
            if (typed.isNotEmpty() && typed.all { it in by }) score += 2.0 // every typed word
            if (q.categories.isNotEmpty() && categories[d.kind to d.id] in q.categories) score += 1.0
            if (d.key in (phraseKeys ?: emptySet())) score += 2.0
            SearchHit(
                d.kind, d.id, d.threadId, d.address, d.date, d.body, categories[d.kind to d.id],
                stems[d.key].orEmpty(), related = by.isNotEmpty() && by.all { groups[it].related }, score = score,
            )
        }.sortedWith(compareByDescending<SearchHit> { it.score }.thenByDescending { it.date }).take(MAX_HITS)

        return SearchResult(q, hits, corrected, groups.filter { it.related }.flatMap { it.variants }, relaxed)
    }

    private fun senderMatches(context: Context, address: String, sender: String, groups: Map<String, String>): Boolean {
        if (address.contains(sender, true)) return true
        val key = senderKey(address)
        if (key != null && groups[key]?.contains(sender, true) == true) return true
        return Contacts.name(context, address)?.contains(sender, true) == true
    }

    /** The indexed word closest to [w] (one edit, two for long words), preferring common ones. */
    private fun nearest(db: android.database.sqlite.SQLiteDatabase, w: String): String? {
        val maxEdits = if (w.length >= 7) 2 else 1
        val candidates = SearchIndex.terms(db, w.take(2))
        return candidates
            .filter { (t, _) -> kotlin.math.abs(t.length - w.length) <= maxEdits && t != w }
            .mapNotNull { (t, n) -> editDistance(w, t, maxEdits)?.let { Triple(t, n, it) } }
            .sortedWith(compareBy<Triple<String, Int, Int>> { it.third }.thenByDescending { it.second })
            .firstOrNull()?.first
    }

    /** Levenshtein distance, or null when over [limit]. */
    fun editDistance(a: String, b: String, limit: Int): Int? {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                rowMin = minOf(rowMin, cur[j])
            }
            if (rowMin > limit) return null
            prev = cur
        }
        return prev[b.length].takeIf { it <= limit }
    }
}
