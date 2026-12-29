package com.hindidub.app.asr

object TinyAsrNative {
    init {
        System.loadLibrary("tinyasr_jni")
    }

    external fun nativeVersion(): Int
    external fun nativeLoadModel(asrPath: String, vadPath: String, requestedThreads: Int): Long
    external fun nativeFreeModel(modelHandle: Long)
    external fun nativeGetLanguages(modelHandle: Long): Array<String>
    external fun nativePinBigCores(): Int

    external fun nativeFileNew(modelHandle: Long, lang: String, beam: Int): Long
    external fun nativeFilePush(fileHandle: Long, samples: FloatArray, count: Int)
    external fun nativeFileFinish(fileHandle: Long)
    external fun nativeFileNextUtf8(fileHandle: Long): ByteArray?
    external fun nativeFileProgress(fileHandle: Long): Float
    external fun nativeFilePosition(fileHandle: Long): Float
    external fun nativeFileFree(fileHandle: Long)

    fun fileNextJson(fileHandle: Long): String? {
        val bytes = nativeFileNextUtf8(fileHandle) ?: return null
        return String(bytes, Charsets.UTF_8)
    }
}
