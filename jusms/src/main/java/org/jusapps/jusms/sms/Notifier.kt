package org.jusapps.jusms.sms

import android.Manifest
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import kotlinx.coroutines.async
import androidx.core.content.ContextCompat
import org.jusapps.jusms.App
import org.jusapps.jusms.MainActivity
import org.jusapps.jusms.R
import org.jusapps.jusms.classify.RuleClassifier
import org.jusapps.jusms.classify.Snippets
import org.jusapps.jusms.data.CategoryStore
import org.jusapps.jusms.data.Contacts
import org.jusapps.jusms.data.Message
import org.jusapps.jusms.data.MessageKind
import org.jusapps.jusms.data.SmsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Message notifications, one per thread. A category set to notify goes to
 * the "Messages" channel (sound, heads-up), the others (Promotions and Spam
 * by default) to the silent channel. The buttons come from
 * [NotificationActions]: smart per message, or the user's own choice.
 */
object Notifier {
    private const val KEY_REPLY = "reply"
    const val EXTRA_THREAD_ID = "thread_id"
    /** The message a tap opens at ("sms:123"): it's scrolled to and gets the beat. */
    const val EXTRA_FOCUS = "focus"
    private const val EXTRA_ADDRESS = "address"
    private const val EXTRA_COPY = "copy"
    private const val EXTRA_COPY_LABEL = "copy_label"
    private const val EXTRA_IDS = "ids"
    private const val EXTRA_REMIND_AT = "remind_at"
    private const val EXTRA_REMIND_TITLE = "remind_title"
    private const val EXTRA_REMIND_KEY = "remind_key"
    private const val EXTRA_REMINDER_ID = "reminder_id"
    private const val EXTRA_CATEGORY = "category"
    /** What the model added to a thread's notification, kept so a later update doesn't drop it. */
    private val modelReplies = java.util.concurrent.ConcurrentHashMap<Long, List<String>>()
    /** Threads whose newest message the model is reading now: their notification says so. */
    private val reading: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val NO_AI = setOf("OTP", "Spam")
    // Tags keep these apart from the per-thread notifications (whose ids are thread ids).
    private const val TAG_MMS = "mms"
    private const val TAG_NOT_SENT = "not_sent"
    private const val TAG_UNSAVED = "unsaved"

    private fun canNotify(context: Context) =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun openThread(context: Context, threadId: Long, focus: Message? = null): PendingIntent =
        PendingIntent.getActivity(
            context, threadId.toInt(),
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_THREAD_ID, threadId)
                .apply { if (focus != null) putExtra(EXTRA_FOCUS, "${focus.kind.key}:${focus.id}") }
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun action(context: Context, action: String, slot: Int, threadId: Long, extras: Intent.() -> Unit = {}, mutable: Boolean = false): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java)
            .setAction(action)
            .putExtra(EXTRA_THREAD_ID, threadId)
            .apply(extras)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
        // One request code per thread and button, so threads don't overwrite each other.
        return PendingIntent.getBroadcast(context, threadId.toInt() * 8 + slot, intent, flags)
    }

    /** Shows (or updates) the notification for [threadId]'s unread messages. */
    fun incoming(context: Context, threadId: Long, category: String?) {
        val unread = SmsRepository(context).unreadInThread(threadId)
        if (unread.isNotEmpty()) show(context, threadId, unread, category)
    }

    /**
     * Adds the model's suggested replies to a notification already showing,
     * as tappable chips under Reply. Quietly: it doesn't alert again. Waits
     * at most [waitMs] for them (they're kept for the conversation screen
     * either way).
     */
    suspend fun addReplies(context: Context, threadId: Long, category: String?, waitMs: Long = 6_000) {
        if (!org.jusapps.jusms.search.ConversationPrefs.smartReplies(context)) return
        if (org.jusapps.jusms.llm.ModelManager.activeModel(context) == null) return
        val repo = SmsRepository(context)
        val unread = repo.unreadInThread(threadId)
        val latest = unread.lastOrNull() ?: return
        // Only people get suggestions; not business senders.
        if (latest.address.any { it.isLetter() } ||
            (RuleClassifier.isBusinessSender(latest.address) && Contacts.name(context, latest.address) == null)) return
        val history = repo.messages(threadId).sortedBy { it.date }.takeLast(6)
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).async {
            org.jusapps.jusms.search.SmartReplies.suggest(context, history)
        }
        val replies = kotlinx.coroutines.withTimeoutOrNull(waitMs) { job.await() }.orEmpty()
        // Still unread and still the newest? Then update it.
        if (replies.isNotEmpty() && repo.unreadInThread(threadId).lastOrNull()?.id == latest.id) {
            modelReplies[threadId] = replies
            show(context, threadId, unread, category, replies)
        }
    }

    /**
     * Whether the model will read a new message by itself ([Insights.Mode.AUTO],
     * and [org.jusapps.jusms.classify.Power] allows it now). If so, [threadId]'s
     * notification shows "Reading…" from the start, and no ✨ AI button.
     */
    fun willRead(context: Context, threadId: Long, body: String, category: String?): Boolean {
        val yes = category !in NO_AI && org.jusapps.jusms.llm.Insights.mode(context) == org.jusapps.jusms.llm.Insights.Mode.AUTO &&
            org.jusapps.jusms.llm.Assist.available(context) && org.jusapps.jusms.classify.Power.aiAllowed(context) &&
            org.jusapps.jusms.llm.Insights.worthReading(body)
        if (yes) reading += threadId
        return yes
    }

    /**
     * The model reads the newest unread message of [threadId] (see
     * [org.jusapps.jusms.llm.Insights]): as it arrives (after [willRead]), or
     * when ✨ AI is tapped ([manual]: read again, and a reminder already set
     * moves to the time it reads). Its event becomes the reminder, and the
     * notification is updated quietly. Waits at most [waitMs].
     */
    suspend fun readWithAi(context: Context, threadId: Long, category: String?, manual: Boolean = false, waitMs: Long = if (manual) 25_000 else 12_000) {
        val repo = SmsRepository(context)
        val latest = repo.unreadInThread(threadId).lastOrNull()
        if (latest == null || !org.jusapps.jusms.llm.Assist.available(context)) { reading -= threadId; return }
        val key = "${latest.kind.key}:${latest.id}"
        reading += threadId
        if (manual) refresh(context, threadId, category)
        try {
            kotlinx.coroutines.withTimeoutOrNull(waitMs) {
                org.jusapps.jusms.llm.Insights.read(context, key, latest.body, latest.date, force = manual)
            }
        } catch (e: Exception) {
            android.util.Log.w("Notifier", "reading with the model failed", e)
        } finally {
            reading -= threadId
        }
        // The reminder from what was read (or, if the model gave nothing, the rules).
        runCatching {
            if (manual) org.jusapps.jusms.finance.Reminders.afterRead(context, key, threadId, latest.address, latest.body, latest.date, category)
            else org.jusapps.jusms.finance.Reminders.auto(context, key, threadId, latest.address, latest.body, latest.date, category)
        }
        refresh(context, threadId, category)
    }

    /** Posts [threadId]'s notification again, without a sound (after a button changed something on it). */
    fun refresh(context: Context, threadId: Long, category: String?) {
        val unread = SmsRepository(context).unreadInThread(threadId)
        if (unread.isNotEmpty()) show(context, threadId, unread, category, modelReplies[threadId].orEmpty(), quiet = true)
    }

    /** Posts the notification for [messages] (oldest first) of [threadId]. */
    fun show(context: Context, threadId: Long, messages: List<Message>, category: String?, replies: List<String> = emptyList(), quiet: Boolean = false) {
        if (!canNotify(context) || messages.isEmpty()) return
        val repo = SmsRepository(context)
        val latest = messages.last()
        val name = CategoryStore.get(context).groupName(latest.address) ?: repo.titleFor(listOf(latest.address))
        // People (not business senders) get a conversation: shortcut, avatar, bubble.
        val isPerson = Contacts.name(context, latest.address) != null || !RuleClassifier.isBusinessSender(latest.address)
        val sender = if (isPerson) ConversationShortcuts.person(context, latest.address, name)
        else Person.Builder().setName(name).setKey(latest.address).build()
        val me = Person.Builder().setName("You").build()
        val style = NotificationCompat.MessagingStyle(me)
        messages.forEach { style.addMessage(it.body, it.date, sender) }

        val notify = CategoryStore.get(context).notifyFor(category)
        // A reminder already on the newest message (set by itself, or from here): shown, and removable.
        val latestKey = "${latest.kind.key}:${latest.id}"
        val reminderSet = runCatching { CategoryStore.get(context).reminderFor(latestKey) }.getOrNull()
            ?.takeIf { !it.done && it.at > System.currentTimeMillis() }
        val builder = NotificationCompat.Builder(context, if (notify) App.CHANNEL_MESSAGES else App.CHANNEL_QUIET)
            .setSmallIcon(R.drawable.ic_notification)
            .setStyle(style)
            .setSubText(
                listOfNotNull(
                    category,
                    if (threadId in reading) "Reading with AI…" else reminderSet?.let { "Reminder " + reminderWhen(context, it.at) },
                ).joinToString(" · ").ifEmpty { null }
            )
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            // Opens at the first message it shows (the oldest unread), which gets the beat.
            .setContentIntent(openThread(context, threadId, messages.first()))
            .setAutoCancel(true)
            // Adding suggestions later updates it without a second sound.
            .setOnlyAlertOnce(replies.isNotEmpty() || quiet)
            // Our own Copy button replaces Android's suggested copy chip.
            .setAllowSystemGeneratedContextualActions(false)
            // On a lock screen set to hide sensitive content: who and what stay hidden.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(context, if (notify) App.CHANNEL_MESSAGES else App.CHANNEL_QUIET)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(if (messages.size == 1) "New message" else "${messages.size} new messages")
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .build(),
            )
        if (isPerson) {
            val id = ConversationShortcuts.publish(context, threadId, sender)
            builder.setShortcutId(id).setLocusId(ConversationShortcuts.locus(threadId))
            // Opens as a bubble only if the user allows bubbles for this chat.
            val bubble = PendingIntent.getActivity(
                context, threadId.toInt(),
                Intent(context, org.jusapps.jusms.BubbleActivity::class.java).putExtra(EXTRA_THREAD_ID, threadId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            builder.setBubbleMetadata(
                NotificationCompat.BubbleMetadata.Builder(bubble, sender.icon ?: ConversationShortcuts.letterIcon(name))
                    .setDesiredHeight(640).build(),
            )
        }

        // What's worth copying from the latest message: a code, IDs, a coupon;
        // a link only when there's nothing else.
        val found = Snippets.find(latest.body, category)
        val copies = found.filter { it.kind != org.jusapps.jusms.classify.Snippet.Kind.LINK }.ifEmpty { found }
        val copy = copies.firstOrNull()
        val chosen = NotificationActions.choose(
            smart = NotificationActions.smart(context),
            custom = NotificationActions.custom(context),
            category = category,
            person = isPerson,
            copy = copy,
            canReply = !latest.address.any { it.isLetter() },
            canWrite = isDefaultSmsApp(context),
        )
        // Smart, from a business: a second thing to copy (a code and a reference
        // number, say) gets a button too, in place of the last one.
        val buttons = if (NotificationActions.smart(context) && !isPerson && copies.size > 1 && NotificationActions.Action.COPY in chosen) {
            val i = chosen.indexOf(NotificationActions.Action.COPY)
            (chosen.take(i + 1) + NotificationActions.Action.COPY + chosen.drop(i + 1)).take(NotificationActions.MAX)
        } else chosen
        // A date, deadline or bill in the text: "Remind me" at the time read from it
        // (rules now; the model's, if it found one later), in place of the last button.
        val remind = if (category in setOf("OTP", "Spam", "Promotions") || reminderSet != null) null
        else org.jusapps.jusms.finance.ReminderSuggest.quick(context, latestKey, latest.body, latest.date, latest.address)
        // ✨ AI: the model hasn't read this one yet (not automatic, or not allowed
        // now), and there's a date or time in it for it to read.
        val offerAi = category !in NO_AI && threadId !in reading &&
            org.jusapps.jusms.llm.Insights.mode(context) != org.jusapps.jusms.llm.Insights.Mode.OFF &&
            org.jusapps.jusms.llm.Assist.available(context) &&
            org.jusapps.jusms.llm.Insights.worthReading(latest.body) &&
            org.jusapps.jusms.llm.Insights.cached(context, latestKey, latest.body) == null
        val extras = (if (offerAi) 1 else 0) + (if (remind != null || reminderSet != null) 1 else 0)
        val withRemind = buttons.take(NotificationActions.MAX - extras)
        var copyIndex = 0
        val ids = messages.filter { it.kind == MessageKind.SMS }.map { it.id }.toLongArray()
        withRemind.forEachIndexed { slot, button ->
            when (button) {
                NotificationActions.Action.COPY -> {
                    val c = copies[copyIndex++]
                    builder.addAction(
                        NotificationCompat.Action.Builder(
                            0, NotificationActions.copyLabel(c),
                            action(context, NotificationActionReceiver.ACTION_COPY, slot, threadId, {
                                putExtra(EXTRA_COPY, c.value)
                                putExtra(EXTRA_COPY_LABEL, c.label)
                            }),
                        ).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_NONE).setShowsUserInterface(false).build()
                    )
                }
                NotificationActions.Action.REPLY -> builder.addAction(
                    NotificationCompat.Action.Builder(
                        0, "Reply",
                        action(context, NotificationActionReceiver.ACTION_REPLY, slot, threadId, {
                            putExtra(EXTRA_ADDRESS, latest.address)
                        }, mutable = true),
                    ).addRemoteInput(RemoteInput.Builder(KEY_REPLY).setLabel("Reply").setChoices(replies.toTypedArray()).build())
                        .setAllowGeneratedReplies(true)
                        .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                        .setShowsUserInterface(false)
                        .build()
                )
                NotificationActions.Action.MARK_READ -> builder.addAction(
                    NotificationCompat.Action.Builder(
                        0, "Mark as read", action(context, NotificationActionReceiver.ACTION_MARK_READ, slot, threadId),
                    ).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ).setShowsUserInterface(false).build()
                )
                NotificationActions.Action.DELETE -> builder.addAction(
                    NotificationCompat.Action.Builder(
                        0, "Delete",
                        action(context, NotificationActionReceiver.ACTION_DELETE, slot, threadId, { putExtra(EXTRA_IDS, ids) }),
                    ).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_DELETE).setShowsUserInterface(false).build()
                )
            }
        }
        remind?.let { r ->
            builder.addAction(
                NotificationCompat.Action.Builder(
                    0, "Remind me",
                    action(context, NotificationActionReceiver.ACTION_REMIND, 7, threadId, {
                        putExtra(EXTRA_REMIND_AT, r.at)
                        putExtra(EXTRA_REMIND_TITLE, r.title)
                        putExtra(EXTRA_REMIND_KEY, latestKey)
                        putExtra(EXTRA_CATEGORY, category)
                    }),
                ).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_NONE).setShowsUserInterface(false).build()
            )
        }
        if (offerAi) {
            builder.addAction(
                NotificationCompat.Action.Builder(
                    0, "✨ AI",
                    action(context, NotificationActionReceiver.ACTION_AI, 5, threadId, { putExtra(EXTRA_CATEGORY, category) }),
                ).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_NONE).setShowsUserInterface(false).build()
            )
        }
        reminderSet?.let { r ->
            builder.addAction(
                NotificationCompat.Action.Builder(
                    0, "Remove reminder",
                    action(context, NotificationActionReceiver.ACTION_UNREMIND, 6, threadId, {
                        putExtra(EXTRA_REMINDER_ID, r.id)
                        putExtra(EXTRA_CATEGORY, category)
                    }),
                ).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_NONE).setShowsUserInterface(false).build()
            )
        }
        runCatching { NotificationManagerCompat.from(context).notify(threadId.toInt(), builder.build()) }
    }

    fun cancel(context: Context, threadId: Long) =
        NotificationManagerCompat.from(context).cancel(threadId.toInt())

    fun sendFailed(context: Context, uri: Uri) {
        if (!canNotify(context)) return
        val msg = SmsRepository(context).sms(android.content.ContentUris.parseId(uri)) ?: return
        val n = NotificationCompat.Builder(context, App.CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Message not sent")
            .setContentText("To ${SmsRepository(context).titleFor(listOf(msg.address))}: ${msg.body}")
            .setContentIntent(openThread(context, msg.threadId))
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(TAG_NOT_SENT, msg.threadId.toInt(), n) }
    }

    /** A message that couldn't even be saved to go out: says so, with its text to send again. */
    fun notSent(context: Context, threadId: Long?, address: String, body: String) {
        if (!canNotify(context)) return
        val n = NotificationCompat.Builder(context, App.CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Message not sent")
            .setContentText("To ${SmsRepository(context).titleFor(listOf(address))}: $body")
            .setStyle(NotificationCompat.BigTextStyle().bigText("To ${SmsRepository(context).titleFor(listOf(address))}: $body"))
            .apply { if (threadId != null && threadId > 0) setContentIntent(openThread(context, threadId)) }
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(TAG_NOT_SENT, (threadId ?: address.hashCode().toLong()).toInt(), n) }
    }

    /** An incoming message the phone's message store wouldn't take: shown so it isn't lost. */
    fun unsaved(context: Context, address: String, body: String) {
        if (!canNotify(context)) return
        val n = NotificationCompat.Builder(context, App.CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(SmsRepository(context).titleFor(listOf(address)))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$body\n\n(Couldn't be saved to your messages.)"))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(TAG_UNSAVED, (address + body).hashCode(), n) }
    }

    fun mmsUnsupported(context: Context) {
        if (!canNotify(context)) return
        val n = NotificationCompat.Builder(context, App.CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Picture or group message received")
            .setContentText("This app can't download MMS yet. Switch back to your previous SMS app to fetch it.")
            .setStyle(NotificationCompat.BigTextStyle())
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(TAG_MMS, 0, n) }
    }

    internal fun replyText(intent: Intent): String? =
        RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY)?.toString()

    internal fun address(intent: Intent) = intent.getStringExtra(EXTRA_ADDRESS)
    internal fun copyValue(intent: Intent) = intent.getStringExtra(EXTRA_COPY)
    internal fun copyLabel(intent: Intent) = intent.getStringExtra(EXTRA_COPY_LABEL) ?: "Text"
    internal fun ids(intent: Intent) = intent.getLongArrayExtra(EXTRA_IDS) ?: LongArray(0)
    internal fun remindAt(intent: Intent) = intent.getLongExtra(EXTRA_REMIND_AT, 0)
    internal fun remindTitle(intent: Intent) = intent.getStringExtra(EXTRA_REMIND_TITLE) ?: "Reminder"
    internal fun remindKey(intent: Intent) = intent.getStringExtra(EXTRA_REMIND_KEY)
    internal fun reminderId(intent: Intent) = intent.getLongExtra(EXTRA_REMINDER_ID, -1)
    internal fun category(intent: Intent) = intent.getStringExtra(EXTRA_CATEGORY)

    /** "4:30 pm" today, "Tue 4:30 pm" another day. */
    internal fun reminderWhen(context: Context, at: Long): String {
        val time = android.text.format.DateFormat.getTimeFormat(context).format(at)
        val today = org.jusapps.jusms.finance.Dues.startOfDay(System.currentTimeMillis())
        return if (org.jusapps.jusms.finance.Dues.startOfDay(at) == today) time
        else android.text.format.DateFormat.format("EEE", at).toString() + " " + time
    }
}

class NotificationActionReceiver : android.content.BroadcastReceiver() {
    companion object {
        const val ACTION_REPLY = "org.jusapps.jusms.REPLY"
        const val ACTION_MARK_READ = "org.jusapps.jusms.MARK_READ"
        const val ACTION_COPY = "org.jusapps.jusms.COPY"
        const val ACTION_DELETE = "org.jusapps.jusms.DELETE"
        const val ACTION_REMIND = "org.jusapps.jusms.REMIND"
        const val ACTION_UNREMIND = "org.jusapps.jusms.UNREMIND"
        const val ACTION_AI = "org.jusapps.jusms.READ_WITH_AI"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val threadId = intent.getLongExtra(Notifier.EXTRA_THREAD_ID, -1)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = SmsRepository(context)
                when (intent.action) {
                    ACTION_COPY -> {
                        val value = Notifier.copyValue(intent) ?: return@launch
                        val label = Notifier.copyLabel(intent)
                        withContext(Dispatchers.Main) {
                            context.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(org.jusapps.jusms.ui.sensitiveClip(label, value))
                            // Android 13+ shows its own "Copied" confirmation.
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                            }
                        }
                        if (NotificationActions.copyClears(context)) {
                            repo.markThreadRead(threadId)
                            Notifier.cancel(context, threadId)
                        }
                    }
                    ACTION_REPLY -> {
                        val text = Notifier.replyText(intent)
                        val address = Notifier.address(intent)
                        if (!text.isNullOrBlank() && address != null) {
                            val outcome = runCatching { SmsSender.trySend(context, address, text, threadId) }
                                .getOrDefault(SmsSender.Outcome.NotSaved)
                            // Not saved anywhere: the reply must not just vanish.
                            if (outcome == SmsSender.Outcome.NotSaved) Notifier.notSent(context, threadId, address, text)
                        }
                        repo.markThreadRead(threadId)
                        Notifier.cancel(context, threadId)
                    }
                    ACTION_REMIND -> {
                        val at = Notifier.remindAt(intent)
                        if (at > 0) {
                            org.jusapps.jusms.finance.Reminders.add(context, Notifier.remindKey(intent), threadId, null, Notifier.remindTitle(intent), at)
                            val whenText = android.text.format.DateFormat.format("EEE d MMM, h:mm a", at)
                            withContext(Dispatchers.Main) { Toast.makeText(context, "Reminder set for $whenText", Toast.LENGTH_SHORT).show() }
                            // The button becomes "Remove reminder".
                            Notifier.refresh(context, threadId, Notifier.category(intent))
                        }
                    }
                    ACTION_AI -> Notifier.readWithAi(context, threadId, Notifier.category(intent), manual = true)
                    ACTION_UNREMIND -> {
                        val id = Notifier.reminderId(intent)
                        if (id > 0) {
                            org.jusapps.jusms.finance.Reminders.delete(context, id)
                            withContext(Dispatchers.Main) { Toast.makeText(context, "Reminder removed", Toast.LENGTH_SHORT).show() }
                            Notifier.refresh(context, threadId, Notifier.category(intent))
                        }
                    }
                    ACTION_MARK_READ -> {
                        repo.markThreadRead(threadId)
                        Notifier.cancel(context, threadId)
                    }
                    ACTION_DELETE -> {
                        // Only the messages this notification showed, never the whole thread.
                        org.jusapps.jusms.data.RecycleBin.get(context).moveSms(Notifier.ids(intent).toList())
                        Notifier.cancel(context, threadId)
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("NotificationAction", "${intent.action} failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}
