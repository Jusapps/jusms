package org.jusapps.jusms.llm

import android.content.Context
import android.util.Log
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Small jobs for the on-device model, used wherever it helps: translating a
 * message and a second opinion on links. Each returns null when there's no
 * model, so callers just don't show the feature. Answers are cached.
 */
object Assist {
    private const val TAG = "Assist"
    private val translations = ConcurrentHashMap<String, String>()
    private val verdicts = ConcurrentHashMap<String, Verdict>()

    /** Whether a model is ready to use. */
    fun available(context: Context) = ModelManager.activeModel(context) != null

    /** The phone's language, by name in English ("Hindi", "Spanish"). */
    fun deviceLanguage(): String = Locale.getDefault().getDisplayLanguage(Locale.ENGLISH).ifBlank { "English" }

    private const val TRANSLATE = """You translate SMS messages.
Translate the message into %s. Keep numbers, amounts, dates, codes, links, names and brand names exactly as they are.
If it is already in %s, rewrite it unchanged.
Output only the translation."""

    // Plain text only: no "<think>" block (Qwen3 models open one unasked),
    // which also saves the tokens it would take.
    private const val TEXT_GRAMMAR = """root ::= [^<\n] [^<]*"""
    private val thinking = Regex("<think>[\\s\\S]*?</think>|</?think>")

    private val englishWords = setOf("the", "your", "you", "is", "to", "has", "have", "for", "and", "of", "will", "been", "please", "on", "in", "are", "be", "with", "this", "not")

    /**
     * Whether [text] may be in another language than the phone's: another
     * script, or Latin text that isn't English on an English phone. Only
     * then is Translate offered.
     */
    fun mightNeedTranslation(text: String): Boolean {
        val letters = text.filter { it.isLetter() }
        if (letters.length < 2) return false
        val device = android.icu.util.ULocale.addLikelySubtags(android.icu.util.ULocale.getDefault())
        val deviceScript = device.script.ifEmpty { "Latn" }
        // The text's main script.
        val scripts = letters.codePoints().toArray().groupBy {
            android.icu.lang.UScript.getShortName(android.icu.lang.UScript.getScript(it))
        }
        val main = scripts.maxByOrNull { it.value.size }?.key ?: return false
        if (main != deviceScript) return true
        if (main != "Latn") return false
        if (device.language != "en") return true
        val words = text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
        val english = words.count { it in englishWords }
        return english < 2 && words.size >= 3
    }

    /** [text] in [language] (the phone's language by default). */
    suspend fun translate(context: Context, text: String, language: String = deviceLanguage()): String? {
        val key = "$language\u0000$text"
        translations[key]?.let { return it }
        val model = ModelManager.activeModel(context) ?: return null
        val started = System.currentTimeMillis()
        val out = LlamaEngine.complete(
            context, model, TRANSLATE.format(language, language), text.take(1200), grammar = TEXT_GRAMMAR,
            // Some scripts take several tokens a character.
            maxTokens = (text.length * 2).coerceIn(48, 700),
        )?.replace(thinking, "")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        Log.i(TAG, "translated ${text.length} chars in ${System.currentTimeMillis() - started} ms")
        translations[key] = out
        return out
    }

    /** The model's read of a message with a link. Only ever adds caution. */
    data class Verdict(val suspicious: Boolean, val reason: String)

    private const val SCAM = """You check SMS messages for scams for the phone's owner.
Scams: fake prizes or refunds, urgent account or KYC blocks, fake delivery fees, unknown links asking to log in or pay, job offers asking for money, impersonated banks or companies.
Answer SAFE or SUSPICIOUS, then a colon and a reason of at most 12 words."""

    private const val SCAM_GRAMMAR = """root ::= ("SAFE" | "SUSPICIOUS") ": " [^\n]{3,90}"""

    /**
     * Whether the message carrying [url] reads like a scam to the model.
     * Null without a model. Small models misjudge: callers show a
     * "suspicious" answer as a hint and never treat "safe" as proof.
     */
    suspend fun checkLink(context: Context, sender: String, body: String, url: String): Verdict? {
        val key = "$sender\u0000$body\u0000$url"
        verdicts[key]?.let { return it }
        val model = ModelManager.activeModel(context) ?: return null
        val user = "From: $sender\nMessage: ${body.take(600)}\nLink: $url"
        val raw = LlamaEngine.complete(context, model, SCAM, user, SCAM_GRAMMAR, maxTokens = 32) ?: return null
        val verdict = Verdict(raw.startsWith("SUSPICIOUS"), raw.substringAfter(':').trim().trimEnd('.'))
        verdicts[key] = verdict
        return verdict
    }

    private val summaries = ConcurrentHashMap<String, String>()

    private const val SUMMARY = """You summarise an SMS conversation for the phone's owner.
Write one or two short sentences in %s: what it is about and anything to act on (amounts, dates, codes, deadlines).
No preamble, no bullet points."""

    /** A short summary of [messages] (oldest first), in the phone's language. */
    suspend fun summarise(context: Context, title: String, messages: List<org.jusapps.jusms.data.Message>): String? {
        val recent = messages.takeLast(15)
        val key = title + "\u0000" + recent.joinToString("|") { "${it.kind.key}:${it.id}" }
        summaries[key]?.let { return it }
        val model = ModelManager.activeModel(context) ?: return null
        val transcript = recent.joinToString("\n") { (if (it.outgoing) "Owner: " else "$title: ") + it.body.take(160).replace('\n', ' ') }
        val out = LlamaEngine.complete(context, model, SUMMARY.format(deviceLanguage()), transcript, TEXT_GRAMMAR, maxTokens = 80)
            ?.replace(thinking, "")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        summaries[key] = out
        return out
    }

    /** Something to put in the calendar: [allDay] when the message gives no time. */
    data class Event(val title: String, val startMillis: Long, val allDay: Boolean)

    // Words and shapes of a date or time, in a few common forms: a cheap
    // check before asking the model, so the menu offers it only where useful.
    private val dateHint = Regex(
        "(?i)\\b\\d{1,2}[-/.](\\d{1,2}|jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*([-/.]\\d{2,4})?\\b" +
            "|\\b(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\.? \\d{1,2}\\b|\\b\\d{1,2} (jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)" +
            "|\\b(today|tomorrow|tonight|monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b|\\b\\d{1,2}:\\d{2}\\b|\\b\\d{1,2} ?(am|pm)\\b",
    )

    /** Whether [text] seems to mention a date or time. */
    fun mentionsDate(text: String) = dateHint.containsMatchIn(text)

    /**
     * The event in [body] (received at [receivedAt]), or null: the model's
     * read (see [Insights]: once per message, quote-checked), else the rules'.
     */
    suspend fun findEvent(context: Context, body: String, receivedAt: Long, msgKey: String? = null): Event? {
        if (available(context)) {
            Insights.read(context, msgKey, body, receivedAt)?.event?.let { return Event(it.title, it.start, it.allDay) }
        }
        val w = org.jusapps.jusms.classify.EventRules.find(body, receivedAt) ?: return null
        return Event(fallbackTitle(body), w.millis(), allDay = w.minutes == null)
    }

    /** Without the model: the message's first words. */
    private fun fallbackTitle(body: String): String {
        val first = body.lineSequence().map { it.trim() }.firstOrNull { it.length > 3 }.orEmpty()
        return first.split(Regex("(?<=[.!?])\\s")).first().take(48).trim()
    }
}
