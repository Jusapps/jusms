package org.jusapps.jusms.llm

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The loaded on-device model: one at a time, process-wide, with every call
 * serialised (llama.cpp contexts aren't thread-safe). The model is read
 * from the shared folder through a file descriptor that stays open while
 * it's loaded. Loading takes a few seconds, so the model stays loaded
 * between uses, until [unload] or [IDLE_MS] without a call: then its
 * memory goes back to the phone.
 */
object LlamaEngine {
    private const val TAG = "LlamaEngine"

    /** Prompt (category list and examples) + message + reply. */
    private const val CONTEXT_SIZE = 3072

    /** Half the cores, 2 to 4: the big cores on typical phones. */
    private val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)

    private const val IDLE_MS = 5 * 60_000L

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var idle: Job? = null

    /** Restarts the idle countdown; called after every use. */
    private fun touch() {
        idle?.cancel()
        idle = scope.launch {
            delay(IDLE_MS)
            mutex.withLock {
                if (handle != 0L) Log.i(TAG, "Unloading after ${IDLE_MS / 60_000} idle minutes")
                freeLocked()
            }
        }
    }

    /** Whether a model is in memory now (answers come in a second or two). */
    val loaded get() = handle != 0L
    private var handle = 0L
    private var loadedId: String? = null

    private fun loadLocked(context: Context, model: ModelFile): Boolean {
        if (handle != 0L && loadedId == model.id) return true
        freeLocked()
        val started = System.currentTimeMillis()
        // The model is mmapped from the descriptor; the mapping stays valid
        // after the descriptor is closed.
        handle = SharedModels.open(context, model.uri)?.use { pfd ->
            LlamaNative.nativeLoad(pfd.fd, model.name, CONTEXT_SIZE, threads)
        } ?: 0L
        if (handle == 0L) return false
        loadedId = model.id
        Log.i(TAG, "Loaded ${model.name} in ${System.currentTimeMillis() - started} ms")
        return true
    }

    /**
     * Runs one chat completion with [model], loading it if needed.
     * [grammar] (GBNF, start symbol `root`) constrains the output. Null if
     * the model can't be loaded or inference fails.
     */
    suspend fun complete(
        context: Context,
        model: ModelFile,
        system: String,
        user: String,
        grammar: String?,
        maxTokens: Int,
    ): String? = mutex.withLock {
        withContext(Dispatchers.Default) {
            if (!loadLocked(context, model)) return@withContext null
            LlamaNative.nativeComplete(handle, system, user, grammar, maxTokens)
        }.also { touch() }
    }

    suspend fun unload() = mutex.withLock { freeLocked() }

    /** Loads [model] ahead of use (e.g. when search opens), so the first answer comes sooner. */
    suspend fun warm(context: Context, model: ModelFile) = mutex.withLock {
        withContext(Dispatchers.Default) { loadLocked(context, model) }.also { touch() }
    }

    private fun freeLocked() {
        if (handle != 0L) {
            LlamaNative.nativeFree(handle)
            handle = 0L
            loadedId = null
        }
    }
}
