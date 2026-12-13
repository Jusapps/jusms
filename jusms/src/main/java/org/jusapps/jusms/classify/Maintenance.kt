package org.jusapps.jusms.classify

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.jusapps.jusms.data.CategoryStore
import org.jusapps.jusms.data.SmsRepository
import org.jusapps.jusms.sms.isDefaultSmsApp
import java.util.concurrent.TimeUnit

/** OTP auto-delete: off by default, since it deletes messages. */
object OtpCleanup {
    private const val PREFS = "otp_cleanup"
    private const val KEY_ON = "enabled"
    private const val KEY_HOURS = "hours"
    val CHOICES = listOf(1, 24, 24 * 7)

    fun enabled(context: Context) = prefs(context).getBoolean(KEY_ON, false)
    fun hours(context: Context) = prefs(context).getInt(KEY_HOURS, 24)

    fun set(context: Context, enabled: Boolean, hours: Int = hours(context)) {
        prefs(context).edit().putBoolean(KEY_ON, enabled).putInt(KEY_HOURS, hours).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Deletes received OTP messages older than the chosen age. Only the
     * default SMS app may delete; returns how many went.
     */
    fun run(context: Context): Int {
        if (!enabled(context) || !isDefaultSmsApp(context)) return 0
        val store = CategoryStore.get(context)
        val repo = SmsRepository(context)
        val before = System.currentTimeMillis() - hours(context) * 3_600_000L
        var deleted = 0
        store.otpOlderThan(before).forEach { (kind, id) ->
            if (repo.deleteMessage(kind, id)) {
                store.deleteForMessage(kind, id)
                deleted++
            }
        }
        if (deleted > 0) Log.i("OtpCleanup", "Deleted $deleted OTP messages")
        return deleted
    }
}

/** Hourly: OTP auto-delete, and a nudge to the categoriser if work is waiting. */
class MaintenanceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "maintenance", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<MaintenanceWorker>(1, TimeUnit.HOURS).build(),
            )
        }
    }

    override suspend fun doWork(): Result {
        OtpCleanup.run(applicationContext)
        // Bills' reminders, once a day (new texts refresh them as they come).
        val prefs = applicationContext.getSharedPreferences("maintenance", Context.MODE_PRIVATE)
        if (System.currentTimeMillis() - prefs.getLong("bills_synced", 0) > 12 * 3_600_000L) {
            org.jusapps.jusms.finance.Reminders.refresh(applicationContext)
            prefs.edit().putLong("bills_synced", System.currentTimeMillis()).apply()
        }
        if (CategoryStore.get(applicationContext).queueSize() > 0) ClassifyWorker.enqueue(applicationContext)
        return Result.success()
    }
}
