#include <jni.h>
#include <android/log.h>
#include <dlfcn.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <limits>
#include <string>
#include <unordered_map>
#include <vector>

#include "onnxruntime_c_api.h"
#include "sentencepiece_mini.h"

#define LOG_TAG "MtOnnxJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

// Dynamically resolved from libonnxruntime.so already shipped inside sherpa-onnx AAR
// (zero APK bloat and zero duplicate .so symbol conflicts).
using OrtGetApiBaseFn = const OrtApiBase * (*)(void);
const OrtApi * g_ort = nullptr;
void * g_ort_dl = nullptr;

bool ensureOrtApi() {
    if (g_ort != nullptr) return true;
    g_ort_dl = dlopen("libonnxruntime.so", RTLD_NOW | RTLD_GLOBAL);
    if (!g_ort_dl) {
        LOGE("dlopen(libonnxruntime.so) failed: %s", dlerror());
        return false;
    }
    auto get_base = reinterpret_cast<OrtGetApiBaseFn>(dlsym(g_ort_dl, "OrtGetApiBase"));
    if (!get_base) {
        LOGE("dlsym(OrtGetApiBase) failed: %s", dlerror());
        return false;
    }
    const OrtApiBase * base = get_base();
    if (!base) {
        LOGE("OrtGetApiBase() returned null");
        return false;
    }
    // Use exact API version 28 matching sherpa-onnx 2.0.4's ORT 1.28.2
    g_ort = base->GetApi(ORT_API_VERSION);
    if (!g_ort) {
        LOGW("GetApi(%d) returned null, falling back to GetApi(20)", ORT_API_VERSION);
        g_ort = base->GetApi(20);
    }
    if (!g_ort) {
        LOGE("Failed to obtain OrtApi handle");
        return false;
    }
    LOGI("Resolved ONNX Runtime API version %s", base->GetVersionString());
    return true;
}

bool checkStatus(OrtStatus * st, const char * ctx) {
    if (!st) return true;
    const char * msg = g_ort->GetErrorMessage(st);
    LOGE("ORT error in %s: %s", ctx, msg ? msg : "unknown");
    g_ort->ReleaseStatus(st);
    return false;
}

// Simple flat JSON string->int dictionary reader for IndicTrans2 dict.SRC.json / dict.TGT.json
bool loadSimpleDictJson(
        const std::string & path,
        std::unordered_map<std::string, int32_t> * tokToId,
        std::unordered_map<int32_t, std::string> * idToTok) {
    std::ifstream f(path, std::ios::binary | std::ios::ate);
    if (!f) return false;
    const std::streamsize sz = f.tellg();
    if (sz <= 0) return false;
    f.seekg(0, std::ios::beg);
    std::string s(static_cast<size_t>(sz), '\0');
    if (!f.read(&s[0], sz)) return false;

    size_t i = 0;
    const size_t n = s.size();
    auto skipWs = [&]() {
        while (i < n && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++;
    };
    auto readJsonString = [&](std::string & out) -> bool {
        skipWs();
        if (i >= n || s[i] != '"') return false;
        i++;
        out.clear();
        while (i < n) {
            char c = s[i++];
            if (c == '\\' && i < n) {
                char e = s[i++];
                switch (e) {
                    case '"': out.push_back('"'); break;
                    case '\\': out.push_back('\\'); break;
                    case '/': out.push_back('/'); break;
                    case 'n': out.push_back('\n'); break;
                    case 'r': out.push_back('\r'); break;
                    case 't': out.push_back('\t'); break;
                    case 'b': out.push_back('\b'); break;
                    case 'f': out.push_back('\f'); break;
                    case 'u': {
                        if (i + 4 <= n) {
                            unsigned int cp = 0;
                            if (std::sscanf(s.c_str() + i, "%4x", &cp) == 1) {
                                i += 4;
                                // Handle UTF-16 surrogate pair if present
                                if (cp >= 0xD800 && cp <= 0xDBFF && i + 6 <= n && s[i] == '\\' && s[i + 1] == 'u') {
                                    unsigned int low = 0;
                                    if (std::sscanf(s.c_str() + i + 2, "%4x", &low) == 1 && low >= 0xDC00 && low <= 0xDFFF) {
                                        i += 6;
                                        cp = 0x10000 + (((cp - 0xD800) << 10) | (low - 0xDC00));
                                    }
                                }
                                if (cp <= 0x7F) {
                                    out.push_back(static_cast<char>(cp));
                                } else if (cp <= 0x7FF) {
                                    out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
                                    out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
                                } else if (cp <= 0xFFFF) {
                                    out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
                                    out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
                                    out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
                                } else if (cp <= 0x10FFFF) {
                                    out.push_back(static_cast<char>(0xF0 | (cp >> 18)));
                                    out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
                                    out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
                                    out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
                                }
                            }
                        }
                        break;
                    }
                    default: out.push_back(e); break;
                }
            } else if (c == '"') {
                return true;
            } else {
                out.push_back(c);
            }
        }
        return false;
    };

    skipWs();
    if (i >= n || s[i] != '{') return false;
    i++;
    std::string key;
    while (i < n) {
        skipWs();
        if (i >= n || s[i] == '}') break;
        if (!readJsonString(key)) return false;
        skipWs();
        if (i >= n || s[i] != ':') return false;
        i++;
        skipWs();
        int64_t val = 0;
        bool neg = false;
        if (i < n && s[i] == '-') { neg = true; i++; }
        while (i < n && s[i] >= '0' && s[i] <= '9') {
            val = val * 10 + (s[i++] - '0');
        }
        if (neg) val = -val;
        int32_t id = static_cast<int32_t>(val);
        if (tokToId) (*tokToId)[key] = id;
        if (idToTok) (*idToTok)[id] = key;
        skipWs();
        if (i < n && s[i] == ',') i++;
    }
    return true;
}

// Parse NLLB special_tokens_map.json `additional_special_tokens` array -> lang_code -> 256001 + index
bool loadNllbLangMap(const std::string & path, std::unordered_map<std::string, int32_t> & out) {
    std::ifstream f(path, std::ios::binary | std::ios::ate);
    if (!f) return false;
    const std::streamsize sz = f.tellg();
    if (sz <= 0) return false;
    f.seekg(0, std::ios::beg);
    std::string s(static_cast<size_t>(sz), '\0');
    if (!f.read(&s[0], sz)) return false;

    const std::string marker = "\"additional_special_tokens\"";
    size_t pos = s.find(marker);
    if (pos == std::string::npos) return false;
    pos = s.find('[', pos);
    if (pos == std::string::npos) return false;
    pos++;
    int32_t nextId = 256001;
    while (pos < s.size()) {
        while (pos < s.size() && (s[pos] == ' ' || s[pos] == '\n' || s[pos] == '\r' || s[pos] == '\t' || s[pos] == ',')) pos++;
        if (pos >= s.size() || s[pos] == ']') break;
        if (s[pos] != '"') { pos++; continue; }
        pos++;
        size_t end = s.find('"', pos);
        if (end == std::string::npos) break;
        std::string tok = s.substr(pos, end - pos);
        out[tok] = nextId++;
        pos = end + 1;
    }
    return !out.empty();
}

static std::string replaceAll(std::string s, const std::string & from, const std::string & to) {
    size_t pos = 0;
    while ((pos = s.find(from, pos)) != std::string::npos) {
        s.replace(pos, from.size(), to);
        pos += to.size();
    }
    return s;
}

static std::string cleanHindiPunctuation(std::string s) {
    // Strip extra spaces placed before Hindi danda & ASCII punctuation by SentencePiece
    s = replaceAll(s, " \xE0\xA5\xA4", "\xE0\xA5\xA4"); // " ।" -> "।"
    s = replaceAll(s, " ,", ",");
    s = replaceAll(s, " .", ".");
    s = replaceAll(s, " ?", "?");
    s = replaceAll(s, " !", "!");
    s = replaceAll(s, " :", ":");
    s = replaceAll(s, " ;", ";");
    while (!s.empty() && (s.front() == ' ' || s.front() == '\n' || s.front() == '\r')) s.erase(s.begin());
    while (!s.empty() && (s.back() == ' ' || s.back() == '\n' || s.back() == '\r')) s.pop_back();
    return s;
}

enum ModelArch {
    ARCH_INDICTRANS2 = 0, // split decoder_model + decoder_with_past_model
    ARCH_NLLB200 = 1,     // merged decoder with use_cache_branch
    ARCH_MADLAD400 = 2    // merged T5 decoder with use_cache_branch
};

struct MtHolder {
    ModelArch arch = ARCH_INDICTRANS2;
    OrtEnv * env = nullptr;
    OrtSessionOptions * opts = nullptr;
    OrtSession * enc = nullptr;
    OrtSession * dec = nullptr;      // primary (or merged)
    OrtSession * dec_past = nullptr; // split decoder_with_past (IndicTrans2 only)
    OrtMemoryInfo * mem_info = nullptr;
    OrtAllocator * allocator = nullptr;

    mt::SentencePieceMini sp_src;
    mt::SentencePieceMini sp_tgt;
    std::unordered_map<std::string, int32_t> src_dict;
    std::unordered_map<int32_t, std::string> tgt_id2tok;
    std::unordered_map<std::string, int32_t> nllb_lang_to_id;

    int num_layers = 0;
    int num_heads = 0;
    int head_dim = 0;
    int32_t eos_id = 2;
    int32_t unk_id = 3;
    int32_t dec_start_id = 2;

    std::vector<std::string> dec_out_names;
    std::vector<const char *> dec_out_ptrs;
    std::vector<std::string> dec_past_out_names;
    std::vector<const char *> dec_past_out_ptrs;
    std::vector<std::string> past_in_names;

    std::atomic<bool> cancel_requested{false};

    ~MtHolder() {
        if (g_ort) {
            if (dec_past) g_ort->ReleaseSession(dec_past);
            if (dec) g_ort->ReleaseSession(dec);
            if (enc) g_ort->ReleaseSession(enc);
            if (opts) g_ort->ReleaseSessionOptions(opts);
            if (mem_info) g_ort->ReleaseMemoryInfo(mem_info);
            if (env) g_ort->ReleaseEnv(env);
        }
    }
};

std::vector<std::string> getOutputNames(OrtSession * sess, OrtAllocator * alloc) {
    size_t count = 0;
    if (!checkStatus(g_ort->SessionGetOutputCount(sess, &count), "GetOutputCount")) return {};
    std::vector<std::string> names;
    names.reserve(count);
    for (size_t i = 0; i < count; ++i) {
        char * raw = nullptr;
        if (checkStatus(g_ort->SessionGetOutputName(sess, i, alloc, &raw), "GetOutputName") && raw) {
            names.emplace_back(raw);
            (void) g_ort->AllocatorFree(alloc, raw);
        }
    }
    return names;
}

std::vector<std::string> getInputNames(OrtSession * sess, OrtAllocator * alloc) {
    size_t count = 0;
    if (!checkStatus(g_ort->SessionGetInputCount(sess, &count), "GetInputCount")) return {};
    std::vector<std::string> names;
    names.reserve(count);
    for (size_t i = 0; i < count; ++i) {
        char * raw = nullptr;
        if (checkStatus(g_ort->SessionGetInputName(sess, i, alloc, &raw), "GetInputName") && raw) {
            names.emplace_back(raw);
            (void) g_ort->AllocatorFree(alloc, raw);
        }
    }
    return names;
}

int32_t argmaxLastLogit(OrtValue * logitsVal) {
    OrtTensorTypeAndShapeInfo * info = nullptr;
    if (!checkStatus(g_ort->GetTensorTypeAndShape(logitsVal, &info), "GetTensorTypeAndShape")) return -1;
    size_t ndim = 0;
    (void) g_ort->GetDimensionsCount(info, &ndim);
    std::vector<int64_t> dims(ndim);
    (void) g_ort->GetDimensions(info, dims.data(), ndim);
    g_ort->ReleaseTensorTypeAndShapeInfo(info);
    if (ndim != 3 || dims[1] <= 0 || dims[2] <= 0) return -1;

    float * data = nullptr;
    if (!checkStatus(g_ort->GetTensorMutableData(logitsVal, reinterpret_cast<void **>(&data)), "GetTensorMutableData")) {
        return -1;
    }
    const int64_t vocab = dims[2];
    const float * last = data + (dims[1] - 1) * vocab;
    int32_t best = 0;
    float bestVal = -std::numeric_limits<float>::infinity();
    for (int64_t v = 0; v < vocab; ++v) {
        if (last[v] > bestVal) {
            bestVal = last[v];
            best = static_cast<int32_t>(v);
        }
    }
    return best;
}

void releaseValues(std::vector<OrtValue *> & vals) {
    for (auto * v : vals) {
        if (v) g_ort->ReleaseValue(v);
    }
    vals.clear();
}

static std::string translateImpl(
        MtHolder * h,
        const std::string & inputText,
        const std::string & srcLangCode,
        const std::string & tgtLangCode,
        int maxNewTokens,
        std::string & outErr) {
    h->cancel_requested.store(false, std::memory_order_relaxed);
    std::vector<int64_t> inputIds;

    if (h->arch == ARCH_INDICTRANS2) {
        std::vector<std::string> pieces;
        pieces.push_back(srcLangCode);
        pieces.push_back(tgtLangCode);
        auto body = h->sp_src.encodeAsPieces(inputText);
        pieces.insert(pieces.end(), body.begin(), body.end());
        inputIds.reserve(pieces.size() + 1);
        for (const auto & p : pieces) {
            auto it = h->src_dict.find(p);
            inputIds.push_back(it == h->src_dict.end() ? h->unk_id : it->second);
        }
        inputIds.push_back(h->eos_id);
    } else if (h->arch == ARCH_NLLB200) {
        auto itSrc = h->nllb_lang_to_id.find(srcLangCode);
        auto itTgt = h->nllb_lang_to_id.find(tgtLangCode);
        if (itSrc == h->nllb_lang_to_id.end() || itTgt == h->nllb_lang_to_id.end()) {
            outErr = "Unsupported NLLB language code: " + srcLangCode;
            return "";
        }
        auto spIds = h->sp_src.encodeAsIds(inputText);
        inputIds.reserve(spIds.size() + 2);
        inputIds.push_back(itSrc->second);
        for (int32_t id : spIds) {
            inputIds.push_back(id == 0 ? 3 : static_cast<int64_t>(id) + 1);
        }
        inputIds.push_back(2); // </s>
    } else {
        // MADLAD-400: <2hi> + spiece pieces + </s>
        const int32_t tgtTagId = h->sp_src.pieceToId("<2" + tgtLangCode + ">");
        auto spIds = h->sp_src.encodeAsIds(inputText);
        inputIds.reserve(spIds.size() + 2);
        inputIds.push_back(tgtTagId);
        for (int32_t id : spIds) inputIds.push_back(id);
        inputIds.push_back(2); // </s>
    }

    if (inputIds.size() > 256) {
        inputIds.resize(255);
        inputIds.push_back(h->eos_id);
    }
    const int64_t seqLen = static_cast<int64_t>(inputIds.size());
    std::vector<int64_t> attnMask(static_cast<size_t>(seqLen), 1);
    int64_t encShape[2] = {1, seqLen};

    OrtValue * encIdsTensor = nullptr;
    OrtValue * encMaskTensor = nullptr;
    if (!checkStatus(g_ort->CreateTensorWithDataAsOrtValue(
            h->mem_info, inputIds.data(), inputIds.size() * sizeof(int64_t),
            encShape, 2, ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &encIdsTensor), "encIds") ||
        !checkStatus(g_ort->CreateTensorWithDataAsOrtValue(
            h->mem_info, attnMask.data(), attnMask.size() * sizeof(int64_t),
            encShape, 2, ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &encMaskTensor), "encMask")) {
        if (encIdsTensor) g_ort->ReleaseValue(encIdsTensor);
        if (encMaskTensor) g_ort->ReleaseValue(encMaskTensor);
        outErr = "Failed creating encoder tensors";
        return "";
    }

    const char * encInNames[2] = {"input_ids", "attention_mask"};
    OrtValue * encInVals[2] = {encIdsTensor, encMaskTensor};
    const char * encOutNames[1] = {"last_hidden_state"};
    OrtValue * encOutVal = nullptr;

    bool ok = checkStatus(g_ort->Run(h->enc, nullptr, encInNames, encInVals, 2, encOutNames, 1, &encOutVal), "enc.Run");
    g_ort->ReleaseValue(encIdsTensor);
    if (!ok || !encOutVal) {
        g_ort->ReleaseValue(encMaskTensor);
        if (encOutVal) g_ort->ReleaseValue(encOutVal);
        outErr = "Encoder inference failed";
        return "";
    }

    if (h->cancel_requested.load(std::memory_order_relaxed)) {
        g_ort->ReleaseValue(encMaskTensor);
        g_ort->ReleaseValue(encOutVal);
        outErr = "__CANCELLED__";
        return "";
    }

    // Prepare decoder start tokens
    std::vector<int64_t> decIds;
    if (h->arch == ARCH_NLLB200) {
        auto itTgt = h->nllb_lang_to_id.find(tgtLangCode);
        decIds = {2, static_cast<int64_t>(itTgt->second)};
    } else {
        decIds = {static_cast<int64_t>(h->dec_start_id)};
    }

    std::vector<int32_t> generated;
    generated.reserve(static_cast<size_t>(maxNewTokens));
    std::vector<OrtValue *> pastValues; // 4 * num_layers elements (decoder k/v, encoder k/v)

    // Pre-allocate empty KV cache for merged decoder step 0
    std::vector<OrtValue *> emptyPast;
    static float kEmptyDummy = 0.0f;
    if (h->arch != ARCH_INDICTRANS2) {
        int64_t emptyShape[4] = {1, h->num_heads, 0, h->head_dim};
        emptyPast.reserve(static_cast<size_t>(h->num_layers * 4));
        for (int i = 0; i < h->num_layers * 4; ++i) {
            OrtValue * emptyT = nullptr;
            if (!checkStatus(g_ort->CreateTensorWithDataAsOrtValue(
                    h->mem_info, &kEmptyDummy, 0, emptyShape, 4,
                    ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &emptyT), "emptyPast")) {
                releaseValues(emptyPast);
                g_ort->ReleaseValue(encMaskTensor);
                g_ort->ReleaseValue(encOutVal);
                outErr = "Failed allocating empty KV cache";
                return "";
            }
            emptyPast.push_back(emptyT);
        }
    }

    for (int step = 0; step < maxNewTokens; ++step) {
        if (h->cancel_requested.load(std::memory_order_relaxed)) {
            outErr = "__CANCELLED__";
            break;
        }

        int64_t decShape[2] = {1, static_cast<int64_t>(decIds.size())};
        OrtValue * decIdsTensor = nullptr;
        if (!checkStatus(g_ort->CreateTensorWithDataAsOrtValue(
                h->mem_info, decIds.data(), decIds.size() * sizeof(int64_t),
                decShape, 2, ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &decIdsTensor), "decIds")) {
            outErr = "Failed creating decoder input_ids";
            break;
        }

        std::vector<OrtValue *> stepOut;
        if (h->arch == ARCH_INDICTRANS2) {
            if (step == 0) {
                const char * inNames[3] = {"input_ids", "encoder_hidden_states", "encoder_attention_mask"};
                OrtValue * inVals[3] = {decIdsTensor, encOutVal, encMaskTensor};
                stepOut.assign(h->dec_out_ptrs.size(), nullptr);
                ok = checkStatus(g_ort->Run(h->dec, nullptr, inNames, inVals, 3,
                    h->dec_out_ptrs.data(), h->dec_out_ptrs.size(), stepOut.data()), "indic.dec0");
            } else {
                std::vector<const char *> inNames;
                std::vector<OrtValue *> inVals;
                inNames.reserve(2 + h->past_in_names.size());
                inVals.reserve(2 + pastValues.size());
                inNames.push_back("input_ids"); inVals.push_back(decIdsTensor);
                inNames.push_back("encoder_attention_mask"); inVals.push_back(encMaskTensor);
                for (size_t k = 0; k < h->past_in_names.size(); ++k) {
                    inNames.push_back(h->past_in_names[k].c_str());
                    inVals.push_back(pastValues[k]);
                }
                stepOut.assign(h->dec_past_out_ptrs.size(), nullptr);
                ok = checkStatus(g_ort->Run(h->dec_past, nullptr, inNames.data(), inVals.data(), inNames.size(),
                    h->dec_past_out_ptrs.data(), h->dec_past_out_ptrs.size(), stepOut.data()), "indic.decPast");
            }
        } else {
            // Merged decoder (NLLB-200 / MADLAD-400)
            bool useCache = (step > 0);
            int64_t flagShape[1] = {1};
            OrtValue * flagTensor = nullptr;
            (void) g_ort->CreateTensorWithDataAsOrtValue(
                h->mem_info, &useCache, sizeof(bool), flagShape, 1,
                ONNX_TENSOR_ELEMENT_DATA_TYPE_BOOL, &flagTensor);

            std::vector<const char *> inNames;
            std::vector<OrtValue *> inVals;
            inNames.reserve(4 + h->past_in_names.size());
            inVals.reserve(4 + h->past_in_names.size());
            inNames.push_back("input_ids"); inVals.push_back(decIdsTensor);
            inNames.push_back("encoder_hidden_states"); inVals.push_back(encOutVal);
            inNames.push_back("encoder_attention_mask"); inVals.push_back(encMaskTensor);
            inNames.push_back("use_cache_branch"); inVals.push_back(flagTensor);
            auto & srcPast = (step == 0) ? emptyPast : pastValues;
            for (size_t k = 0; k < h->past_in_names.size(); ++k) {
                inNames.push_back(h->past_in_names[k].c_str());
                inVals.push_back(srcPast[k]);
            }
            stepOut.assign(h->dec_out_ptrs.size(), nullptr);
            ok = checkStatus(g_ort->Run(h->dec, nullptr, inNames.data(), inVals.data(), inNames.size(),
                h->dec_out_ptrs.data(), h->dec_out_ptrs.size(), stepOut.data()), "merged.dec");
            if (flagTensor) g_ort->ReleaseValue(flagTensor);
        }

        g_ort->ReleaseValue(decIdsTensor);
        if (!ok || stepOut.empty() || !stepOut[0]) {
            releaseValues(stepOut);
            outErr = "Decoder inference failed";
            break;
        }

        int32_t nextTok = argmaxLastLogit(stepOut[0]);
        g_ort->ReleaseValue(stepOut[0]);
        stepOut[0] = nullptr;

        if (nextTok < 0 || nextTok == h->eos_id) {
            releaseValues(stepOut);
            break;
        }
        generated.push_back(nextTok);
        // Guard against pathological repetition loops
        if (generated.size() >= 6) {
            size_t gs = generated.size();
            if (generated[gs - 1] == generated[gs - 2] &&
                generated[gs - 2] == generated[gs - 3] &&
                generated[gs - 3] == generated[gs - 4] &&
                generated[gs - 4] == generated[gs - 5]) {
                releaseValues(stepOut);
                break;
            }
        }

        // Update KV cache
        if (step == 0) {
            releaseValues(pastValues);
            pastValues.assign(stepOut.begin() + 1, stepOut.end());
        } else {
            // Keep existing encoder KV, replace decoder KV with fresh tensors
            const size_t nOut = stepOut.size() - 1;
            std::vector<OrtValue *> newPast(static_cast<size_t>(h->num_layers * 4), nullptr);
            if (nOut == static_cast<size_t>(h->num_layers * 4)) {
                for (int li = 0; li < h->num_layers; ++li) {
                    const size_t b = static_cast<size_t>(li * 4);
                    newPast[b] = stepOut[1 + b];
                    newPast[b + 1] = stepOut[1 + b + 1];
                    // Release unused encoder KV outputs from merged/past step
                    if (stepOut[1 + b + 2]) g_ort->ReleaseValue(stepOut[1 + b + 2]);
                    if (stepOut[1 + b + 3]) g_ort->ReleaseValue(stepOut[1 + b + 3]);
                    // Reuse step 0 encoder KV tensors
                    newPast[b + 2] = pastValues[b + 2];
                    newPast[b + 3] = pastValues[b + 3];
                    pastValues[b + 2] = nullptr;
                    pastValues[b + 3] = nullptr;
                }
            } else {
                // Only decoder KV returned (2 * num_layers)
                for (int li = 0; li < h->num_layers; ++li) {
                    const size_t b = static_cast<size_t>(li * 4);
                    newPast[b] = stepOut[1 + static_cast<size_t>(li * 2)];
                    newPast[b + 1] = stepOut[1 + static_cast<size_t>(li * 2 + 1)];
                    newPast[b + 2] = pastValues[b + 2];
                    newPast[b + 3] = pastValues[b + 3];
                    pastValues[b + 2] = nullptr;
                    pastValues[b + 3] = nullptr;
                }
            }
            releaseValues(pastValues);
            pastValues = std::move(newPast);
        }

        decIds = {static_cast<int64_t>(nextTok)};
    }

    releaseValues(pastValues);
    releaseValues(emptyPast);
    g_ort->ReleaseValue(encMaskTensor);
    g_ort->ReleaseValue(encOutVal);

    if (!outErr.empty()) return "";

    std::string decoded;
    if (h->arch == ARCH_INDICTRANS2) {
        decoded.reserve(generated.size() * 6);
        for (int32_t id : generated) {
            auto it = h->tgt_id2tok.find(id);
            if (it != h->tgt_id2tok.end()) {
                if (it->second == "</s>" || it->second == "<s>" || it->second == "<pad>") continue;
                decoded += it->second;
            }
        }
        decoded = replaceAll(decoded, "\xE2\x96\x81", " ");
    } else if (h->arch == ARCH_NLLB200) {
        const int32_t spSize = h->sp_src.pieceSize();
        std::vector<int32_t> spIds;
        spIds.reserve(generated.size());
        for (int32_t id : generated) {
            if (id >= 4 && id <= spSize) spIds.push_back(id - 1);
        }
        decoded = h->sp_src.decodeIds(spIds);
    } else {
        decoded = h->sp_src.decodeIds(generated);
    }
    return cleanHindiPunctuation(decoded);
}

static jbyteArray toUtf8Bytes(JNIEnv * env, const std::string & s) {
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
Java_com_hindidub_app_translate_MtOnnxNative_nativeLoadModel(
        JNIEnv * env,
        jobject /*thiz*/,
        jstring modelDirJ,
        jint archId,
        jint nThreads) {
    if (!modelDirJ || !ensureOrtApi()) return 0;
    const char * dirRaw = env->GetStringUTFChars(modelDirJ, nullptr);
    if (!dirRaw) return 0;
    std::string dir(dirRaw);
    env->ReleaseStringUTFChars(modelDirJ, dirRaw);

    auto * h = new MtHolder();
    h->arch = static_cast<ModelArch>(archId);

    if (!checkStatus(g_ort->CreateEnv(ORT_LOGGING_LEVEL_WARNING, "HindiDubMT", &h->env), "CreateEnv") ||
        !checkStatus(g_ort->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &h->mem_info), "CreateCpuMemoryInfo") ||
        !checkStatus(g_ort->GetAllocatorWithDefaultOptions(&h->allocator), "GetAllocator") ||
        !checkStatus(g_ort->CreateSessionOptions(&h->opts), "CreateSessionOptions")) {
        delete h;
        return 0;
    }

    const int threads = nThreads > 0 ? std::min(nThreads, 6) : 4;
    (void) g_ort->SetIntraOpNumThreads(h->opts, threads);
    (void) g_ort->SetInterOpNumThreads(h->opts, 1);
    (void) g_ort->SetSessionExecutionMode(h->opts, ORT_SEQUENTIAL);
    (void) g_ort->SetSessionGraphOptimizationLevel(h->opts, ORT_ENABLE_BASIC);
    (void) g_ort->DisableMemPattern(h->opts); // Lower peak RAM on phones

    std::string encPath, decPath, decPastPath;
    if (h->arch == ARCH_INDICTRANS2) {
        encPath = dir + "/encoder_model.onnx";
        decPath = dir + "/decoder_model.onnx";
        decPastPath = dir + "/decoder_with_past_model.onnx";
        if (!h->sp_src.load(dir + "/model.SRC") ||
            !loadSimpleDictJson(dir + "/dict.SRC.json", &h->src_dict, nullptr) ||
            !loadSimpleDictJson(dir + "/dict.TGT.json", nullptr, &h->tgt_id2tok)) {
            LOGE("Failed loading IndicTrans2 tokenizer/dicts in %s", dir.c_str());
            delete h;
            return 0;
        }
        h->eos_id = 2;
        h->unk_id = 3;
        h->dec_start_id = 2;
    } else if (h->arch == ARCH_NLLB200) {
        encPath = dir + "/encoder_model_quantized.onnx";
        decPath = dir + "/decoder_model_merged_quantized.onnx";
        if (!h->sp_src.load(dir + "/sentencepiece.bpe.model") ||
            !loadNllbLangMap(dir + "/special_tokens_map.json", h->nllb_lang_to_id)) {
            LOGE("Failed loading NLLB tokenizer/lang map in %s", dir.c_str());
            delete h;
            return 0;
        }
        h->eos_id = 2;
        h->unk_id = 3;
        h->dec_start_id = 2;
        h->num_heads = 16;
        h->head_dim = 64;
    } else {
        encPath = dir + "/encoder_model_quantized.onnx";
        decPath = dir + "/decoder_model_merged_quantized.onnx";
        if (!h->sp_src.load(dir + "/spiece.model")) {
            LOGE("Failed loading MADLAD spiece.model in %s", dir.c_str());
            delete h;
            return 0;
        }
        h->eos_id = 2;
        h->unk_id = 0;
        h->dec_start_id = 0;
        h->num_heads = 16;
        h->head_dim = 128;
    }

    LOGI("Loading MT encoder: %s (arch=%d, threads=%d)", encPath.c_str(), archId, threads);
    if (!checkStatus(g_ort->CreateSession(h->env, encPath.c_str(), h->opts, &h->enc), "CreateSession(enc)")) {
        delete h;
        return 0;
    }
    LOGI("Loading MT decoder: %s", decPath.c_str());
    if (!checkStatus(g_ort->CreateSession(h->env, decPath.c_str(), h->opts, &h->dec), "CreateSession(dec)")) {
        delete h;
        return 0;
    }
    if (h->arch == ARCH_INDICTRANS2) {
        LOGI("Loading MT decoder_with_past: %s", decPastPath.c_str());
        if (!checkStatus(g_ort->CreateSession(h->env, decPastPath.c_str(), h->opts, &h->dec_past), "CreateSession(dec_past)")) {
            delete h;
            return 0;
        }
        h->dec_past_out_names = getOutputNames(h->dec_past, h->allocator);
        for (const auto & s : h->dec_past_out_names) h->dec_past_out_ptrs.push_back(s.c_str());
    }

    h->dec_out_names = getOutputNames(h->dec, h->allocator);
    for (const auto & s : h->dec_out_names) h->dec_out_ptrs.push_back(s.c_str());
    h->num_layers = static_cast<int>((h->dec_out_names.size() - 1) / 4);

    h->past_in_names.reserve(static_cast<size_t>(h->num_layers * 4));
    for (int li = 0; li < h->num_layers; ++li) {
        h->past_in_names.push_back("past_key_values." + std::to_string(li) + ".decoder.key");
        h->past_in_names.push_back("past_key_values." + std::to_string(li) + ".decoder.value");
        h->past_in_names.push_back("past_key_values." + std::to_string(li) + ".encoder.key");
        h->past_in_names.push_back("past_key_values." + std::to_string(li) + ".encoder.value");
    }

    LOGI("MT ONNX model ready: arch=%d layers=%d", archId, h->num_layers);
    return reinterpret_cast<jlong>(h);
}

JNIEXPORT jbyteArray JNICALL
Java_com_hindidub_app_translate_MtOnnxNative_nativeTranslateUtf8(
        JNIEnv * env,
        jobject /*thiz*/,
        jlong handle,
        jbyteArray textUtf8,
        jstring srcLangJ,
        jstring tgtLangJ,
        jint maxNewTokens) {
    auto * h = reinterpret_cast<MtHolder *>(handle);
    if (!h || !textUtf8) return toUtf8Bytes(env, "");

    jsize len = env->GetArrayLength(textUtf8);
    std::string inputText(static_cast<size_t>(len), '\0');
    if (len > 0) {
        env->GetByteArrayRegion(textUtf8, 0, len, reinterpret_cast<jbyte *>(&inputText[0]));
    }
    std::string srcLang = "eng_Latn";
    if (srcLangJ) {
        const char * s = env->GetStringUTFChars(srcLangJ, nullptr);
        if (s) { srcLang = s; env->ReleaseStringUTFChars(srcLangJ, s); }
    }
    std::string tgtLang = "hin_Deva";
    if (tgtLangJ) {
        const char * t = env->GetStringUTFChars(tgtLangJ, nullptr);
        if (t) { tgtLang = t; env->ReleaseStringUTFChars(tgtLangJ, t); }
    }

    std::string err;
    std::string out = translateImpl(h, inputText, srcLang, tgtLang, maxNewTokens > 0 ? maxNewTokens : 96, err);
    if (err == "__CANCELLED__") {
        return toUtf8Bytes(env, "__CANCELLED__");
    }
    if (!err.empty()) {
        return toUtf8Bytes(env, "__ERROR__:" + err);
    }
    return toUtf8Bytes(env, out);
}

JNIEXPORT void JNICALL
Java_com_hindidub_app_translate_MtOnnxNative_nativeRequestCancel(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jlong handle,
        jboolean cancel) {
    auto * h = reinterpret_cast<MtHolder *>(handle);
    if (h) h->cancel_requested.store(cancel == JNI_TRUE, std::memory_order_relaxed);
}

JNIEXPORT void JNICALL
Java_com_hindidub_app_translate_MtOnnxNative_nativeFreeModel(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jlong handle) {
    auto * h = reinterpret_cast<MtHolder *>(handle);
    if (h) {
        delete h;
        LOGI("MT ONNX model freed");
    }
}

} // extern "C"
