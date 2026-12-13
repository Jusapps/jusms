package org.jusapps.jusms.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Automatic backups into a folder the user picks, daily or weekly, when the
 * battery and storage aren't low. Storage stays small: each file is
 * compressed, a run is skipped when nothing changed since the last one, and
 * only the newest [keep] automatic backups are kept.
 *
 * The password isn't stored. The key made from it is, wrapped by a key that
 * never leaves Android's keystore, so backups can run unattended and still
 * be restored anywhere with the password alone.
 */
object AutoBackup {
    private const val TAG = "AutoBackup"
    private const val PREFS = "backup"
    private const val WORK = "auto_backup"
    private const val ALIAS = "backup_wrap"
    const val PREFIX = "Jusms-auto-"
    const val EXTENSION = ".smsbak"

    enum class Every(val days: Int, val label: String) { Day(1, "Daily"), Week(7, "Weekly") }

    data class Status(
        val on: Boolean, val folder: Uri?, val folderName: String?, val every: Every, val keep: Int,
        val lastAt: Long, val lastResult: String?,
    )

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun status(context: Context): Status {
        val p = prefs(context)
        val folder = p.getString("folder", null)?.let(Uri::parse)
        return Status(
            on = p.getBoolean("on", false) && folder != null && p.contains("wrapped"),
            folder = folder,
            folderName = folder?.let { DocumentsContract.getTreeDocumentId(it).substringAfter(':').ifEmpty { "Internal storage" } },
            every = Every.entries.firstOrNull { it.name == p.getString("every", null) } ?: Every.Week,
            keep = p.getInt("keep", 3),
            lastAt = p.getLong("last_at", 0),
            lastResult = p.getString("last_result", null),
        )
    }

    /**
     * Turns automatic backups on: into [folder] (a tree the user picked; its
     * permission is kept), protected by [password]. Slow (the key): call off
     * the main thread.
     */
    fun turnOn(context: Context, folder: Uri, password: CharArray, every: Every, keep: Int = 3) {
        context.contentResolver.takePersistableUriPermission(
            folder, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        val salt = BackupCrypto.newSalt()
        val key = BackupCrypto.deriveKey(password, salt)
        val (wrapped, iv) = wrap(key.encoded)
        prefs(context).edit()
            .putBoolean("on", true)
            .putString("folder", folder.toString())
            .putString("every", every.name)
            .putInt("keep", keep)
            .putString("salt", b64(salt))
            .putInt("rounds", BackupCrypto.ROUNDS)
            .putString("wrapped", b64(wrapped))
            .putString("wrap_iv", b64(iv))
            .remove("fingerprint")
            .apply()
        schedule(context, every)
    }

    fun setEvery(context: Context, every: Every) {
        prefs(context).edit().putString("every", every.name).apply()
        if (status(context).on) schedule(context, every)
    }

    /** Stops them, and forgets the key (the files already made stay, and still open with the password). */
    fun turnOff(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
        val p = prefs(context)
        p.getString("folder", null)?.let { uri ->
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        p.edit().clear().apply()
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS) }
    }

    private fun schedule(context: Context, every: Every) {
        val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(every.days.toLong(), TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /**
     * Makes an automatic backup now, unless nothing changed since the last
     * one ([force] makes it anyway). Returns a line for the settings screen.
     */
    @Synchronized
    fun run(context: Context, force: Boolean = false): String {
        val p = prefs(context)
        val folder = p.getString("folder", null)?.let(Uri::parse) ?: return "Not set up"
        val key = runCatching {
            SecretKeySpec(unwrap(unb64(p.getString("wrapped", null)!!), unb64(p.getString("wrap_iv", null)!!)), "AES")
        }.getOrElse {
            return record(context, "Couldn't unlock the backup key: turn automatic backups off and on again")
        }
        val salt = unb64(p.getString("salt", null) ?: return "Not set up")
        val rounds = p.getInt("rounds", BackupCrypto.ROUNDS)

        val print = Backup.fingerprint(context)
        if (!force && print == p.getString("fingerprint", null) && newest(context, folder) != null) {
            return record(context, "Nothing new to back up", keepTime = true)
        }
        val name = PREFIX + SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.US).format(Date()) + EXTENSION
        val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        val doc = runCatching {
            DocumentsContract.createDocument(context.contentResolver, parent, "application/octet-stream", name)
        }.getOrNull() ?: return record(context, "Couldn't write to the backup folder: pick it again")
        val written = try {
            context.contentResolver.openOutputStream(doc, "w")!!.use { Backup.write(context, it, key, salt, rounds) }
        } catch (e: Exception) {
            Log.e(TAG, "backup failed", e)
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, doc) }
            return record(context, "Backup failed: ${e.javaClass.simpleName}")
        }
        prune(context, folder, p.getInt("keep", 3))
        p.edit().putString("fingerprint", print).apply()
        return record(context, "Backed up ${written.messages} messages")
    }

    private fun record(context: Context, result: String, keepTime: Boolean = false): String {
        prefs(context).edit().apply {
            if (!keepTime) putLong("last_at", System.currentTimeMillis())
            putString("last_result", result)
        }.apply()
        return result
    }

    /** The automatic backups in [folder], newest first: (document id, name). */
    private fun list(context: Context, folder: Uri): List<Pair<String, String>> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        return runCatching {
            context.contentResolver.query(
                children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null,
            )?.use { c ->
                buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) }
            }.orEmpty()
        }.getOrDefault(emptyList())
            .filter { it.second.startsWith(PREFIX) && it.second.endsWith(EXTENSION) }
            .sortedByDescending { it.second } // the name holds the time
    }

    private fun newest(context: Context, folder: Uri) = list(context, folder).firstOrNull()

    /** Keeps the newest [keep] automatic backups; the user's own files are never touched. */
    private fun prune(context: Context, folder: Uri, keep: Int) {
        list(context, folder).drop(keep.coerceAtLeast(1)).forEach { (id, _) ->
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, DocumentsContract.buildDocumentUriUsingTree(folder, id)) }
        }
    }

    // ---- The keystore key that wraps the backup key ----

    private fun wrapKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    private fun wrap(raw: ByteArray): Pair<ByteArray, ByteArray> {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, wrapKey()) }
        return c.doFinal(raw) to c.iv
    }

    private fun unwrap(wrapped: ByteArray, iv: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, wrapKey(), GCMParameterSpec(128, iv)) }.doFinal(wrapped)

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)
}

class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val result = AutoBackup.run(applicationContext)
        return if (result.startsWith("Backup failed")) Result.retry() else Result.success()
    }
}
