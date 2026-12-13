package org.jusapps.jusms.search

import android.content.Context
import android.util.Log
import org.jusapps.jusms.data.Message
import org.jusapps.jusms.llm.LlamaEngine
import org.jusapps.jusms.llm.ModelManager
import java.util.concurrent.ConcurrentHashMap

/** Settings for the conversation screen. */
object ConversationPrefs {
    private fun prefs(context: Context) = context.getSharedPreferences("conversation", Context.MODE_PRIVATE)

    /** Suggested replies from the on-device model. */
    fun smartReplies(context: Context) = prefs(context).getBoolean("smart_replies", true)
    fun setSmartReplies(context: Context, on: Boolean) = prefs(context).edit().putBoolean("smart_replies", on).apply()

    /** Previews of links people send (never business senders or spam). */
    fun linkPreviews(context: Context) = prefs(context).getBoolean("link_previews", true)
    fun setLinkPreviews(context: Context, on: Boolean) = prefs(context).edit().putBoolean("link_previews", on).apply()

    /** Ask before opening every link. Off: clean links open at once; risky ones are still checked. */
    fun confirmLinks(context: Context) = prefs(context).getBoolean("confirm_links", true)
    fun setConfirmLinks(context: Context, on: Boolean) = prefs(context).edit().putBoolean("confirm_links", on).apply()
}

/**
 * Reply suggestions for a conversation with a person, made on the phone by
 * the model already downloaded: three short replies, in the language and
 * script of the last message.
 */
object SmartReplies {
    private const val TAG = "SmartReplies"
    private val cache = ConcurrentHashMap<String, List<String>>()
    private val numbering = Regex("^\\s*\\d+[.)]\\s*")
    private val longDigits = Regex("\\d{5,}")

    private const val SYSTEM = """You suggest what the phone's owner could text back.
Give exactly three different short replies (1 to 6 words each) to the last message, natural and friendly.
Write them in the same language and script as the last message.
Separate them with " | ". No numbering, no quotes, no explanations."""

    private const val GRAMMAR = """root ::= r " | " r " | " r
r ::= [^|\n"<>*_#]{1,40}"""

    /** Cached suggestions for [last], if already made. */
    fun cached(last: Message): List<String>? = cache["${last.kind.key}:${last.id}"]

    suspend fun suggest(context: Context, history: List<Message>): List<String> {
        val last = history.lastOrNull() ?: return emptyList()
        if (last.outgoing || last.body.isBlank()) return emptyList()
        cached(last)?.let { return it }
        val model = ModelManager.activeModel(context) ?: return emptyList()
        val transcript = history.takeLast(6).joinToString("\n") { (if (it.outgoing) "Owner: " else "Them: ") + it.body.take(300) }
        val started = System.currentTimeMillis()
        val raw = LlamaEngine.complete(context, model, SYSTEM, "Conversation:\n$transcript\n\nReplies:", GRAMMAR, maxTokens = 60) ?: return emptyList()
        val replies = raw.split('|')
            .map { it.trim().replace(numbering, "").trim('.', ' ', '*') }
            // A small model sometimes invents phone numbers or echoes the message: drop those.
            .filter { r -> r.any { it.isLetter() } && !longDigits.containsMatchIn(r) && !r.equals(last.body.trim(), true) }
            .distinctBy { it.lowercase() }
            .take(3)
            // One lone suggestion is more noise than help.
            .takeIf { it.size >= 2 }.orEmpty()
        Log.i(TAG, "${replies.size} replies in ${System.currentTimeMillis() - started} ms")
        cache["${last.kind.key}:${last.id}"] = replies
        return replies
    }
}
