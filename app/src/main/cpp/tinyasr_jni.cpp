#ifndef _GNU_SOURCE
#define _GNU_SOURCE
#endif

#include <android/log.h>
#include <jni.h>
#include <sched.h>
#include <stdio.h>
#include <string.h>

#include "tinyasr.h"

#define LOG_TAG "HindiDubTinyASR"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

int detect_and_pin_big_cores() {
    int cap[CPU_SETSIZE];
    memset(cap, 0, sizeof(cap));
    int n = 0;
    int max_cap = 0;
    int big = 0;

    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (f == nullptr) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max_cap) max_cap = cap[n];
    }

    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++) {
        if (max_cap > 0 && cap[i] * 10 >= max_cap * 9) {
            CPU_SET(i, &set);
            big++;
        }
    }
    if (big > 0) {
        if (sched_setaffinity(0, sizeof(set), &set) != 0) {
            LOGI("Could not pin thread affinity (continuing unpinned)");
        }
    }
    return big;
}

void throw_runtime(JNIEnv *env, const char *msg) {
    jclass ex = env->FindClass("java/lang/RuntimeException");
    if (ex != nullptr) {
        env->ThrowNew(ex, msg != nullptr ? msg : "TinyASR native error");
    }
}

jbyteArray utf8_to_jbytearray(JNIEnv *env, const char *utf8) {
    if (utf8 == nullptr) return nullptr;
    size_t len = strlen(utf8);
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(len));
    if (arr == nullptr) return nullptr;
    if (len > 0) {
        env->SetByteArrayRegion(arr, 0, static_cast<jsize>(len),
                                reinterpret_cast<const jbyte *>(utf8));
    }
    return arr;
}

}  // namespace

extern "C" {

JNIEXPORT jint JNICALL
Java_com_hindidub_app_asr_TinyAsrNative_nativeVersion(JNIEnv *, jobject) {
    return static_cast<jint>(tinyasr_version());
}

JNIEXPORT jlong JNICALL
Java_com_hindidub_app_asr_TinyAsrNative_nativeLoadModel(
    JNIEnv *env,
    jobject,
    jstring jAsrPath,
    jstring jVadPath,
    jint requestedThreads
) {
    if (jAsrPath == nullptr || jVadPath == nullptr) {
        throw_runtime(env, "Model path is null");
        return 0L;
    }

    const char *asrPath = env->GetStringUTFChars(jAsrPath, nullptr);
    const char *vadPath = env->GetStringUTFChars(jVadPath, nullptr);

    char err[512];
    memset(err, 0, sizeof(err));

    tinyasr_models *m = tinyasr_load_file(asrPath, vadPath, err, sizeof(err));

    env->ReleaseStringUTFChars(jAsrPath, asrPath);
    env->ReleaseStringUTFChars(jVadPath, vadPath);

    if (m == nullptr) {
        LOGE("tinyasr_load_file failed: %s", err);
        throw_runtime(env, err[0] ? err : "Failed to load TinyASR model");
        return 0L;
    }

    int threads = requestedThreads;
    if (threads <= 0) {
        int big = detect_and_pin_big_cores();
        if (big > 4) big = 4;
        threads = big > 0 ? big : 2;
    }
    tinyasr_set_threads(m, static_cast<uint32_t>(threads));
    LOGI("Loaded TinyASR model v%u with %d thread(s), %u language(s)",
         tinyasr_version(), threads, tinyasr_lang_count(m));

    return reinterpret_cast<jlong>(m);
}

JNIEXPORT void JNICALL
Java_com_hindidub_app_asr_TinyAsrNative_nativeFreeModel(
    JNIEnv *,
    jobject,
    jlong handle
) {
    if (handle != 0L) {
        tinyasr_free(reinterpret_cast<tinyasr_models *>(handle));
    }
}

JNIEXPORT jobjectArray JNICALL
Java_com_hindidub_app_asr_TinyAsrNative_nativeGetLanguages(
    JNIEnv *env,
    jobject,
    jlong handle
) {
    jclass strClass = env->FindClass("java/lang/String");
    auto *m = reinterpret_cast<tinyasr_models *>(handle);
    if (m == nullptr) {
        return env->NewObjectArray(0, strClass, nullptr);
    }

    uint32_t count = tinyasr_lang_count(m);
    jobjectArray arr = env->NewObjectArray(static_cast<jsize>(count), strClass, nullptr);
    for (uint32_t i = 0; i < count; i++) {
        const char *code = tinyasr_lang(m, i);
        jstring s = env->NewStringUTF(code != nullptr ? code : "");
        env->SetObjectArrayElement(arr, static_cast<jsize>(i), s);
        env->DeleteLocalRef(s);
    }
    return arr;
}

JNIEXPORT jint JNICALL
Java_com_hindidub_app_asr_TinyAsrNative_nativePinBigCores(JNIEnv *, jobject) {
    return static_cast<jint>(detect_and_pin_big_cores());
}

JNIEXPORT jlong JNICALL
Java_com_hindidub_app_asr_TinyAsrNative_nativeFileNew(
    JNIEnv *env,
    jobject,
    jlong modelHandle,
    jstring jLang,
    jint beam
) {
    auto *m = reinterpret_cast<tinyasr_models *>(modelHandle);
    if (m == nullptr) {
        throw_runtime(env, "TinyASR model is not loaded");
        return 0L;
    }
    if (jLang == nullptr) {
        throw_runtime(env, "Language code is null");
        return 0L;
    }

    const char *lang = env->GetStringUTFChars(jLang, nullptr);
    char err[512];
    memset(err, 0, sizeof(err));

    tinyasr_file *f = tinyasr_file_new(
        m, lang, static_cast<uint32_t>(beam > 0 ? beam : 0), err, sizeof(err)
    );
    env->ReleaseStringUTFChars(jLang, lang);

    if (f == nullptr) {
        LOGE("tinyasr_file_new failed: %s", err);
        throw_runtime(env, err[0] ? err : "Failed to initialize TinyASR file transcription");
        return 0L;
    }

    return reinterpret_cast<jlong>(f);
}

JNIEXPORT void JNICALL
Java_com_hindidub_app_asr_TinyAsrNative_nativeFilePush(
    JNIEnv *env,
    jobject,
    jlong fileHandle,
    jfloatArray jSamples,
    jint count
) {
    auto *f = reinterpret_cast<tinyasr_file *>(fileHandle);
    if (f == nullptr || jSamples == nullptr || count <= 0) return;

    jfloat *ptr = env->GetFloatArrayElements(jSamples, nullptr);
    if (ptr == nullptr) return;

    tinyasr_file_push(f, ptr, static_cast<size_t>(count));
    env->ReleaseFloatArrayElements(jSamples, ptr, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_com_hindidub_app_asr_TinyAsrNative_nativeFileFinish(
    JNIEnv *,
    jobject,
    jlong fileHandle
) {
    auto *f = reinterpret_cast<tinyasr_file *>(fileHandle);
    if (f != nullptr) {
        tinyasr_file_finish(f);
    }
}

JNIEXPORT jbyteArray JNICALL
Java_com_hindidub_app_asr_TinyAsrNative_nativeFileNextUtf8(
    JNIEnv *env,
    jobject,
    jlong fileHandle
) {
    auto *f = reinterpret_cast<tinyasr_file *>(fileHandle);
    if (f == nullptr) return nullptr;

    const char *json = tinyasr_file_next(f);
    return utf8_to_jbytearray(env, json);
}

JNIEXPORT jfloat JNICALL
Java_com_hindidub_app_asr_TinyAsrNative_nativeFileProgress(
    JNIEnv *,
    jobject,
    jlong fileHandle
) {
    auto *f = reinterpret_cast<tinyasr_file *>(fileHandle);
    return f != nullptr ? tinyasr_file_progress(f) : -1.0f;
}

JNIEXPORT jfloat JNICALL
Java_com_hindidub_app_asr_TinyAsrNative_nativeFilePosition(
    JNIEnv *,
    jobject,
    jlong fileHandle
) {
    auto *f = reinterpret_cast<tinyasr_file *>(fileHandle);
    return f != nullptr ? tinyasr_file_position(f) : -1.0f;
}

JNIEXPORT void JNICALL
Java_com_hindidub_app_asr_TinyAsrNative_nativeFileFree(
    JNIEnv *,
    jobject,
    jlong fileHandle
) {
    if (fileHandle != 0L) {
        tinyasr_file_free(reinterpret_cast<tinyasr_file *>(fileHandle));
    }
}

}  // extern "C"
