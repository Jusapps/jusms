package org.jusapps.jusms.sms

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.telephony.TelephonyManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * "Respond via message" (the quick replies when declining a call). Android
 * requires the default SMS app to provide it.
 */
class HeadlessSmsSendService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == TelephonyManager.ACTION_RESPOND_VIA_MESSAGE) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            val recipients = intent.data?.schemeSpecificPart
                ?.split(',', ';')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            scope.launch {
                if (!text.isNullOrBlank()) recipients.forEach { to ->
                    val outcome = runCatching { SmsSender.trySend(this@HeadlessSmsSendService, to, text) }.getOrDefault(SmsSender.Outcome.NotSaved)
                    if (outcome == SmsSender.Outcome.NotSaved) Notifier.notSent(this@HeadlessSmsSendService, null, to, text)
                }
                stopSelf(startId)
            }
        } else {
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
