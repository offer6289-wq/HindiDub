#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <sstream>
#include <string>
#include <vector>

#include "whisper.h"

#define LOG_TAG "WhisperJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

struct WhisperHolder {
    whisper_context * ctx = nullptr;
    std::atomic<bool> cancel_requested{false};
    int last_progress = 0;
};

struct CallbackCtx {
    WhisperHolder * holder = nullptr;
    JNIEnv * env = nullptr;
    jobject callback = nullptr;
    jmethodID on_progress = nullptr;
};

static bool abort_cb(void * user_data) {
    auto * holder = static_cast<WhisperHolder *>(user_data);
    return holder != nullptr && holder->cancel_requested.load(std::memory_order_relaxed);
}

static void progress_cb(struct whisper_context *, struct whisper_state *, int progress, void * user_data) {
    auto * cb = static_cast<CallbackCtx *>(user_data);
    if (!cb || !cb->holder || !cb->env || !cb->callback || !cb->on_progress) return;
    if (progress == cb->holder->last_progress) return;
    cb->holder->last_progress = progress;
    cb->env->CallVoidMethod(cb->callback, cb->on_progress, static_cast<jint>(progress));
    if (cb->env->ExceptionCheck()) {
        cb->env->ExceptionClear();
    }
}

static std::string escape_json(const std::string & s) {
    std::string out;
    out.reserve(s.size() + 8);
    for (unsigned char c : s) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out += buf;
                } else {
                    out += static_cast<char>(c);
                }
        }
    }
    return out;
}

static jbyteArray to_utf8_bytes(JNIEnv * env, const std::string & s) {
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(s.size()));
    if (!arr) return nullptr;
    if (!s.empty()) {
        env->SetByteArrayRegion(arr, 0, static_cast<jsize>(s.size()),
                                reinterpret_cast<const jbyte *>(s.data()));
    }
    return arr;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_hindidub_app_asr_WhisperNative_nativeLoadModel(
        JNIEnv * env,
        jobject /*thiz*/,
        jstring modelPath) {
    if (!modelPath) return 0;
    const char * path = env->GetStringUTFChars(modelPath, nullptr);
    if (!path) return 0;

    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    cparams.flash_attn = false;

    LOGI("Loading whisper model from %s", path);
    whisper_context * ctx = whisper_init_from_file_with_params(path, cparams);
    env->ReleaseStringUTFChars(modelPath, path);

    if (!ctx) {
        LOGE("whisper_init_from_file_with_params returned null");
        return 0;
    }

    auto * holder = new WhisperHolder();
    holder->ctx = ctx;
    LOGI("Whisper model loaded successfully");
    return reinterpret_cast<jlong>(holder);
}

JNIEXPORT void JNICALL
Java_com_hindidub_app_asr_WhisperNative_nativeRequestCancel(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jlong handle,
        jboolean cancel) {
    auto * holder = reinterpret_cast<WhisperHolder *>(handle);
    if (holder) {
        holder->cancel_requested.store(cancel == JNI_TRUE, std::memory_order_relaxed);
    }
}

JNIEXPORT void JNICALL
Java_com_hindidub_app_asr_WhisperNative_nativeFreeModel(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jlong handle) {
    auto * holder = reinterpret_cast<WhisperHolder *>(handle);
    if (!holder) return;
    if (holder->ctx) {
        whisper_free(holder->ctx);
        holder->ctx = nullptr;
    }
    delete holder;
    LOGI("Whisper model freed");
}

/**
 * Transcribes a chunk of 16kHz mono float32 audio and returns UTF-8 JSON bytes:
 * {"segments":[{"t0":0,"t1":240,"noSpeech":0.02,"text":"...","tokens":[{"t":"...","t0":0,"t1":30,"p":0.95}]}]}
 * Times are in milliseconds relative to the start of the passed chunk.
 */
JNIEXPORT jbyteArray JNICALL
Java_com_hindidub_app_asr_WhisperNative_nativeTranscribeChunkUtf8(
        JNIEnv * env,
        jobject /*thiz*/,
        jlong handle,
        jfloatArray audioSamples,
        jint nSamples,
        jint nThreads,
        jstring language,
        jobject progressCallback) {
    auto * holder = reinterpret_cast<WhisperHolder *>(handle);
    if (!holder || !holder->ctx || !audioSamples || nSamples <= 0) {
        return to_utf8_bytes(env, "{\"segments\":[]}");
    }

    holder->cancel_requested.store(false, std::memory_order_relaxed);
    holder->last_progress = -1;

    std::string lang = "en";
    if (language) {
        const char * lang_raw = env->GetStringUTFChars(language, nullptr);
        if (lang_raw && lang_raw[0] != '\0') {
            lang = lang_raw;
        }
        if (lang_raw) env->ReleaseStringUTFChars(language, lang_raw);
    }

    std::vector<float> samples(static_cast<size_t>(nSamples));
    env->GetFloatArrayRegion(audioSamples, 0, nSamples, samples.data());

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = nThreads > 0 ? nThreads : 4;
    params.language = lang.c_str();
    params.translate = false;
    params.no_context = true;
    params.no_timestamps = false;
    params.single_segment = false;
    params.print_special = false;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.token_timestamps = true;
    params.split_on_word = true;
    params.max_len = 0; // Let Kotlin SentenceMerger handle natural sentence sizing
    params.suppress_blank = true;
    params.suppress_nst = true;
    // Speed optimizations: greedy only, no fallback re-decoding stalls on long videos
    params.temperature = 0.0f;
    params.temperature_inc = 0.0f;

    // Limit encoder audio_ctx to actual chunk audio length (+ ~2.5s margin) when shorter than 24s
    const int max_ctx = whisper_model_n_audio_ctx(holder->ctx);
    const double audio_sec = static_cast<double>(nSamples) / 16000.0;
    if (max_ctx > 256 && audio_sec < 24.0) {
        int needed = static_cast<int>(std::ceil(audio_sec * 50.0)) + 128;
        int aligned = ((needed + 63) / 64) * 64;
        params.audio_ctx = std::max(128, std::min(max_ctx, aligned));
    } else {
        params.audio_ctx = 0;
    }

    params.abort_callback = abort_cb;
    params.abort_callback_user_data = holder;

    CallbackCtx cb_ctx;
    if (progressCallback) {
        jclass cls = env->GetObjectClass(progressCallback);
        jmethodID mid = env->GetMethodID(cls, "onProgress", "(I)V");
        env->DeleteLocalRef(cls);
        if (mid) {
            cb_ctx.holder = holder;
            cb_ctx.env = env;
            cb_ctx.callback = progressCallback;
            cb_ctx.on_progress = mid;
            params.progress_callback = progress_cb;
            params.progress_callback_user_data = &cb_ctx;
        }
    }

    int rc = whisper_full(holder->ctx, params, samples.data(), nSamples);
    if (holder->cancel_requested.load(std::memory_order_relaxed)) {
        return to_utf8_bytes(env, "{\"cancelled\":true,\"segments\":[]}");
    }
    if (rc != 0) {
        LOGE("whisper_full failed with rc=%d", rc);
        std::ostringstream err;
        err << "{\"error\":\"whisper_full failed (" << rc << ")\",\"segments\":[]}";
        return to_utf8_bytes(env, err.str());
    }

    const int detected_lang_id = whisper_full_lang_id(holder->ctx);
    const char * detected_lang_str = (detected_lang_id >= 0) ? whisper_lang_str(detected_lang_id) : "";
    int n_seg = whisper_full_n_segments(holder->ctx);
    std::ostringstream os;
    os << "{\"detectedLang\":\"" << escape_json(detected_lang_str ? detected_lang_str : "") << "\",\"segments\":[";
    bool first_seg = true;

    for (int i = 0; i < n_seg; ++i) {
        const char * text_raw = whisper_full_get_segment_text(holder->ctx, i);
        std::string text = text_raw ? text_raw : "";
        int64_t t0_ms = whisper_full_get_segment_t0(holder->ctx, i) * 10LL;
        int64_t t1_ms = whisper_full_get_segment_t1(holder->ctx, i) * 10LL;
        float no_speech = whisper_full_get_segment_no_speech_prob(holder->ctx, i);
        if (!std::isfinite(no_speech)) no_speech = 0.0f;

        if (!first_seg) os << ',';
        first_seg = false;
        os << "{\"t0\":" << t0_ms
           << ",\"t1\":" << t1_ms
           << ",\"noSpeech\":" << no_speech
           << ",\"text\":\"" << escape_json(text) << "\""
           << ",\"tokens\":[";

        int n_tok = whisper_full_n_tokens(holder->ctx, i);
        bool first_tok = true;
        for (int j = 0; j < n_tok; ++j) {
            const char * tok_text_raw = whisper_full_get_token_text(holder->ctx, i, j);
            if (!tok_text_raw) continue;
            std::string tok_text(tok_text_raw);
            // Skip whisper special tokens like [_BEG_], [_TT_123], <|...|>
            if (tok_text.size() >= 2 &&
                ((tok_text.front() == '[' && tok_text.back() == ']') ||
                 (tok_text.front() == '<' && tok_text.back() == '>'))) {
                continue;
            }
            whisper_token_data td = whisper_full_get_token_data(holder->ctx, i, j);
            int64_t wt0 = td.t0 >= 0 ? td.t0 * 10LL : t0_ms;
            int64_t wt1 = td.t1 >= 0 ? td.t1 * 10LL : wt0;
            float prob = std::isfinite(td.p) ? td.p : 0.0f;

            if (!first_tok) os << ',';
            first_tok = false;
            os << "{\"t\":\"" << escape_json(tok_text) << "\""
               << ",\"t0\":" << wt0
               << ",\"t1\":" << wt1
               << ",\"p\":" << prob << '}';
        }
        os << "]}";
    }
    os << "]}";
    return to_utf8_bytes(env, os.str());
}

} // extern "C"
