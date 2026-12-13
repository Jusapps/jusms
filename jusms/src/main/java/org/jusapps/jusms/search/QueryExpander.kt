package org.jusapps.jusms.search

import android.content.Context
import android.util.Log
import org.jusapps.jusms.llm.LlamaEngine
import org.jusapps.jusms.llm.ModelManager
import java.util.concurrent.ConcurrentHashMap

/**
 * Semantic search with the model already on the phone: it reads what the
 * person means and answers with the words such a message would contain.
 * "money I sent my landlord" -> rent, transfer, debited, upi, paid. Those
 * words then go through the ordinary index, so there's nothing extra to
 * download and nothing to index in the background.
 */
object QueryExpander {
    private const val TAG = "QueryExpander"
    private val cache = ConcurrentHashMap<String, List<String>>()

    private const val SYSTEM = """You turn a search of someone's SMS inbox into the words the matching messages would contain.
Answer with 4 to 8 lowercase keywords separated by commas, nothing else.
Use the words banks, shops, delivery and travel services, utilities and people really write in SMS: debited, credited, upi, otp, order, shipped, pnr, due, recharge, appointment.
Include brand or service names only when the search implies them.
If the search is not in English, give keywords in that language and in English.
Never repeat the search words themselves."""

    // Up to eight short keywords, comma separated.
    private const val GRAMMAR = """root ::= kw ("," " " kw){3,7}
kw ::= ch ch+ (" " ch ch+)?
ch ::= [^ ,\n"<>()\[\]{}/\\*.:;!?|#@=+_~`'0-9]"""

    /** Loads the model in the background so the first expansion is quicker. */
    suspend fun warm(context: Context) {
        ModelManager.activeModel(context)?.let { LlamaEngine.warm(context, it) }
    }

    /** Related words for [query], or empty when no model is on. Cached per query. */
    suspend fun expand(context: Context, query: String): List<String> {
        val key = query.trim().lowercase()
        if (key.isEmpty()) return emptyList()
        cache[key]?.let { return it }
        val model = ModelManager.activeModel(context) ?: return emptyList()
        val started = System.currentTimeMillis()
        val raw = LlamaEngine.complete(context, model, SYSTEM, "Search: $query", GRAMMAR, maxTokens = 48) ?: return emptyList()
        val typed = key.split(Regex("\\s+")).toSet()
        val words = raw.split(',')
            .map { it.trim().lowercase().trim('.', '"', '\'') }
            .filter { it.length >= 2 && it !in typed }
            // Several-word answers search by their longest word.
            .map { w -> if (' ' in w) w.split(' ').maxBy { it.length } else w }
            .distinct()
            .take(8)
        Log.i(TAG, "'$query' -> $words in ${System.currentTimeMillis() - started} ms")
        cache[key] = words
        return words
    }
}
