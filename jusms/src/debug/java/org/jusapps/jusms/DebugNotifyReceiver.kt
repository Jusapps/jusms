package org.jusapps.jusms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.jusapps.jusms.data.CategoryStore
import org.jusapps.jusms.data.SmsRepository
import org.jusapps.jusms.sms.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Debug builds only: post the notification for a thread's latest incoming
 * message, read or not, to check its buttons.
 *
 *   adb shell am broadcast -n org.jusapps.jusms/.DebugNotifyReceiver --el thread 123
 */
class DebugNotifyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val threadId = intent.getLongExtra("thread", -1)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val last = SmsRepository(context).messages(threadId).lastOrNull { !it.outgoing } ?: return@launch
                val category = CategoryStore.get(context).forThread(threadId)[last.kind to last.id]?.first
                Notifier.show(context, threadId, listOf(last), category)
            } finally {
                pending.finish()
            }
        }
    }
}
