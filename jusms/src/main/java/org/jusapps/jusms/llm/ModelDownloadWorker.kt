package org.jusapps.jusms.llm

import android.content.Context
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import org.jusapps.jusms.App
import org.jusapps.jusms.R
import org.jusapps.jusms.classify.Categorizer
import org.jusapps.jusms.classify.ClassifyWorker
import org.jusapps.jusms.data.CategoryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.provider.DocumentsContract
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads a catalog model into the shared model folder (resuming a
 * partial `.part` file), checks its SHA-256, records it in models.json for
 * our other apps, makes it the active model and queues the uncertain
 * messages for it. Skips the download if another app already fetched it.
 */
class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    companion object {
        private const val TAG = "ModelDownload"
        const val UNIQUE = "model-download"
        const val KEY_MODEL = "model"
        const val KEY_PROGRESS = "progress"
        const val KEY_PHASE = "phase"
        const val KEY_ERROR = "error"
        private const val NOTIFICATION_ID = 4

        fun start(context: Context, model: CatalogModel) {
            val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                .setInputData(workDataOf(KEY_MODEL to model.id))
                .addTag(TAG_PREFIX + model.id)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.REPLACE, request)
        }

        private const val TAG_PREFIX = "model:"

        /** The catalog id a download is for. */
        fun modelOf(info: androidx.work.WorkInfo): String? =
            info.tags.firstOrNull { it.startsWith(TAG_PREFIX) }?.removePrefix(TAG_PREFIX)

        fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(UNIQUE)

        fun infoFlow(context: Context) = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(UNIQUE)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val model = ModelManager.catalog.firstOrNull { it.id == inputData.getString(KEY_MODEL) }
            ?: return@withContext Result.failure(workDataOf(KEY_ERROR to "Unknown model"))
        if (SharedModels.folder(applicationContext) == null) {
            return@withContext Result.failure(workDataOf(KEY_ERROR to "Choose the shared model folder first."))
        }
        runCatching { setForeground(foregroundInfo(model, 0f, "Downloading")) }
        try {
            // Another app may already have it.
            SharedModels.find(applicationContext, model.fileName)?.let { existing ->
                if (SharedModels.knownSha(applicationContext, model.fileName).equals(model.sha256, ignoreCase = true)) {
                    activate(existing)
                    return@withContext Result.success()
                }
            }
            val (part, have) = SharedModels.partFile(applicationContext, model.fileName)
                ?: throw IOException("Can't write to the model folder")
            download(model, part, have)
            if (isStopped) return@withContext Result.failure()
            setProgress(workDataOf(KEY_PHASE to "verify", KEY_PROGRESS to 0f))
            val size = SharedModels.open(applicationContext, part)?.use { it.statSize } ?: 0L
            var lastShown = 0f
            val hash = applicationContext.contentResolver.openInputStream(part)!!.use { input ->
                ModelManager.sha256(input, size) { p ->
                    if (p - lastShown > 0.05f) {
                        lastShown = p
                        setProgressAsync(workDataOf(KEY_PHASE to "verify", KEY_PROGRESS to p))
                    }
                }
            }
            if (!hash.equals(model.sha256, ignoreCase = true)) {
                DocumentsContract.deleteDocument(applicationContext.contentResolver, part)
                return@withContext Result.failure(workDataOf(KEY_ERROR to "The download was corrupted (checksum mismatch). Try again."))
            }
            val file = SharedModels.finish(applicationContext, part, model.fileName)
                ?: throw IOException("Couldn't save the model")
            SharedModels.addToIndex(applicationContext, SharedModels.IndexEntry(model.fileName, hash, size, model.url))
            activate(file)
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "download failed", e)
            if (isStopped) Result.failure()
            else Result.failure(workDataOf(KEY_ERROR to (e.message ?: "Download failed")))
        }
    }

    private fun activate(file: ModelFile) {
        ModelManager.setActive(applicationContext, file)
        val store = CategoryStore.get(applicationContext)
        store.requeueUncertain(Categorizer.threshold(store), Categorizer.autoAiSince())
        ClassifyWorker.enqueue(applicationContext)
    }

    private suspend fun download(model: CatalogModel, part: android.net.Uri, already: Long) {
        var have = already
        val conn = (URL(model.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            if (have > 0) setRequestProperty("Range", "bytes=$have-")
        }
        try {
            val code = conn.responseCode
            if (code == 416) return // already complete
            if (code !in 200..299) throw IOException("Server said $code")
            if (code == 200) have = 0 // server ignored the range: start over
            val total = have + conn.contentLengthLong.coerceAtLeast(0)
            val mode = if (have > 0) "wa" else "wt"
            applicationContext.contentResolver.openOutputStream(part, mode)!!.use { out ->
                conn.inputStream.use { input ->
                    val buf = ByteArray(1 shl 16)
                    var got = have
                    var lastReport = 0L
                    while (!isStopped) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        got += n
                        val now = System.currentTimeMillis()
                        if (now - lastReport > 500 && total > 0) {
                            lastReport = now
                            val p = got.toFloat() / total
                            setProgress(workDataOf(KEY_PHASE to "download", KEY_PROGRESS to p))
                            runCatching { setForeground(foregroundInfo(model, p, "Downloading")) }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun foregroundInfo(model: CatalogModel, progress: Float, what: String): ForegroundInfo {
        val n = NotificationCompat.Builder(applicationContext, App.CHANNEL_WORK)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("$what ${model.displayName}")
            .setProgress(100, (progress * 100).toInt(), progress == 0f)
            .setOngoing(true)
            .setSilent(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }
}
