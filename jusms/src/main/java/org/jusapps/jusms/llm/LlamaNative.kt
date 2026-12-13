package org.jusapps.jusms.llm

/** The JNI functions in llm_jni.cpp. Use [LlamaEngine], not this. */
internal object LlamaNative {
    init {
        System.loadLibrary("smsllm")
    }

    /** Loads from an open, readable descriptor; [name] is only for logs. The caller may close [fd] afterwards. */
    external fun nativeLoad(fd: Int, name: String, nCtx: Int, nThreads: Int): Long
    external fun nativeFree(handle: Long)
    external fun nativeComplete(
        handle: Long,
        system: String,
        user: String,
        grammar: String?,
        maxTokens: Int,
    ): String?
}
