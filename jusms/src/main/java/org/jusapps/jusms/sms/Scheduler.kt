package org.jusapps.jusms.sms

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import org.jusapps.jusms.data.CategoryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Scheduled send. Each message waits in the database with an alarm set for
 * its time; exact when Android allows exact alarms, otherwise within ten
 * minutes. Alarms are set again after a restart or an app update.
 */
object Scheduler {
    private const val TAG = "Scheduler"
    const val ACTION_SEND = "org.jusapps.jusms.SEND_SCHEDULED"
    const val EXTRA_ID = "id"
    private const val WINDOW = 10 * 60_000L

    /** Exact timing is allowed (always below Android 12; a user switch above). */
    fun exact(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun schedule(context: Context, address: String, threadId: Long, body: String, at: Long, subId: Int): Long {
        val id = CategoryStore.get(context).addScheduled(address, threadId, body, at, subId)
        arm(context, id, at)
        return id
    }

    fun cancel(context: Context, id: Long) {
        context.getSystemService(AlarmManager::class.java).cancel(intent(context, id))
        CategoryStore.get(context).deleteScheduled(id)
    }

    /**
     * Sends a scheduled message now (from the alarm, or "Send now"). Taken
     * off the schedule first, so the alarm and "Send now" can't both send
     * it; put back (and the user told) if it couldn't even be saved.
     */
    @Synchronized
    fun sendNow(context: Context, id: Long): Boolean {
        val store = CategoryStore.get(context)
        val s = store.scheduledById(id) ?: return false
        context.getSystemService(AlarmManager::class.java).cancel(intent(context, id))
        store.deleteScheduled(id)
        return when (SmsSender.trySend(context, s.address, s.body, s.threadId, s.subId.takeIf { it >= 0 })) {
            SmsSender.Outcome.Started -> true
            SmsSender.Outcome.FailedInThread -> false
            SmsSender.Outcome.NotSaved -> {
                // Back on the list (not re-armed: it's due), for "Send now" later.
                store.addScheduled(s.address, s.threadId, s.body, s.at, s.subId)
                Notifier.notSent(context, s.threadId, s.address, s.body)
                false
            }
        }
    }

    fun rearmAll(context: Context) {
        CategoryStore.get(context).scheduled().forEach { arm(context, it.id, it.at) }
    }

    private fun intent(context: Context, id: Long): PendingIntent = PendingIntent.getBroadcast(
        context, id.toInt(),
        Intent(context, ScheduleReceiver::class.java).setAction(ACTION_SEND).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun arm(context: Context, id: Long, at: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = intent(context, id)
        if (exact(context)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW, pi)
        Log.i(TAG, "Armed $id for $at (exact=${exact(context)})")
    }
}

private const val TAG_RECEIVER = "ScheduleReceiver"

class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    Scheduler.ACTION_SEND -> Scheduler.sendNow(context, intent.getLongExtra(Scheduler.EXTRA_ID, -1))
                    // Alarms don't survive a restart or an update.
                    else -> Scheduler.rearmAll(context)
                }
            } catch (e: Exception) {
                Log.e(TAG_RECEIVER, "scheduled send failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}
