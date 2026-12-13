package org.jusapps.jusms.classify

import android.content.Context
import android.util.Log
import org.jusapps.jusms.data.CategoryStore
import org.jusapps.jusms.data.Contacts
import org.jusapps.jusms.data.MessageKind
import org.jusapps.jusms.data.SearchIndex
import org.jusapps.jusms.data.SmsRepository
import org.jusapps.jusms.llm.ModelManager

/**
 * The categorising pipeline. Every message is filed at once, by (in order)
 * the user's sender rules, then the keyword rules; when a model is chosen,
 * the rules' uncertain verdicts are queued and [ClassifyWorker] has the
 * model decide them in the background.
 */
object Categorizer {
    /** Bump when the rules change enough that old verdicts should be redone. */
    // 3: registered sender IDs aren't spam; the model's spam for business senders is checked.
    private const val RULES_VERSION = 3

    @Volatile private var dialCode: String? = null
    @Volatile private var dialCodeKnown = false

    /** This phone's country calling code, from the SIM or network. */
    fun homeDialCode(context: Context): String? {
        if (!dialCodeKnown) {
            val tm = context.getSystemService(android.telephony.TelephonyManager::class.java)
            dialCode = SpamSignals.dialCodeFor(tm?.simCountryIso?.ifBlank { null } ?: tm?.networkCountryIso)
            dialCodeKnown = true
        }
        return dialCode
    }

    private const val TAG = "Categorizer"

    /** Rule verdicts at or above this are final; below, the model re-checks. */
    const val CONFIDENT = 0.85f

    /** With custom categories, only near-certain rules skip the model. */
    private const val CONFIDENT_WITH_CUSTOM = 0.95f

    /**
     * Older messages are left to the rules unless the user asks for a full
     * re-check: with thousands in an inbox, the model would take hours.
     */
    const val AUTO_AI_DAYS = 30L

    fun autoAiSince(): Long = System.currentTimeMillis() - AUTO_AI_DAYS * 24 * 3600 * 1000

    fun threshold(store: CategoryStore) =
        if (store.hasCustomCategories()) CONFIDENT_WITH_CUSTOM else CONFIDENT

    data class Filed(val category: String, val queued: Boolean)

    /** Files one message. Returns its category and whether the model will re-check it. */
    fun file(
        context: Context, kind: MessageKind, msgId: Long, threadId: Long, address: String,
        body: String, date: Long, outgoing: Boolean, notifyChange: Boolean = true,
    ): Filed {
        val store = CategoryStore.get(context)
        index(context, store, kind, msgId, threadId, date, address, body)
        if (outgoing) {
            val category = store.latestIncomingCategory(threadId) ?: "Personal"
            store.put(kind, msgId, threadId, address, date, true, category, CategoryStore.SOURCE_OUTGOING, 1f, false, notifyChange)
            return Filed(category, false)
        }
        store.senderRule(address)?.let { category ->
            store.put(kind, msgId, threadId, address, date, false, category, CategoryStore.SOURCE_SENDER, 1f, false, notifyChange)
            return Filed(category, false)
        }
        val verdict = RuleClassifier.classify(address, body, Contacts.isContact(context, address), false, homeDialCode(context))
        val hasModel = ModelManager.activeModel(context) != null
        val queue = hasModel && body.isNotBlank() && verdict.confidence < threshold(store) && date >= autoAiSince()
        store.put(kind, msgId, threadId, address, date, false, verdict.category, CategoryStore.SOURCE_RULE, verdict.confidence, queue, notifyChange)
        return Filed(verdict.category, queue)
    }

    /**
     * Files every message the store hasn't seen (the first run files the
     * whole inbox this way) and forgets deleted ones. Rules only, so it's
     * quick; returns how many were added.
     */
    fun syncAll(context: Context): Int {
        val repo = SmsRepository(context)
        val store = CategoryStore.get(context)
        var added = 0
        val started = System.currentTimeMillis()

        // Unreadable (permission lost, say): change nothing rather than drop every category.
        val sms = repo.allSmsForSync() ?: run { Log.w(TAG, "Can't read SMS; sync skipped"); return 0 }
        val knownSms = store.knownIds(MessageKind.SMS)
        val newSms = sms.filter { it.id !in knownSms }
        // Oldest first, so a sent message can take its thread's category.
        store.batch {
            newSms.asReversed().forEach { m ->
                file(context, MessageKind.SMS, m.id, m.threadId, m.address, m.body, m.date, m.outgoing, notifyChange = false)
                added++
            }
        }
        store.prune(MessageKind.SMS, sms.mapTo(HashSet()) { it.id })

        // When the rules improve, re-file what the old rules decided (never
        // the user's choices, sender rules or the model's answers).
        val prefs = context.getSharedPreferences("categorizer", Context.MODE_PRIVATE)
        if (prefs.getInt("rules_version", 1) < RULES_VERSION) {
            val byRules = store.idsWithSource(MessageKind.SMS, CategoryStore.SOURCE_RULE)
            // The model's Spam for business senders that it may no longer call spam.
            val aiSpam = store.idsWithSourceIn(MessageKind.SMS, CategoryStore.SOURCE_AI, "Spam")
            var refiled = 0
            store.batch {
                sms.asReversed().forEach { m ->
                    val wrongSpam = m.id in aiSpam && !AiClassifier.spamAllowed(m.address, m.body, Contacts.isContact(context, m.address))
                    if ((m.id in byRules || wrongSpam) && !m.outgoing) {
                        file(context, MessageKind.SMS, m.id, m.threadId, m.address, m.body, m.date, false, notifyChange = false)
                        refiled++
                    }
                }
            }
            prefs.edit().putInt("rules_version", RULES_VERSION).apply()
            Log.i(TAG, "Re-filed $refiled messages with rules v$RULES_VERSION")
            added += refiled
        }

        val mms = repo.allMmsHeaders()
        val knownMms = store.knownIds(MessageKind.MMS)
        val newMms = mms.filter { it.first !in knownMms }
        store.batch {
            newMms.asReversed().forEach { (id, threadId, rest) ->
                val (date, outgoing) = rest
                val text = repo.mmsParts(id).first
                val address = repo.mmsAddressPublic(id, outgoing)
                file(context, MessageKind.MMS, id, threadId, address, text, date, outgoing, notifyChange = false)
                added++
            }
        }
        store.prune(MessageKind.MMS, mms.mapTo(HashSet()) { it.first })

        // Search index: anything filed before the index existed.
        val inIndex = SearchIndex.indexed(store.writableDatabase, MessageKind.SMS)
        val missing = sms.filter { it.id !in inIndex }
        if (missing.isNotEmpty()) {
            store.batch { missing.forEach { m -> index(context, store, MessageKind.SMS, m.id, m.threadId, m.date, m.address, m.body) } }
            Log.i(TAG, "Indexed ${missing.size} messages for search")
        }
        val mmsInIndex = SearchIndex.indexed(store.writableDatabase, MessageKind.MMS)
        mms.filter { it.first !in mmsInIndex }.takeIf { it.isNotEmpty() }?.let { list ->
            store.batch {
                list.forEach { (id, threadId, rest) ->
                    val text = repo.mmsParts(id).first
                    index(context, store, MessageKind.MMS, id, threadId, rest.first, repo.mmsAddressPublic(id, rest.second), text)
                }
            }
        }

        if (added > 0) Log.i(TAG, "Filed $added messages in ${System.currentTimeMillis() - started} ms")
        return added
    }

    private fun index(context: Context, store: CategoryStore, kind: MessageKind, id: Long, threadId: Long, date: Long, address: String, body: String) {
        // Searchable by the address and the contact's name.
        val sender = listOfNotNull(address, Contacts.name(context, address)).joinToString(" ")
        SearchIndex.put(store.writableDatabase, kind, id, threadId, date, address, sender, body)
    }
}
