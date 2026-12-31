package com.taskmind.data.asr

/** The native bridge: app/src/main/cpp/tinyasr_jni.c, built by scripts/build-tinyasr.sh. */
internal object TinyAsrNative {

    /** False in a build made without the library. */
    val available: Boolean by lazy { runCatching { System.loadLibrary("tinyasrjni") }.isSuccess }

    /** 0 when the model files could not be loaded. */
    external fun open(hindi: String, english: String, vad: String, languageId: String): Long

    /** One JSON array per line, or null on failure. */
    external fun read(handle: Long, pcm: FloatArray): ByteArray?

    external fun close(handle: Long)
}
