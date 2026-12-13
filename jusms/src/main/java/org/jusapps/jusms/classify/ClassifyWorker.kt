package org.jusapps.jusms.classify

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import org.jusapps.jusms.App
import org.jusapps.jusms.R
import org.jusapps.jusms.data.CategoryStore
import org.jusapps.jusms.data.MessageKind
import org.jusapps.jusms.data.SmsRepository
import org.jusapps.jusms.llm.LlamaEngine
import org.jusapps.jusms.llm.ModelManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.TimeUnit

/**
 * Background categorising: files new messages with the rules, then works
 * through the model's queue, newest first, while [Power] allows. When it
 * has to stop (on battery, app closed) it leaves the rest for a run that
 * waits for the charger.
 */
class ClassifyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    companion object {
        private const val TAG = "ClassifyWorker"
        private const val NOW = "categorise-run"
        /**
         * The old name, whose requests were appended into one chain: a link that
         * never finished (killed by an update) blocked every later one, so the
         * model stopped for good. Dropped once per process.
         */
        private const val OLD_CHAIN = "categorise"
        private val oldChainDropped = java.util.concurrent.atomic.AtomicBoolean(false)
        private const val WHEN_CHARGING = "categorise-when-charging"
        private const val NOTIFICATION_ID = 2

        /** A run past this many messages shows its progress as a notification. */
        private const val FOREGROUND_AFTER = 15

        const val KEY_DONE = "done"
        const val KEY_LEFT = "left"
        const val KEY_LAST_MS = "last_ms"

        /** One loop per process; a second request just lets the running one pick up new work. */
        private val running = Mutex()

        /** Categorise now if the model may run now, else when the phone is next charging. */
        fun enqueue(context: Context, delaySeconds: Long = 0) {
            val wm = WorkManager.getInstance(context)
            if (Power.aiAllowed(context) || delaySeconds > 0 || ModelManager.activeModel(context) == null) {
                val request = OneTimeWorkRequestBuilder<ClassifyWorker>().apply {
                    if (delaySeconds > 0) setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                    else setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                }.build()
                if (oldChainDropped.compareAndSet(false, true)) {
                    wm.cancelUniqueWork(OLD_CHAIN)
                    wm.pruneWork()
                }
                // At most one request: a running loop takes every queued message,
                // new ones included, so another request would add nothing.
                wm.enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, request)
            } else {
                scheduleWhenCharging(context)
            }
        }

        private fun scheduleWhenCharging(context: Context) {
            val request = OneTimeWorkRequestBuilder<ClassifyWorker>()
                .setConstraints(Constraints.Builder().setRequiresCharging(true).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WHEN_CHARGING, ExistingWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NOW)
            WorkManager.getInstance(context).cancelUniqueWork(WHEN_CHARGING)
        }

        fun infoFlow(context: Context): Flow<List<androidx.work.WorkInfo>> {
            val wm = WorkManager.getInstance(context)
            return wm.getWorkInfosForUniqueWorkFlow(NOW).combine(wm.getWorkInfosForUniqueWorkFlow(WHEN_CHARGING)) { a, b -> a + b }
        }
    }

    private val store = CategoryStore.get(applicationContext)
    private val repo = SmsRepository(applicationContext)

    override suspend fun doWork(): Result {
        if (!running.tryLock()) return Result.success()
        try {
            runCatching { Categorizer.syncAll(applicationContext) }
                .onFailure { Log.e(TAG, "sync failed", it) }
            ModelManager.refresh(applicationContext)
            val model = ModelManager.activeModel(applicationContext)
            if (model == null) {
                if (store.queueSize() > 0) store.clearQueue()
                return Result.success()
            }
            process(model)
            if (store.queueSize() > 0) scheduleWhenCharging(applicationContext)
            return Result.success()
        } finally {
            LlamaEngine.unload()
            running.unlock()
        }
    }

    private suspend fun process(model: org.jusapps.jusms.llm.ModelFile) {
        var done = 0
        var inForeground = false
        while (!isStopped && Power.aiAllowed(applicationContext)) {
            val next = store.nextForAi() ?: break
            val left = store.queueSize()
            if (!inForeground && left > FOREGROUND_AFTER) {
                inForeground = runCatching { setForeground(foregroundInfo(done, left)) }.isSuccess
            }
            val body = when (next.kind) {
                MessageKind.SMS -> repo.sms(next.msgId)?.body
                MessageKind.MMS -> repo.mmsParts(next.msgId).first
            }
            if (body == null) {
                store.deleteForMessage(next.kind, next.msgId) // deleted meanwhile
                continue
            }
            if (body.isBlank()) {
                store.clearNeedsAi(next.kind, next.msgId)
                continue
            }
            val result = AiClassifier.classify(applicationContext, model, next.address, body)
            Log.d(TAG, "${next.kind}:${next.msgId} -> ${result.category} in ${result.millis} ms")
            if (result.raw == null) {
                // The model didn't load or run: leave the queue for a later try.
                Log.w(TAG, "Model unavailable; stopping with ${left} queued")
                break
            }
            if (result.category != null) {
                store.putAi(next.kind, next.msgId, result.category)
            } else {
                // Keep the rules' answer rather than retrying forever.
                store.clearNeedsAi(next.kind, next.msgId)
            }
            done++
            setProgress(workDataOf(KEY_DONE to done, KEY_LEFT to left - 1, KEY_LAST_MS to result.millis))
            if (inForeground && done % 5 == 0) runCatching { setForeground(foregroundInfo(done, left - 1)) }
        }
        Log.i(TAG, "Categorised $done messages with the model")
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(0, store.queueSize())

    private fun foregroundInfo(done: Int, left: Int): ForegroundInfo {
        val notification: Notification = NotificationCompat.Builder(applicationContext, App.CHANNEL_WORK)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Organising messages")
            .setContentText("$done done, $left left · on-device")
            .setProgress(done + left, done, done + left == 0)
            .setOngoing(true)
            .setSilent(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }
}
