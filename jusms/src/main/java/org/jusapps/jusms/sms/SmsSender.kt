package org.jusapps.jusms.sms

import android.Manifest
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.Log
import androidx.core.content.ContextCompat
import org.jusapps.jusms.classify.Categorizer
import org.jusapps.jusms.data.MessageKind
import org.jusapps.jusms.data.SmsRepository

fun isDefaultSmsApp(context: Context): Boolean =
    Telephony.Sms.getDefaultSmsPackage(context) == context.packageName

/**
 * Sends SMS as the default SMS app: files the message in the thread's
 * outbox, hands it to the radio, and lets [SmsStatusReceiver] move it to
 * sent or failed, and record delivery.
 */
object SmsSender {
    private const val TAG = "SmsSender"

    /** The SIM to send from: the phone's default for SMS, else the first active one. */
    fun subscriptionId(context: Context): Int {
        val default = SubscriptionManager.getDefaultSmsSubscriptionId()
        if (default != SubscriptionManager.INVALID_SUBSCRIPTION_ID) return default
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE)
            == PackageManager.PERMISSION_GRANTED
        ) {
            val sm = context.getSystemService(SubscriptionManager::class.java)
            runCatching { sm.activeSubscriptionInfoList?.firstOrNull()?.subscriptionId }
                .getOrNull()?.let { return it }
        }
        return -1
    }

    @Suppress("DEPRECATION")
    private fun smsManager(context: Context, subId: Int): SmsManager =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val base = context.getSystemService(SmsManager::class.java)
            if (subId >= 0) base.createForSubscriptionId(subId) else base
        } else {
            if (subId >= 0) SmsManager.getSmsManagerForSubscriptionId(subId) else SmsManager.getDefault()
        }

    /** What became of a send. */
    enum class Outcome {
        /** Handed to the radio; [SmsStatusReceiver] says how it went. */
        Started,
        /** In the thread, marked failed, and the user told. */
        FailedInThread,
        /** Nowhere: not the default app, or it couldn't be saved. The caller must keep the text. */
        NotSaved,
    }

    /** Sends [text] to [address] in [threadId] (looked up if null). False if it couldn't start. */
    fun send(context: Context, address: String, text: String, threadId: Long? = null, sim: Int? = null): Boolean =
        trySend(context, address, text, threadId, sim) == Outcome.Started

    fun trySend(context: Context, address: String, text: String, threadId: Long? = null, sim: Int? = null): Outcome {
        if (text.isBlank() || address.isBlank()) return Outcome.NotSaved
        if (!isDefaultSmsApp(context)) {
            Log.w(TAG, "Not the default SMS app; can't send")
            return Outcome.NotSaved
        }
        val repo = SmsRepository(context)
        val subId = sim ?: subscriptionId(context)
        val thread = threadId ?: repo.threadIdFor(address)
        val uri = repo.insertOutgoing(thread, address, text, subId) ?: return Outcome.NotSaved
        val id = ContentUris.parseId(uri)
        // Filing is a nicety: it must never stop the message going out.
        runCatching { Categorizer.file(context, MessageKind.SMS, id, thread, address, text, System.currentTimeMillis(), outgoing = true) }
            .onFailure { Log.e(TAG, "filing outgoing failed", it) }

        return try {
            val manager = smsManager(context, subId)
            val parts = manager.divideMessage(text)
            val sent = statusIntent(context, SmsStatusReceiver.ACTION_SENT, uri, id)
            val delivered = statusIntent(context, SmsStatusReceiver.ACTION_DELIVERED, uri, id)
            manager.sendMultipartTextMessage(
                address, null, parts,
                ArrayList(List(parts.size) { sent }),
                ArrayList(List(parts.size) { delivered }),
            )
            Outcome.Started
        } catch (e: Exception) {
            Log.e(TAG, "send failed", e)
            repo.setSmsType(uri, Telephony.Sms.MESSAGE_TYPE_FAILED)
            Notifier.sendFailed(context, uri)
            Outcome.FailedInThread
        }
    }

    private fun statusIntent(context: Context, action: String, uri: android.net.Uri, id: Long): PendingIntent {
        val intent = Intent(context, SmsStatusReceiver::class.java).setAction(action).setData(uri)
        // Mutable: the radio adds the delivery report's PDU to the intent.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
        val code = (id * 2 + if (action == SmsStatusReceiver.ACTION_SENT) 0 else 1).toInt()
        return PendingIntent.getBroadcast(context, code, intent, flags)
    }
}
