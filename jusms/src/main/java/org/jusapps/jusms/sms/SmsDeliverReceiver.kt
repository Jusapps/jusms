package org.jusapps.jusms.sms

import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import org.jusapps.jusms.classify.Categorizer
import org.jusapps.jusms.classify.ClassifyWorker
import org.jusapps.jusms.data.MessageKind
import org.jusapps.jusms.data.SmsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * SMS_DELIVER: sent only to the default SMS app, which must file the
 * message itself. Files it in the inbox (the provider puts it in the right
 * thread), categorises it with the rules at once, notifies, and queues it
 * for the model if the rules weren't sure.
 */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (parts.isNullOrEmpty()) return
        val first = parts[0]
        val address = first.originatingAddress ?: first.displayOriginatingAddress ?: return
        val body = parts.joinToString("") { it.messageBody.orEmpty() }
        val sentAt = first.timestampMillis
        val subId = intent.getIntExtra(
            "android.telephony.extra.SUBSCRIPTION_INDEX", intent.getIntExtra("subscription", -1)
        )

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = SmsRepository(context)
                val uri = repo.insertIncoming(address, body, sentAt, subId)
                val msg = uri?.let { repo.sms(ContentUris.parseId(it)) }
                if (msg == null) {
                    // Couldn't be saved: Android won't deliver it again, so at
                    // least show it rather than lose it.
                    Notifier.unsaved(context, address, body)
                    return@launch
                }
                // Filing (category, spam, block) is secondary: whatever goes
                // wrong there, the message is still announced.
                val filed = runCatching {
                    Categorizer.file(context, MessageKind.SMS, msg.id, msg.threadId, address, body, msg.date, outgoing = false)
                }.onFailure { Log.e("SmsDeliverReceiver", "filing failed", it) }.getOrNull()
                val blocked = runCatching { org.jusapps.jusms.data.CategoryStore.get(context).isBlocked(address) }.getOrDefault(false)
                // A time in the text ("at 4:30 pm"): a reminder ahead of it, set by itself.
                // When the model will read the text, its time is used (just below);
                // otherwise the rules' now, before the notification, so it shows there.
                val aiReads = !blocked && runCatching { Notifier.willRead(context, msg.threadId, body, filed?.category) }.getOrDefault(false)
                if (!blocked && !aiReads) runCatching {
                    org.jusapps.jusms.finance.Reminders.auto(context, "${MessageKind.SMS.key}:${msg.id}", msg.threadId, address, body, msg.date, filed?.category)
                }.onFailure { Log.e("SmsDeliverReceiver", "auto reminder failed", it) }
                // Blocked senders land in Spam, silently.
                if (blocked) repo.markThreadRead(msg.threadId)
                else Notifier.incoming(context, msg.threadId, filed?.category)
                if (filed == null || filed.queued) ClassifyWorker.enqueue(context)
                // A bill or a payment: Due's list and its reminders follow.
                if (filed?.category in setOf("Bills", "Transactions", "Updates")) org.jusapps.jusms.finance.Reminders.refresh(context)
                // The model reads its date and time (and the reminder follows), then
                // suggests replies, while the broadcast may still run.
                if (aiReads) runCatching { Notifier.readWithAi(context, msg.threadId, filed?.category) }
                    .onFailure { Log.e("SmsDeliverReceiver", "reading with the model failed", it) }
                // (Read already, or the model failed: the reminder still comes, from the rules.)
                if (aiReads) runCatching {
                    org.jusapps.jusms.finance.Reminders.auto(context, "${MessageKind.SMS.key}:${msg.id}", msg.threadId, address, body, msg.date, filed?.category)
                }
                if (!blocked) runCatching { Notifier.addReplies(context, msg.threadId, filed?.category) }
            } catch (e: Exception) {
                Log.e("SmsDeliverReceiver", "filing incoming SMS failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * SMS_RECEIVED: every app with RECEIVE_SMS gets it. Used only while this
 * isn't the default SMS app: the default app files the message, so wait a
 * moment and then categorise what's new.
 */
class SmsReceivedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (isDefaultSmsApp(context)) return
        ClassifyWorker.enqueue(context, delaySeconds = 5)
    }
}

/**
 * WAP_PUSH_DELIVER (MMS): the default SMS app must declare this. Downloading
 * MMS isn't built yet, so for now the user is told one arrived.
 */
class MmsWapPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        Notifier.mmsUnsupported(context)
    }
}
