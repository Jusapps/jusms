package org.jusapps.jusms.finance

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import org.jusapps.jusms.App
import org.jusapps.jusms.MainActivity
import org.jusapps.jusms.R
import org.jusapps.jusms.data.CategoryStore
import org.jusapps.jusms.sms.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Reminders: the user's own (on a message, at a time they pick) and bills'
 * (found in texts: a few days before and on the day, at the chosen hour).
 * Each is a WorkManager job, which survives restarts and needs no alarm
 * permission; it checks again when it fires, so a bill paid meanwhile
 * doesn't nag.
 */
object Reminders {
    private const val PREFS = "reminders"

    fun billsOn(context: Context) = prefs(context).getBoolean("bills", true)
    fun daysBefore(context: Context) = prefs(context).getInt("days_before", 2)
    /** The hour bill reminders come, local time. */
    fun hour(context: Context) = prefs(context).getInt("hour", 9)

    /** Whether a time read from an incoming text sets a reminder by itself. */
    fun autoOn(context: Context) = prefs(context).getBoolean("auto", true)
    /** How many minutes before an event its reminder comes (automatic, and the one offered). */
    fun lead(context: Context) = prefs(context).getInt("lead", 30)

    fun setAuto(context: Context, on: Boolean) { prefs(context).edit().putBoolean("auto", on).apply() }
    fun setLead(context: Context, minutes: Int) { prefs(context).edit().putInt("lead", minutes).apply() }
    fun setBills(context: Context, on: Boolean) { prefs(context).edit().putBoolean("bills", on).apply() }
    fun setDaysBefore(context: Context, days: Int) { prefs(context).edit().putInt("days_before", days).apply() }
    fun setHour(context: Context, hour: Int) { prefs(context).edit().putInt("hour", hour).apply() }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---- The user's own ----

    /** Adds a reminder for a message (or a bill) at [at]. */
    fun add(context: Context, msgKey: String?, threadId: Long, dueId: String?, title: String, at: Long): Long {
        val id = CategoryStore.get(context).addReminder(msgKey, threadId, dueId, title, at)
        schedule(context, id, at)
        return id
    }

    fun schedule(context: Context, id: Long, at: Long) {
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay((at - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(ReminderWorker.KEY_REMINDER to id))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("reminder:$id", ExistingWorkPolicy.REPLACE, request)
    }

    fun snooze(context: Context, id: Long, at: Long) {
        CategoryStore.get(context).moveReminder(id, at)
        schedule(context, id, at)
    }

    /** Categories whose texts never get a reminder by themselves (their times are past, or noise). */
    private val NO_AUTO = setOf("OTP", "Spam", "Promotions", "Transactions")

    /**
     * Sets a reminder by itself for an incoming text that names a time
     * ("your appointment at 4:30 pm"): [lead] minutes before it. Not for a
     * bill (Due reminds of those), a date with no time, or a message that
     * already has one (it runs once, as the text arrives). The found
     * [suggestion] is the model's, where the rules read none.
     * Returns the reminder's id, or null.
     */
    fun auto(
        context: Context, msgKey: String, threadId: Long, address: String, body: String, receivedAt: Long, category: String?,
        suggestion: ReminderSuggest.Suggestion? = null,
    ): Long? {
        if (!autoOn(context) || category in NO_AUTO) return null
        val store = CategoryStore.get(context)
        if (store.reminderFor(msgKey) != null) return null
        if (Dues.parse("", 0, receivedAt, address, body, null) != null) return null
        val s = (suggestion ?: ReminderSuggest.eventQuick(context, msgKey, body, receivedAt))?.takeIf { it.start != null } ?: return null
        val who = runCatching { store.groupName(address) ?: org.jusapps.jusms.data.SmsRepository(context).titleFor(listOf(address)) }.getOrNull()
        val title = listOfNotNull(who, body.replace('\n', ' ').take(80)).joinToString(": ")
        return add(context, msgKey, threadId, null, title, s.at)
    }

    /**
     * After the model read [msgKey] on request (✨ AI): its event's reminder.
     * One already set (by itself, from the rules' reading) moves to the new
     * time; otherwise one is set, as [auto] would. Returns its time, or null.
     */
    fun afterRead(context: Context, msgKey: String, threadId: Long, address: String, body: String, receivedAt: Long, category: String?): Long? {
        val s = ReminderSuggest.eventQuick(context, msgKey, body, receivedAt)?.takeIf { it.start != null } ?: return null
        val existing = CategoryStore.get(context).reminderFor(msgKey)
        if (existing != null) {
            if (existing.done) return null
            if (existing.at != s.at) snooze(context, existing.id, s.at)
            return s.at
        }
        return auto(context, msgKey, threadId, address, body, receivedAt, category, s)?.let { s.at }
    }

    fun delete(context: Context, id: Long) {
        WorkManager.getInstance(context).cancelUniqueWork("reminder:$id")
        CategoryStore.get(context).deleteReminder(id)
        NotificationManagerCompat.from(context).cancel(TAG, id.toInt())
    }

    // ---- Bills ----

    /** The times a bill due on [dueAt] (local midnight) reminds: N days before, and the day itself. */
    fun billTimes(context: Context, dueAt: Long): List<Pair<Int, Long>> {
        val h = hour(context)
        fun at(dayOffset: Int) = Calendar.getInstance().apply {
            timeInMillis = dueAt
            add(Calendar.DAY_OF_MONTH, -dayOffset)
            set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, 0)
        }.timeInMillis
        return listOf(daysBefore(context), 0).distinct().map { it to at(it) }
    }

    /**
     * Schedules every unpaid bill's reminders (and cancels paid, dismissed or
     * past ones'). Safe to call often: each job is unique per bill and time.
     */
    fun syncBills(context: Context, dues: List<Due>) {
        val wm = WorkManager.getInstance(context)
        val now = System.currentTimeMillis()
        for (d in dues) {
            for ((offset, at) in billTimes(context, d.dueAt)) {
                val name = "bill:${d.id}:$offset"
                if (!billsOn(context) || d.status == DueStatus.PAID || at <= now) wm.cancelUniqueWork(name)
                else wm.enqueueUniqueWork(
                    name, ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<ReminderWorker>()
                        .setInitialDelay(at - now, TimeUnit.MILLISECONDS)
                        .setInputData(workDataOf(ReminderWorker.KEY_BILL to d.id, ReminderWorker.KEY_OFFSET to offset))
                        .build(),
                )
            }
        }
    }

    /** Re-reads the texts and syncs bill reminders (after a new text, or daily). */
    fun refresh(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniqueWork(
            "bills-sync", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<BillSyncWorker>().setInitialDelay(20, TimeUnit.SECONDS).build(),
        )
    }

    // ---- Notifications ----

    internal const val TAG = "reminder"
    private const val TAG_BILL = "bill"
    const val ACTION_DONE = "org.jusapps.jusms.REMINDER_DONE"
    const val ACTION_SNOOZE = "org.jusapps.jusms.REMINDER_SNOOZE"
    const val ACTION_PAID = "org.jusapps.jusms.BILL_PAID"
    internal const val EXTRA_ID = "reminder_id"
    internal const val EXTRA_BILL = "bill_id"

    private fun canNotify(context: Context) =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun open(context: Context, code: Int, threadId: Long, msgKey: String?): PendingIntent = PendingIntent.getActivity(
        context, code,
        Intent(context, MainActivity::class.java)
            .putExtra(Notifier.EXTRA_THREAD_ID, threadId)
            .apply { if (msgKey != null) putExtra(Notifier.EXTRA_FOCUS, msgKey) }
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun action(context: Context, action: String, code: Int, extras: Intent.() -> Unit) = PendingIntent.getBroadcast(
        context, code, Intent(context, ReminderActionReceiver::class.java).setAction(action).apply(extras),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    internal fun notifyReminder(context: Context, r: CategoryStore.Reminder) {
        if (!canNotify(context)) return
        val code = r.id.toInt()
        val n = NotificationCompat.Builder(context, App.CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(r.title)
            .setContentText("Reminder")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open(context, code * 4, r.threadId, r.msgKey))
            .setAutoCancel(true)
            .addAction(0, "Done", action(context, ACTION_DONE, code * 4 + 1) { putExtra(EXTRA_ID, r.id) })
            .addAction(0, "Tomorrow", action(context, ACTION_SNOOZE, code * 4 + 2) { putExtra(EXTRA_ID, r.id) })
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(TAG, code, n) }
    }

    internal fun notifyBill(context: Context, d: Due, offset: Int) {
        if (!canNotify(context)) return
        val code = d.id.hashCode()
        val whenText = when (offset) {
            0 -> "due today"
            1 -> "due tomorrow"
            else -> "due in $offset days"
        }
        val amount = d.amount?.let { Money.format(it, d.currency) }
        val n = NotificationCompat.Builder(context, App.CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${d.biller} $whenText")
            .setContentText(listOfNotNull(amount, d.minimum?.let { "minimum ${Money.format(it, d.currency)}" }).joinToString(" · ").ifEmpty { "Bill reminder" })
            .setSubText("Due")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open(context, code, d.threadId, d.key))
            .setAutoCancel(true)
            .addAction(0, "Mark paid", action(context, ACTION_PAID, code + 1) { putExtra(EXTRA_BILL, d.id) })
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(TAG_BILL, code, n) }
    }

    internal fun cancelBill(context: Context, id: String) = NotificationManagerCompat.from(context).cancel(TAG_BILL, id.hashCode())
}

/** Fires one reminder: the user's (if not done) or a bill's (if still unpaid). */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    companion object {
        const val KEY_REMINDER = "reminder"
        const val KEY_BILL = "bill"
        const val KEY_OFFSET = "offset"
    }

    override suspend fun doWork(): Result {
        val store = CategoryStore.get(applicationContext)
        val id = inputData.getLong(KEY_REMINDER, -1)
        if (id > 0) {
            store.reminder(id)?.takeIf { !it.done }?.let { Reminders.notifyReminder(applicationContext, it) }
            return Result.success()
        }
        val bill = inputData.getString(KEY_BILL) ?: return Result.success()
        MoneyData.invalidate()
        val due = MoneyData.load(applicationContext, -1L).dues.firstOrNull { it.id == bill } ?: return Result.success()
        if (due.status != DueStatus.PAID) Reminders.notifyBill(applicationContext, due, inputData.getInt(KEY_OFFSET, 0))
        return Result.success()
    }
}

/** Re-reads bills from the texts and keeps their reminders in step. */
class BillSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        MoneyData.invalidate()
        Reminders.syncBills(applicationContext, MoneyData.load(applicationContext, -1L).dues)
        return Result.success()
    }
}

class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val store = CategoryStore.get(context)
                when (intent.action) {
                    Reminders.ACTION_DONE -> {
                        val id = intent.getLongExtra(Reminders.EXTRA_ID, -1)
                        store.setReminderDone(id)
                        NotificationManagerCompat.from(context).cancel(Reminders.TAG, id.toInt())
                    }
                    Reminders.ACTION_SNOOZE -> {
                        val id = intent.getLongExtra(Reminders.EXTRA_ID, -1)
                        Reminders.snooze(context, id, tomorrowMorning(Reminders.hour(context)))
                        NotificationManagerCompat.from(context).cancel(Reminders.TAG, id.toInt())
                    }
                    Reminders.ACTION_PAID -> {
                        val id = intent.getStringExtra(Reminders.EXTRA_BILL) ?: return@launch
                        store.setDueState(id, "paid")
                        Reminders.cancelBill(context, id)
                        MoneyData.invalidate()
                        Reminders.refresh(context)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** Tomorrow at [hour] o'clock, local time. */
fun tomorrowMorning(hour: Int, now: Long = System.currentTimeMillis()): Long = Calendar.getInstance().apply {
    timeInMillis = now
    add(Calendar.DAY_OF_MONTH, 1)
    set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis
