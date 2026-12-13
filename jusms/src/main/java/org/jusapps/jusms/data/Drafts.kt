package org.jusapps.jusms.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Unsent text per conversation: kept when you leave a thread, shown in the inbox. */
object Drafts {
    private const val PREFS = "drafts"
    private val state = MutableStateFlow<Map<Long, String>>(emptyMap())
    private var loaded = false

    fun all(context: Context): StateFlow<Map<Long, String>> {
        if (!loaded) {
            loaded = true
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            state.value = prefs.all.mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> (v as? String)?.let { id to it } } }.toMap()
        }
        return state
    }

    fun get(context: Context, threadId: Long): String = all(context).value[threadId].orEmpty()

    fun set(context: Context, threadId: Long, text: String) {
        if (threadId <= 0) return
        all(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (text.isBlank()) {
            prefs.remove(threadId.toString())
            state.value = state.value - threadId
        } else {
            prefs.putString(threadId.toString(), text)
            state.value = state.value + (threadId to text)
        }
        prefs.apply()
    }
}
