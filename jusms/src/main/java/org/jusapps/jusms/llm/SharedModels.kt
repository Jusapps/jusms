package org.jusapps.jusms.llm

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/** A GGUF model in the shared folder. */
data class ModelFile(val name: String, val uri: Uri, val size: Long) {
    val id: String get() = uri.toString()
}

/**
 * One model library for all of our apps: a folder in shared storage that
 * the user picks once per app (suggested: Documents/AI Models). Every app
 * reads the same GGUF files from it, so a model is downloaded once per
 * phone, not once per app.
 *
 * The convention (see docs/shared-models.md):
 * - `*.gguf`: the models. A download in progress is `<name>.gguf.part`.
 * - `models.json`: `{"models":[{"file","sha256","size","source"}]}`, kept by
 *   whichever app adds a model, so the others can trust a file without
 *   hashing it again.
 *
 * Access goes through the Storage Access Framework (a persisted tree
 * permission), which works on every Android version without broad storage
 * permissions. llama.cpp reads a model through its file descriptor.
 */
object SharedModels {
    private const val TAG = "SharedModels"
    private const val PREFS = "shared_models"
    private const val KEY_TREE = "tree"
    const val INDEX = "models.json"
    const val SUGGESTED = "Documents/AI Models"

    /** Opens the folder picker at Documents, for the caller to launch. */
    fun pickIntent(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
        putExtra(
            DocumentsContract.EXTRA_INITIAL_URI,
            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents"),
        )
        addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        )
    }

    fun setFolder(context: Context, tree: Uri) {
        context.contentResolver.takePersistableUriPermission(
            tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_TREE, tree.toString()).apply()
    }

    /** The folder, if chosen and still accessible. */
    fun folder(context: Context): Uri? {
        val s = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TREE, null) ?: return null
        val uri = Uri.parse(s)
        val granted = context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        return if (granted) uri else null
    }

    /** A readable name for the folder, e.g. "Documents/AI Models". */
    fun folderLabel(context: Context): String? = folder(context)?.let {
        DocumentsContract.getTreeDocumentId(it).substringAfter(':').ifEmpty { "Internal storage" }
    }

    private fun childrenUri(tree: Uri) =
        DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    private data class Child(val name: String, val uri: Uri, val size: Long)

    private fun children(context: Context, tree: Uri): List<Child> = runCatching {
        context.contentResolver.query(
            childrenUri(tree),
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_SIZE,
            ),
            null, null, null,
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(Child(c.getString(1) ?: "", DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)), c.getLong(2)))
                }
            }
        }.orEmpty()
    }.onFailure { Log.w(TAG, "listing failed: $it") }.getOrDefault(emptyList())

    /** The finished models in the folder, largest last. */
    fun list(context: Context): List<ModelFile> {
        val tree = folder(context) ?: return emptyList()
        return children(context, tree)
            .filter { it.name.endsWith(".gguf", ignoreCase = true) && it.size > 50L * 1024 * 1024 }
            .map { ModelFile(it.name, it.uri, it.size) }
            .sortedBy { it.size }
    }

    fun find(context: Context, name: String): ModelFile? = list(context).firstOrNull { it.name == name }

    /** The partial download for [name], created if missing, and its current size. */
    fun partFile(context: Context, name: String): Pair<Uri, Long>? {
        val tree = folder(context) ?: return null
        val partName = "$name.part"
        children(context, tree).firstOrNull { it.name == partName }?.let { return it.uri to it.size }
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val uri = DocumentsContract.createDocument(context.contentResolver, parent, "application/octet-stream", partName)
            ?: return null
        return uri to 0L
    }

    /** Renames a finished `.part` to its model name, replacing an older copy. */
    fun finish(context: Context, part: Uri, name: String): ModelFile? {
        val tree = folder(context) ?: return null
        children(context, tree).filter { it.name == name }.forEach {
            DocumentsContract.deleteDocument(context.contentResolver, it.uri)
        }
        val renamed = DocumentsContract.renameDocument(context.contentResolver, part, name) ?: return null
        return find(context, name) ?: ModelFile(name, renamed, 0)
    }

    fun delete(context: Context, model: ModelFile): Boolean = runCatching {
        DocumentsContract.deleteDocument(context.contentResolver, model.uri)
    }.getOrDefault(false).also { if (it) removeFromIndex(context, model.name) }

    fun open(context: Context, uri: Uri, mode: String = "r"): ParcelFileDescriptor? =
        runCatching { context.contentResolver.openFileDescriptor(uri, mode) }.getOrNull()

    // ---- models.json ----

    data class IndexEntry(val file: String, val sha256: String, val size: Long, val source: String)

    fun readIndex(context: Context): List<IndexEntry> {
        val tree = folder(context) ?: return emptyList()
        val child = children(context, tree).firstOrNull { it.name == INDEX } ?: return emptyList()
        return runCatching {
            val text = context.contentResolver.openInputStream(child.uri)!!.use { it.readBytes().decodeToString() }
            val arr = JSONObject(text).getJSONArray("models")
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                IndexEntry(o.getString("file"), o.optString("sha256"), o.optLong("size"), o.optString("source"))
            }
        }.getOrDefault(emptyList())
    }

    private fun writeIndex(context: Context, entries: List<IndexEntry>) {
        val tree = folder(context) ?: return
        val json = JSONObject().put("models", JSONArray().apply {
            entries.forEach {
                put(JSONObject().put("file", it.file).put("sha256", it.sha256).put("size", it.size).put("source", it.source))
            }
        }).toString(2)
        runCatching {
            val existing = children(context, tree).firstOrNull { it.name == INDEX }?.uri
            val uri = existing ?: DocumentsContract.createDocument(
                context.contentResolver,
                DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)),
                "application/json", INDEX,
            )
            context.contentResolver.openOutputStream(uri!!, "wt")!!.use { it.write(json.toByteArray()) }
        }.onFailure { Log.w(TAG, "index write failed: $it") }
    }

    fun addToIndex(context: Context, entry: IndexEntry) =
        writeIndex(context, readIndex(context).filter { it.file != entry.file } + entry)

    private fun removeFromIndex(context: Context, file: String) =
        writeIndex(context, readIndex(context).filter { it.file != file })

    /** The recorded checksum of [name], if some app verified it. */
    fun knownSha(context: Context, name: String): String? =
        readIndex(context).firstOrNull { it.file == name }?.sha256?.ifEmpty { null }
}
