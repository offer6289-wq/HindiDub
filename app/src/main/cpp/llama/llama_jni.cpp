#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>

#include "llama.h"

#define LOG_TAG "LlamaJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

struct LlamaHolder {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    const char * chat_template = nullptr;
    int n_ctx = 1536;
    int n_batch = 512;
    std::atomic<bool> cancel_requested{false};
};

static std::atomic<bool> g_backend_ready{false};

static void ensure_backend() {
    bool expected = false;
    if (g_backend_ready.compare_exchange_strong(expected, true)) {
        llama_backend_init();
    }
}

static bool abort_cb(void * user_data) {
    auto * holder = static_cast<LlamaHolder *>(user_data);
    return holder != nullptr && holder->cancel_requested.load(std::memory_order_relaxed);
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

static std::string jstring_to_std(JNIEnv * env, jstring jstr) {
    if (!jstr) return "";
    jsize len = env->GetStringUTFLength(jstr);
    const char * chars = env->GetStringUTFChars(jstr, nullptr);
    if (!chars) return "";
    std::string out(chars, static_cast<size_t>(len));
    env->ReleaseStringUTFChars(jstr, chars);
    return out;
}

static bool tokenize_prompt(const llama_vocab * vocab, const std::string & text, std::vector<llama_token> & tokens) {
    int32_t est = static_cast<int32_t>(text.size()) + 16;
    tokens.resize(static_cast<size_t>(est));
    int32_t n = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()),
                               tokens.data(), est, false, true);
    if (n < 0) {
        tokens.resize(static_cast<size_t>(-n));
        n = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()),
                           tokens.data(), -n, false, true);
    }
    if (n < 0) return false;
    tokens.resize(static_cast<size_t>(n));
    return true;
}

static std::string format_chat_prompt(
        const LlamaHolder * holder,
        const std::string & sys,
        const std::string & usr,
        bool no_think) {
    std::string user_msg = usr;
    if (no_think) {
        user_msg += "\n/no_think";
    }

    std::string formatted;
    if (holder->chat_template && holder->chat_template[0] != '\0') {
        llama_chat_message msgs[2];
        msgs[0].role = "system";
        msgs[0].content = sys.c_str();
        msgs[1].role = "user";
        msgs[1].content = user_msg.c_str();

        int32_t cap = static_cast<int32_t>((sys.size() + user_msg.size()) * 2 + 256);
        std::vector<char> buf(static_cast<size_t>(cap));
        int32_t needed = llama_chat_apply_template(holder->chat_template, msgs, 2, true, buf.data(), cap);
        if (needed > cap) {
            buf.resize(static_cast<size_t>(needed) + 1);
            needed = llama_chat_apply_template(holder->chat_template, msgs, 2, true, buf.data(), static_cast<int32_t>(buf.size()));
        }
        if (needed > 0) {
            formatted.assign(buf.data(), static_cast<size_t>(needed));
        }
    }

    // Fallback to standard ChatML if GGUF metadata template isn't matched by built-in formatter
    if (formatted.empty()) {
        formatted.reserve(sys.size() + user_msg.size() + 128);
        formatted += "<|im_start|>system\n";
        formatted += sys;
        formatted += "<|im_end|>\n<|im_start|>user\n";
        formatted += user_msg;
        formatted += "<|im_end|>\n<|im_start|>assistant\n";
    }

    if (no_think) {
        formatted += "<think>\n\n</think>\n\n";
    }
    return formatted;
}

static bool has_non_whitespace(const std::string & s) {
    for (unsigned char c : s) {
        if (c != ' ' && c != '\t' && c != '\r' && c != '\n') return true;
    }
    return false;
}

static void trim_stop_marker(std::string & out) {
    static const char * kStops[] = {"<|im_end|>", "<|endoftext|>", "<|im_start|>", "<|eot_id|>"};
    for (const char * stop : kStops) {
        size_t pos = out.find(stop);
        if (pos != std::string::npos) {
            out.erase(pos);
        }
    }
}

// Drop incomplete trailing UTF-8 sequence if generation was stopped mid-character
static void trim_incomplete_utf8_tail(std::string & s) {
    if (s.empty()) return;
    size_t i = s.size();
    while (i > 0 && (static_cast<unsigned char>(s[i - 1]) & 0xC0) == 0x80) {
        --i;
    }
    if (i == 0) {
        s.clear();
        return;
    }
    unsigned char lead = static_cast<unsigned char>(s[i - 1]);
    size_t expected = 1;
    if ((lead & 0x80) == 0) expected = 1;
    else if ((lead & 0xE0) == 0xC0) expected = 2;
    else if ((lead & 0xF0) == 0xE0) expected = 3;
    else if ((lead & 0xF8) == 0xF0) expected = 4;
    if (s.size() - (i - 1) < expected) {
        s.erase(i - 1);
    }
}

static bool decode_tokens_chunked(LlamaHolder * holder, std::vector<llama_token> & tokens) {
    for (size_t offset = 0; offset < tokens.size(); offset += static_cast<size_t>(holder->n_batch)) {
        if (holder->cancel_requested.load(std::memory_order_relaxed)) {
            return false;
        }
        int32_t chunk = static_cast<int32_t>(
                std::min(static_cast<size_t>(holder->n_batch), tokens.size() - offset));
        llama_batch batch = llama_batch_get_one(tokens.data() + offset, chunk);
        if (llama_decode(holder->ctx, batch) != 0) {
            return false;
        }
    }
    return true;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_hindidub_app_translate_LlamaNative_nativeLoadModel(
        JNIEnv * env,
        jobject /*thiz*/,
        jstring modelPath,
        jint nCtx,
        jint nThreads,
        jint nBatch) {
    if (!modelPath) return 0;
    ensure_backend();

    std::string path = jstring_to_std(env, modelPath);
    if (path.empty()) return 0;

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;
    mparams.load_mode = LLAMA_LOAD_MODE_MMAP;

    LOGI("Loading llama model from %s (ctx=%d, threads=%d, batch=%d)",
         path.c_str(), nCtx, nThreads, nBatch);
    llama_model * model = llama_model_load_from_file(path.c_str(), mparams);
    if (!model) {
        LOGE("llama_model_load_from_file returned null");
        return 0;
    }

    auto * holder = new LlamaHolder();
    holder->model = model;
    holder->vocab = llama_model_get_vocab(model);
    holder->chat_template = llama_model_chat_template(model, nullptr);
    holder->n_ctx = nCtx > 256 ? nCtx : 1536;
    holder->n_batch = nBatch > 64 ? nBatch : 512;

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(holder->n_ctx);
    cparams.n_batch = static_cast<uint32_t>(holder->n_batch);
    cparams.n_ubatch = static_cast<uint32_t>(holder->n_batch);
    cparams.n_threads = nThreads > 0 ? nThreads : 4;
    cparams.n_threads_batch = nThreads > 0 ? nThreads : 4;
    cparams.abort_callback = abort_cb;
    cparams.abort_callback_data = holder;

    llama_context * ctx = llama_init_from_model(model, cparams);
    if (!ctx) {
        LOGE("llama_init_from_model returned null");
        llama_model_free(model);
        delete holder;
        return 0;
    }

    holder->ctx = ctx;
    LOGI("Llama model loaded (has_chat_template=%s)", holder->chat_template ? "yes" : "no");
    return reinterpret_cast<jlong>(holder);
}

JNIEXPORT void JNICALL
Java_com_hindidub_app_translate_LlamaNative_nativeRequestCancel(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jlong handle,
        jboolean cancel) {
    auto * holder = reinterpret_cast<LlamaHolder *>(handle);
    if (holder) {
        holder->cancel_requested.store(cancel == JNI_TRUE, std::memory_order_relaxed);
    }
}

JNIEXPORT void JNICALL
Java_com_hindidub_app_translate_LlamaNative_nativeFreeModel(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jlong handle) {
    auto * holder = reinterpret_cast<LlamaHolder *>(handle);
    if (!holder) return;
    if (holder->ctx) {
        llama_free(holder->ctx);
        holder->ctx = nullptr;
    }
    if (holder->model) {
        llama_model_free(holder->model);
        holder->model = nullptr;
    }
    delete holder;
    LOGI("Llama model freed");
}

/**
 * Translates a SINGLE segment using the model's GGUF chat template.
 * Strictly clears/resets the KV cache on every call so one segment cannot contaminate the next.
 */
JNIEXPORT jbyteArray JNICALL
Java_com_hindidub_app_translate_LlamaNative_nativeGenerateUtf8(
        JNIEnv * env,
        jobject /*thiz*/,
        jlong handle,
        jstring systemPrompt,
        jstring userPrompt,
        jint maxTokens,
        jfloat temperature,
        jfloat topP,
        jint topK,
        jfloat repeatPenalty,
        jboolean noThinkPrefill) {
    auto * holder = reinterpret_cast<LlamaHolder *>(handle);
    if (!holder || !holder->ctx || !holder->vocab) {
        return to_utf8_bytes(env, "");
    }

    holder->cancel_requested.store(false, std::memory_order_relaxed);
    // Strict KV cache reset between segments so prior lines never contaminate the next
    llama_memory_clear(llama_get_memory(holder->ctx), true);

    std::string sys = jstring_to_std(env, systemPrompt);
    std::string usr = jstring_to_std(env, userPrompt);
    std::string prompt = format_chat_prompt(holder, sys, usr, noThinkPrefill == JNI_TRUE);

    std::vector<llama_token> tokens;
    if (!tokenize_prompt(holder->vocab, prompt, tokens) || tokens.empty()) {
        LOGE("Failed to tokenize prompt");
        return to_utf8_bytes(env, "");
    }

    const int max_gen = maxTokens > 0 ? maxTokens : 256;
    if (static_cast<int>(tokens.size()) + 16 >= holder->n_ctx) {
        LOGE("Prompt too long (%zu tokens) for n_ctx (%d)", tokens.size(), holder->n_ctx);
        return to_utf8_bytes(env, "");
    }

    if (!decode_tokens_chunked(holder, tokens)) {
        if (!holder->cancel_requested.load(std::memory_order_relaxed)) {
            LOGE("llama_decode failed during prompt prefill");
        }
        return to_utf8_bytes(env, "");
    }

    auto sparams = llama_sampler_chain_default_params();
    llama_sampler * smpl = llama_sampler_chain_init(sparams);
    const float rep_pen = repeatPenalty > 1.0f ? repeatPenalty : 1.0f;
    if (rep_pen > 1.001f) {
        const int32_t n_vocab = llama_vocab_n_tokens(holder->vocab);
        llama_sampler_chain_add(smpl, llama_sampler_init_penalties(n_vocab, 64, rep_pen, 0.0f, 0.0f));
    }
    if (temperature <= 0.01f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_top_k(topK > 0 ? topK : 40));
        llama_sampler_chain_add(smpl, llama_sampler_init_top_p(topP > 0.0f ? topP : 0.9f, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(42));
    }

    std::string output;
    output.reserve(512);
    char piece_buf[256];
    int available = std::max(32, std::min(max_gen, holder->n_ctx - static_cast<int>(tokens.size()) - 4));

    for (int step = 0; step < available; ++step) {
        if (holder->cancel_requested.load(std::memory_order_relaxed)) {
            break;
        }
        llama_token tok = llama_sampler_sample(smpl, holder->ctx, -1);
        if (llama_vocab_is_eog(holder->vocab, tok)) {
            break;
        }

        int32_t n = llama_token_to_piece(holder->vocab, tok, piece_buf, sizeof(piece_buf), 0, true);
        if (n > 0) {
            output.append(piece_buf, static_cast<size_t>(n));
            if (output.find("<|im_end|>") != std::string::npos ||
                output.find("<|endoftext|>") != std::string::npos ||
                output.find("<|im_start|>") != std::string::npos ||
                output.find("<|eot_id|>") != std::string::npos) {
                break;
            }
            // Stop after the first completed non-empty line (1 segment = 1 line)
            size_t nl = output.find('\n');
            if (nl != std::string::npos && has_non_whitespace(output.substr(0, nl))) {
                output.erase(nl);
                break;
            }
        }

        llama_token next_tok = tok;
        llama_batch next_batch = llama_batch_get_one(&next_tok, 1);
        if (llama_decode(holder->ctx, next_batch) != 0) {
            LOGW("llama_decode failed at step %d", step);
            break;
        }
    }

    llama_sampler_free(smpl);
    trim_stop_marker(output);
    trim_incomplete_utf8_tail(output);
    return to_utf8_bytes(env, output);
}

} // extern "C"
