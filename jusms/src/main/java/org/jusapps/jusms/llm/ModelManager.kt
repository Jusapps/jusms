package org.jusapps.jusms.llm

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.DocumentsContract
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** A model offered for download, pinned to a known file and checksum. */
data class CatalogModel(
    val id: String,
    val displayName: String,
    val fileName: String,
    val url: String,
    val sha256: String,
    val sizeMb: Int,
    val note: String,
)

/** The model in use: none (rules only), or a GGUF in the shared model folder. */
sealed interface ActiveModel {
    data object None : ActiveModel
    data class Ready(val model: ModelFile) : ActiveModel
}

/**
 * Which model categorises, and adding models to the shared folder
 * ([SharedModels]): download (checksum-verified) or import from a file.
 * "None" means rules only.
 *
 * The catalog and its checksums are the ones the Xpense buyer app ships
 * (Hugging Face LFS oids of those exact files), so both apps can share the
 * same files.
 */
object ModelManager {
    private const val PREFS = "models"
    private const val KEY_ACTIVE = "active_name"

    /** Smaller than this is a partial or broken file, not a model. */
    const val MIN_MODEL_BYTES = 50L * 1024 * 1024

    val catalog = listOf(
        CatalogModel(
            id = "qwen35-08b-q4",
            displayName = "Qwen3.5 0.8B (Q4_K_M)",
            fileName = "Qwen3.5-0.8B-Q4_K_M.gguf",
            url = "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf",
            sha256 = "bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517",
            sizeMb = 533,
            note = "Recommended. Fast, multilingual, fine on budget phones.",
        ),
        CatalogModel(
            id = "qwen35-08b-q8",
            displayName = "Qwen3.5 0.8B (Q8_0)",
            fileName = "Qwen3.5-0.8B-Q8_0.gguf",
            url = "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q8_0.gguf",
            sha256 = "0ad885ffd4bb022fc4f0d33a3308fa108ef8613159d3b3a67e23abca056b7a6c",
            sizeMb = 870,
            note = "Same model, less compressed: a little more accurate, slower.",
        ),
        CatalogModel(
            id = "qwen35-2b-q4",
            displayName = "Qwen3.5 2B (Q4_K_M)",
            fileName = "Qwen3.5-2B-Q4_K_M.gguf",
            url = "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/main/Qwen3.5-2B-Q4_K_M.gguf",
            sha256 = "aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223",
            sizeMb = 1300,
            note = "Most accurate here. Needs a phone with 6 GB RAM or more.",
        ),
        CatalogModel(
            id = "qwen25-15b-q6",
            displayName = "Qwen2.5 1.5B Instruct (Q6_K)",
            fileName = "qwen2.5-1.5b-instruct-q6_k.gguf",
            url = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q6_k.gguf",
            sha256 = "e16d94f3b1eb243f6f6be9eee51090ef5dfd741324394fd5b6e0e425c33df5c7",
            sizeMb = 1460,
            note = "Older Qwen generation.",
        ),
        CatalogModel(
            id = "llama32-1b-q6",
            displayName = "Llama 3.2 1B Instruct (Q6_K)",
            fileName = "Llama-3.2-1B-Instruct-Q6_K.gguf",
            url = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q6_K.gguf",
            sha256 = "0f4c510daf16e0d1b3bc94931fd9296c28936bebdda2593687d4eb70c5b70628",
            sizeMb = 1020,
            note = "Meta's small model. English-first.",
        ),
        CatalogModel(
            id = "smollm2-17b-q6",
            displayName = "SmolLM2 1.7B Instruct (Q6_K)",
            fileName = "SmolLM2-1.7B-Instruct-Q6_K.gguf",
            url = "https://huggingface.co/bartowski/SmolLM2-1.7B-Instruct-GGUF/resolve/main/SmolLM2-1.7B-Instruct-Q6_K.gguf",
            sha256 = "444d078fb1e14d1e35247a4f50f075d75be789713d9274c8f2cb3452b8ea01a3",
            sizeMb = 1400,
            note = "English only.",
        ),
    )

    private val _active = MutableStateFlow<ActiveModel>(ActiveModel.None)
    val active: StateFlow<ActiveModel> = _active.asStateFlow()

    fun init(context: Context) = refresh(context)

    /** Re-reads the active model (it may have been deleted by another app). */
    fun refresh(context: Context) {
        _active.value = readActive(context)
    }

    fun activeModel(context: Context): ModelFile? = (_active.value as? ActiveModel.Ready)?.model

    private fun readActive(context: Context): ActiveModel {
        val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ACTIVE, null)
            ?: return ActiveModel.None
        return SharedModels.find(context, name)?.let { ActiveModel.Ready(it) } ?: ActiveModel.None
    }

    /** Makes [model] the active one, or none (rules only) if null. */
    fun setActive(context: Context, model: ModelFile?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_ACTIVE, model?.name).apply()
        _active.value = model?.let { ActiveModel.Ready(it) } ?: ActiveModel.None
    }

    suspend fun delete(context: Context, model: ModelFile) {
        if (activeModel(context)?.name == model.name) {
            LlamaEngine.unload()
            setActive(context, null)
        }
        withContext(Dispatchers.IO) { SharedModels.delete(context, model) }
    }

    /**
     * Puts a GGUF the user picked into the shared folder (unless it's
     * already there) and makes it active. Returns it, or an error message.
     */
    suspend fun import(context: Context, uri: Uri, onProgress: (Float) -> Unit): Result<ModelFile> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireNotNull(SharedModels.folder(context)) { "Choose the shared model folder first." }
                val resolver = context.contentResolver
                var name = "imported.gguf"
                var size = -1L
                resolver.query(uri, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val si = c.getColumnIndex(OpenableColumns.SIZE)
                        if (ni >= 0) name = c.getString(ni) ?: name
                        if (si >= 0) size = c.getLong(si)
                    }
                }
                require(name.endsWith(".gguf", ignoreCase = true)) { "Pick a .gguf model file." }
                require(resolver.openInputStream(uri)!!.use(::isGguf)) { "That file isn't a GGUF model." }

                // Already in the shared folder: use it in place.
                SharedModels.find(context, name)?.takeIf { it.size == size }?.let { existing ->
                    if (SharedModels.knownSha(context, name) == null) {
                        val sha = resolver.openInputStream(existing.uri)!!.use { sha256(it, existing.size, onProgress) }
                        SharedModels.addToIndex(context, SharedModels.IndexEntry(name, sha, existing.size, "imported"))
                    }
                    setActive(context, existing)
                    return@runCatching existing
                }

                val (part, _) = requireNotNull(SharedModels.partFile(context, name)) { "Can't write to the model folder." }
                val md = java.security.MessageDigest.getInstance("SHA-256")
                resolver.openInputStream(uri)!!.use { input ->
                    resolver.openOutputStream(part, "wt")!!.use { out ->
                        val buf = ByteArray(1 shl 20)
                        var copied = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            md.update(buf, 0, n)
                            copied += n
                            if (size > 0) onProgress(copied.toFloat() / size)
                        }
                    }
                }
                val model = requireNotNull(SharedModels.finish(context, part, name)) { "Couldn't save the model." }
                val sha = md.digest().joinToString("") { "%02x".format(it) }
                SharedModels.addToIndex(context, SharedModels.IndexEntry(name, sha, model.size, "imported"))
                setActive(context, model)
                model
            }
        }

    fun isGguf(input: InputStream): Boolean {
        val magic = ByteArray(4)
        return input.read(magic) == 4 && String(magic, Charsets.US_ASCII) == "GGUF"
    }

    fun sha256(input: InputStream, total: Long, onProgress: (Float) -> Unit = {}): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 20)
        var done = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
            done += n
            onProgress(done.toFloat() / total.coerceAtLeast(1))
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
