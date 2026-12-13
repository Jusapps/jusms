package org.jusapps.jusms.sms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SmsMessage
import org.jusapps.jusms.data.SmsRepository

/** Moves a sent SMS from the outbox to sent or failed, and records delivery reports. */
class SmsStatusReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_SENT = "org.jusapps.jusms.SMS_SENT"
        const val ACTION_DELIVERED = "org.jusapps.jusms.SMS_DELIVERED"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val uri = intent.data ?: return
        val repo = SmsRepository(context)
        when (intent.action) {
            ACTION_SENT -> {
                // One callback per part; any failed part fails the message.
                if (resultCode == Activity.RESULT_OK) {
                    if (repo.smsType(uri) == Telephony.Sms.MESSAGE_TYPE_OUTBOX) {
                        repo.setSmsType(uri, Telephony.Sms.MESSAGE_TYPE_SENT)
                    }
                } else {
                    repo.setSmsType(uri, Telephony.Sms.MESSAGE_TYPE_FAILED)
                    Notifier.sendFailed(context, uri)
                }
            }
            ACTION_DELIVERED -> {
                val pdu = intent.getByteArrayExtra("pdu")
                val format = intent.getStringExtra("format")
                val tpStatus = pdu?.let { runCatching { SmsMessage.createFromPdu(it, format).status }.getOrNull() }
                val status = when {
                    tpStatus == null -> if (resultCode == Activity.RESULT_OK) Telephony.Sms.STATUS_COMPLETE else Telephony.Sms.STATUS_FAILED
                    tpStatus >= 0x40 -> Telephony.Sms.STATUS_FAILED
                    tpStatus >= 0x20 -> Telephony.Sms.STATUS_PENDING
                    else -> Telephony.Sms.STATUS_COMPLETE
                }
                repo.setSmsStatus(uri, status)
            }
        }
    }
}
