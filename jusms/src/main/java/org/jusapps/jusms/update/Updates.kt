package org.jusapps.jusms.update

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.jusapps.jusms.App
import org.jusapps.jusms.BuildConfig
import org.jusapps.jusms.R
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * The app's update check, the same as Justream's: a small JSON file written by tools/release.sh
 * next to the APK and attached to every GitHub release. Nothing is pushed: the app reads the
 * file when the user taps "Check for updates", and once a day when the phone is online if
 * automatic checks are on (the default). It tries [FEEDS] in order: libreda.cc first (nothing
 * is served there until it's set up), then the file on GitHub's latest release.
 *
 * ```
 * {"version": "1.0.4", "build": 123, "date": "2026-12-12", "notes": "…",
 *  "page": "https://github.com/Jusapps/jusms/releases/tag/v1.0.4",
 *  "apks": {"arm64-v8a": "https://…apk", "universal": "https://…apk"}}
 * ```
 * `build` is the commit count of the build ([BuildConfig.BUILD_NUMBER]), so a re-release under
 * the same version still counts as an update.
 *
 * The request is a plain GET: no IDs, no analytics, and a fixed User-Agent instead of the
 * system one (which names the phone model).
 */
object Updates {
    val FEEDS = listOf(
        "https://libreda.cc/check-updates/${BuildConfig.APPLICATION_ID}.json",
        "https://github.com/Jusapps/jusms/releases/latest/download/${BuildConfig.APPLICATION_ID}.json",
    )
    private const val PREFS = "updates"
    private const val WORK = "update_check"
    private const val NOTIFY_ID = 1
    private const val TAG = "update"
    private const val MAX_BYTES = 64 * 1024

    data class Update(
        val version: String,
        val build: Int,
        val notes: String?,
        val page: String?,
        val apks: Map<String, String>,
    ) {
        val label: String get() = "$version (build $build)"
        val isNewer: Boolean get() = isNewer(version, build, BuildConfig.VERSION_NAME, BuildConfig.BUILD_NUMBER)
        /** The APK for this phone, else the universal one, else the release page. */
        val downloadUrl: String? get() = downloadUrl(Build.SUPPORTED_ABIS.toList(), apks, page)
    }

    val installedLabel: String get() = "${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_NUMBER})"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun autoOn(context: Context) = prefs(context).getBoolean("auto", true)

    fun setAuto(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("auto", on).apply()
        if (on) schedule(context) else WorkManager.getInstance(context).cancelUniqueWork(WORK)
    }

    /** On app start: keeps the daily check queued while automatic checks are on. */
    fun schedule(context: Context) {
        if (!autoOn(context)) return
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Reads the first feed that answers. Throws [IOException] when none does: no network, no file, bad JSON. */
    @Throws(IOException::class)
    suspend fun fetch(): Update = withContext(Dispatchers.IO) {
        var failure: IOException? = null
        for (url in FEEDS) {
            try {
                return@withContext fetch(url)
            } catch (e: Exception) {
                failure = e as? IOException ?: IOException(e)
            }
        }
        throw failure ?: IOException("No update feed")
    }

    @Throws(IOException::class)
    private fun fetch(url: String): Update {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            useCaches = false
            setRequestProperty("User-Agent", "Jusms")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = try { conn.responseCode } catch (e: Exception) { throw e as? IOException ?: IOException(e) }
            if (code !in 200..299) throw IOException("Update feed answered $code")
            val bytes = conn.inputStream.use { input ->
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    buf.write(chunk, 0, n)
                    if (buf.size() > MAX_BYTES) throw IOException("Update feed is too big")
                }
                buf.toByteArray()
            }
            return parse(String(bytes, Charsets.UTF_8))
        } finally {
            conn.disconnect()
        }
    }

    @Throws(IOException::class)
    private fun parse(text: String): Update {
        val json = try { JSONObject(text) } catch (e: Exception) { throw IOException("Update feed isn't valid", e) }
        val version = json.optString("version").trim().removePrefix("v")
        if (version.isEmpty()) throw IOException("Update feed has no version")
        val apks = json.optJSONObject("apks")?.let { o ->
            o.keys().asSequence().associateWith { o.optString(it) }.filterValues(::isWebLink)
        }.orEmpty()
        return Update(
            version = version,
            build = json.optInt("build", 0),
            notes = json.optString("notes").takeIf { it.isNotBlank() }?.trim(),
            page = json.optString("page").takeIf(::isWebLink),
            apks = apks,
        )
    }

    /** True the first time this version and build is offered: the daily check notifies once per update. */
    private fun firstNotice(context: Context, update: Update): Boolean {
        val p = prefs(context)
        if (p.getString("notified", null) == update.label) return false
        p.edit().putString("notified", update.label).apply()
        return true
    }

    /** The daily check: quiet on every failure, one notification per new version. */
    internal suspend fun checkInBackground(context: Context) {
        if (!autoOn(context)) return
        val update = runCatching { fetch() }.getOrNull() ?: return
        if (!update.isNewer) return
        val url = update.downloadUrl ?: return
        if (!canNotify(context) || !firstNotice(context, update)) return
        val open = PendingIntent.getActivity(
            context, 0, Intent(Intent.ACTION_VIEW, Uri.parse(url)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, App.CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Jusms ${update.label} is available")
            .setContentText(update.notes ?: "Tap to download it. Installed: $installedLabel")
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                listOfNotNull(update.notes, "Tap to download it. Installed: $installedLabel").joinToString("\n\n")
            ))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(TAG, NOTIFY_ID, n) }
    }

    private fun canNotify(context: Context) =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun isWebLink(s: String?) = s != null && s.startsWith("https://")

    /** An update when [version] is newer, or the same version with a higher [build]. */
    internal fun isNewer(version: String, build: Int, installedVersion: String, installedBuild: Int): Boolean {
        val byVersion = compareVersions(version, installedVersion)
        return byVersion > 0 || (byVersion == 0 && build > installedBuild)
    }

    /** The APK for the first of [abis] listed, else the universal one, else [page]. */
    internal fun downloadUrl(abis: List<String>, apks: Map<String, String>, page: String?): String? =
        abis.firstNotNullOfOrNull { apks[it] } ?: apks["universal"] ?: page

    /** Compares "1.0.3"-style versions part by part, as numbers (non-numbers count as 0). */
    internal fun compareVersions(a: String, b: String): Int {
        val pa = a.removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
        val pb = b.removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val c = pa.getOrElse(i) { 0 }.compareTo(pb.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }
}

class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { Updates.checkInBackground(applicationContext) }
        return Result.success()
    }
}
