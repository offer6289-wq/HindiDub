#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <limits>
#include <queue>
#include <string>
#include <unordered_map>
#include <vector>

namespace mt {

/**
 * Minimal, zero-dependency SentencePiece `.model` parser, encoder (Unigram Viterbi + BPE),
 * and decoder supporting IndicTrans2 (BPE), NLLB-200 (BPE), and MADLAD-400 (Unigram + byte fallback).
 */
class SentencePieceMini {
public:
    enum PieceType {
        TYPE_NORMAL = 1,
        TYPE_UNKNOWN = 2,
        TYPE_CONTROL = 3,
        TYPE_USER_DEFINED = 4,
        TYPE_BYTE = 6
    };

    struct Piece {
        std::string text;
        float score = 0.0f;
        int type = TYPE_NORMAL;
    };

    bool load(const std::string & modelPath) {
        std::ifstream f(modelPath, std::ios::binary | std::ios::ate);
        if (!f) return false;
        const std::streamsize sz = f.tellg();
        if (sz <= 0) return false;
        f.seekg(0, std::ios::beg);
        std::vector<uint8_t> buf(static_cast<size_t>(sz));
        if (!f.read(reinterpret_cast<char *>(buf.data()), sz)) return false;

        pieces_.clear();
        piece_to_id_.clear();
        user_defined_.clear();
        for (int i = 0; i < 256; ++i) byte_to_id_[i] = -1;
        model_type_ = 1; // UNIGRAM default
        byte_fallback_ = false;
        add_dummy_prefix_ = true;
        remove_extra_whitespaces_ = true;
        escape_whitespaces_ = true;
        has_precompiled_charsmap_ = false;
        unk_id_ = 0;
        bos_id_ = 1;
        eos_id_ = 2;

        if (!parseModelProto(buf.data(), buf.size())) return false;
        if (pieces_.empty()) return false;

        max_piece_len_ = 0;
        for (size_t i = 0; i < pieces_.size(); ++i) {
            const auto & p = pieces_[i];
            piece_to_id_[p.text] = static_cast<int32_t>(i);
            if (p.type == TYPE_UNKNOWN) unk_id_ = static_cast<int32_t>(i);
            if (p.type == TYPE_NORMAL || p.type == TYPE_USER_DEFINED) {
                if (p.text.size() > max_piece_len_) max_piece_len_ = p.text.size();
            }
            if (p.type == TYPE_USER_DEFINED && !p.text.empty()) {
                user_defined_.push_back(static_cast<int32_t>(i));
            }
            if (p.type == TYPE_BYTE && p.text.size() == 6 &&
                p.text[0] == '<' && p.text[1] == '0' && p.text[2] == 'x' && p.text[5] == '>') {
                unsigned int val = 0;
                if (std::sscanf(p.text.c_str(), "<0x%02X>", &val) == 1 && val < 256) {
                    byte_to_id_[val] = static_cast<int32_t>(i);
                }
            }
        }
        // Check longest user-defined tokens first
        std::sort(user_defined_.begin(), user_defined_.end(), [this](int32_t a, int32_t b) {
            return pieces_[a].text.size() > pieces_[b].text.size();
        });
        return true;
    }

    int32_t pieceSize() const { return static_cast<int32_t>(pieces_.size()); }
    int32_t unkId() const { return unk_id_; }
    int32_t bosId() const { return bos_id_; }
    int32_t eosId() const { return eos_id_; }
    int modelType() const { return model_type_; }

    int32_t pieceToId(const std::string & piece) const {
        auto it = piece_to_id_.find(piece);
        return it == piece_to_id_.end() ? unk_id_ : it->second;
    }

    std::string idToPiece(int32_t id) const {
        if (id < 0 || id >= static_cast<int32_t>(pieces_.size())) return "";
        return pieces_[id].text;
    }

    std::vector<int32_t> encodeAsIds(const std::string & rawText) const {
        std::string norm = normalize(rawText);
        if (norm.empty()) return {};
        if (model_type_ == 2) return encodeBpe(norm);
        return encodeUnigram(norm);
    }

    std::vector<std::string> encodeAsPieces(const std::string & rawText) const {
        auto ids = encodeAsIds(rawText);
        std::vector<std::string> out;
        out.reserve(ids.size());
        for (int32_t id : ids) {
            if (id >= 0 && id < static_cast<int32_t>(pieces_.size())) {
                out.push_back(pieces_[id].text);
            }
        }
        return out;
    }

    std::string decodeIds(const std::vector<int32_t> & ids) const {
        std::string out;
        out.reserve(ids.size() * 4);
        for (int32_t id : ids) {
            if (id < 0 || id >= static_cast<int32_t>(pieces_.size())) continue;
            const auto & p = pieces_[id];
            if (p.type == TYPE_CONTROL || p.type == TYPE_UNKNOWN) continue;
            if (p.type == TYPE_BYTE && p.text.size() == 6 &&
                p.text[0] == '<' && p.text[1] == '0' && p.text[2] == 'x' && p.text[5] == '>') {
                unsigned int val = 0;
                if (std::sscanf(p.text.c_str(), "<0x%02X>", &val) == 1 && val < 256) {
                    out.push_back(static_cast<char>(val));
                }
                continue;
            }
            out += p.text;
        }
        // Replace U+2581 (\xE2\x96\x81) with ASCII space
        std::string clean;
        clean.reserve(out.size());
        for (size_t i = 0; i < out.size();) {
            if (i + 2 < out.size() &&
                static_cast<uint8_t>(out[i]) == 0xE2 &&
                static_cast<uint8_t>(out[i + 1]) == 0x96 &&
                static_cast<uint8_t>(out[i + 2]) == 0x81) {
                clean.push_back(' ');
                i += 3;
            } else {
                clean.push_back(out[i++]);
            }
        }
        // Trim leading/trailing spaces
        size_t start = 0;
        while (start < clean.size() && clean[start] == ' ') start++;
        size_t end = clean.size();
        while (end > start && clean[end - 1] == ' ') end--;
        return clean.substr(start, end - start);
    }

private:
    static constexpr const char * kSpace = "\xE2\x96\x81"; // U+2581

    std::vector<Piece> pieces_;
    std::unordered_map<std::string, int32_t> piece_to_id_;
    std::vector<int32_t> user_defined_;
    int32_t byte_to_id_[256]{};
    size_t max_piece_len_ = 0;
    int model_type_ = 1;
    bool byte_fallback_ = false;
    bool add_dummy_prefix_ = true;
    bool remove_extra_whitespaces_ = true;
    bool escape_whitespaces_ = true;
    bool has_precompiled_charsmap_ = false;
    int32_t unk_id_ = 0;
    int32_t bos_id_ = 1;
    int32_t eos_id_ = 2;

    static size_t utf8CharLen(uint8_t c) {
        if ((c & 0x80) == 0) return 1;
        if ((c & 0xE0) == 0xC0) return 2;
        if ((c & 0xF0) == 0xE0) return 3;
        if ((c & 0xF8) == 0xF0) return 4;
        return 1;
    }

    std::string normalize(const std::string & input) const {
        // Basic whitespace normalization matching SentencePiece normalizer_spec
        std::string ws;
        ws.reserve(input.size() + 8);
        bool prev_space = remove_extra_whitespaces_;
        for (size_t i = 0; i < input.size();) {
            uint8_t c = static_cast<uint8_t>(input[i]);
            bool is_ws = (c == ' ' || c == '\t' || c == '\r' || c == '\n');
            if (is_ws) {
                if (!remove_extra_whitespaces_ || !prev_space) {
                    ws.push_back(' ');
                }
                prev_space = true;
                i++;
            } else {
                // Convert UTF-8 non-breaking space U+00A0 (\xC2\xA0) or ideographic space U+3000 (\xE3\x80\x80) to space
                if (c == 0xC2 && i + 1 < input.size() && static_cast<uint8_t>(input[i + 1]) == 0xA0) {
                    if (!remove_extra_whitespaces_ || !prev_space) ws.push_back(' ');
                    prev_space = true;
                    i += 2;
                } else if (c == 0xE3 && i + 2 < input.size() &&
                           static_cast<uint8_t>(input[i + 1]) == 0x80 &&
                           static_cast<uint8_t>(input[i + 2]) == 0x80) {
                    if (!remove_extra_whitespaces_ || !prev_space) ws.push_back(' ');
                    prev_space = true;
                    i += 3;
                } else if (has_precompiled_charsmap_ && c == 0xEF && i + 2 < input.size() &&
                           (static_cast<uint8_t>(input[i + 1]) == 0xBC || static_cast<uint8_t>(input[i + 1]) == 0xBD)) {
                    // Full-width ASCII U+FF01..U+FF5E -> U+0021..U+007E (NFKC)
                    uint32_t cp = ((c & 0x0Fu) << 12) |
                                  ((static_cast<uint8_t>(input[i + 1]) & 0x3Fu) << 6) |
                                  (static_cast<uint8_t>(input[i + 2]) & 0x3Fu);
                    if (cp >= 0xFF01 && cp <= 0xFF5E) {
                        ws.push_back(static_cast<char>(cp - 0xFEE0));
                        prev_space = false;
                        i += 3;
                    } else {
                        ws.append(input, i, 3);
                        prev_space = false;
                        i += 3;
                    }
                } else {
                    size_t len = std::min(utf8CharLen(c), input.size() - i);
                    ws.append(input, i, len);
                    prev_space = false;
                    i += len;
                }
            }
        }
        if (remove_extra_whitespaces_) {
            while (!ws.empty() && ws.back() == ' ') ws.pop_back();
        }
        if (ws.empty()) return "";

        std::string out;
        out.reserve(ws.size() + 16);
        if (add_dummy_prefix_ && ws[0] != ' ') {
            out += escape_whitespaces_ ? kSpace : " ";
        }
        for (char ch : ws) {
            if (ch == ' ' && escape_whitespaces_) out += kSpace;
            else out.push_back(ch);
        }
        return out;
    }

    // ---- BPE Encoder (IndicTrans2, NLLB-200) ----
    std::vector<int32_t> encodeBpe(const std::string & text) const {
        struct Symbol {
            size_t start;
            size_t len;
            int prev;
            int next;
            bool alive;
        };
        struct Candidate {
            float score;
            int left;
            int right;
            size_t total_len;
            int32_t id;
            bool operator<(const Candidate & o) const {
                if (score != o.score) return score < o.score; // max-heap by score (closer to 0 wins)
                return left > o.left;
            }
        };

        std::vector<Symbol> syms;
        syms.reserve(text.size());
        for (size_t i = 0; i < text.size();) {
            size_t len = std::min(utf8CharLen(static_cast<uint8_t>(text[i])), text.size() - i);
            int idx = static_cast<int>(syms.size());
            syms.push_back({i, len, idx - 1, -1, true});
            if (idx > 0) syms[idx - 1].next = idx;
            i += len;
        }
        if (syms.empty()) return {};

        std::priority_queue<Candidate> pq;
        auto tryPush = [&](int left, int right) {
            if (left < 0 || right < 0 || !syms[left].alive || !syms[right].alive) return;
            std::string merged = text.substr(syms[left].start, syms[left].len + syms[right].len);
            auto it = piece_to_id_.find(merged);
            if (it == piece_to_id_.end()) return;
            const auto & p = pieces_[it->second];
            if (p.type != TYPE_NORMAL && p.type != TYPE_USER_DEFINED) return;
            pq.push({p.score, left, right, syms[left].len + syms[right].len, it->second});
        };

        for (size_t i = 0; i + 1 < syms.size(); ++i) {
            tryPush(static_cast<int>(i), static_cast<int>(i + 1));
        }

        while (!pq.empty()) {
            Candidate c = pq.top();
            pq.pop();
            if (!syms[c.left].alive || !syms[c.right].alive) continue;
            if (syms[c.left].next != c.right) continue;
            if (syms[c.left].len + syms[c.right].len != c.total_len) continue;

            syms[c.left].len = c.total_len;
            syms[c.left].next = syms[c.right].next;
            if (syms[c.right].next >= 0) {
                syms[syms[c.right].next].prev = c.left;
            }
            syms[c.right].alive = false;

            if (syms[c.left].prev >= 0) tryPush(syms[c.left].prev, c.left);
            if (syms[c.left].next >= 0) tryPush(c.left, syms[c.left].next);
        }

        std::vector<int32_t> out;
        for (int cur = 0; cur >= 0; cur = syms[cur].next) {
            if (!syms[cur].alive) continue;
            std::string s = text.substr(syms[cur].start, syms[cur].len);
            auto it = piece_to_id_.find(s);
            if (it != piece_to_id_.end()) {
                out.push_back(it->second);
            } else if (byte_fallback_) {
                for (unsigned char b : s) {
                    if (byte_to_id_[b] >= 0) out.push_back(byte_to_id_[b]);
                    else out.push_back(unk_id_);
                }
            } else {
                out.push_back(unk_id_);
            }
        }
        return out;
    }

    // ---- Unigram Viterbi Encoder (MADLAD-400) ----
    std::vector<int32_t> encodeUnigram(const std::string & text) const {
        const size_t n = text.size();
        const float kNegInf = -std::numeric_limits<float>::infinity();
        const float kUnkPenalty = -10.0f;

        std::vector<float> best(n + 1, kNegInf);
        std::vector<int32_t> best_id(n + 1, unk_id_);
        std::vector<size_t> best_prev(n + 1, 0);
        best[0] = 0.0f;

        for (size_t i = 0; i < n; ++i) {
            if (!std::isfinite(best[i])) continue;
            // Ensure UTF-8 boundary
            uint8_t lead = static_cast<uint8_t>(text[i]);
            if ((lead & 0xC0) == 0x80) continue;

            const size_t char_len = std::min(utf8CharLen(lead), n - i);
            bool found_single = false;

            const size_t max_end = std::min(n, i + max_piece_len_);
            for (size_t j = i + 1; j <= max_end; ++j) {
                if (j < n && (static_cast<uint8_t>(text[j]) & 0xC0) == 0x80) continue;
                std::string sub = text.substr(i, j - i);
                auto it = piece_to_id_.find(sub);
                if (it == piece_to_id_.end()) continue;
                const auto & p = pieces_[it->second];
                if (p.type == TYPE_CONTROL || p.type == TYPE_UNKNOWN || p.type == TYPE_BYTE) continue;
                float score = best[i] + (p.type == TYPE_USER_DEFINED ? 0.0f : p.score);
                if (j - i == char_len) found_single = true;
                if (score > best[j]) {
                    best[j] = score;
                    best_id[j] = it->second;
                    best_prev[j] = i;
                }
            }

            if (!found_single) {
                const size_t j = i + char_len;
                float score = best[i] + kUnkPenalty;
                if (score > best[j]) {
                    best[j] = score;
                    best_id[j] = unk_id_;
                    best_prev[j] = i;
                }
            }
        }

        std::vector<int32_t> rev;
        size_t pos = n;
        while (pos > 0) {
            int32_t id = best_id[pos];
            size_t prev = best_prev[pos];
            if (id == unk_id_ && byte_fallback_) {
                for (size_t k = pos; k > prev; --k) {
                    unsigned char b = static_cast<unsigned char>(text[k - 1]);
                    rev.push_back(byte_to_id_[b] >= 0 ? byte_to_id_[b] : unk_id_);
                }
            } else {
                rev.push_back(id);
            }
            pos = prev;
        }
        std::reverse(rev.begin(), rev.end());
        return rev;
    }

    // ---- Minimal Protobuf v2 Wire Reader ----
    static bool readVarint(const uint8_t * data, size_t len, size_t & pos, uint64_t & out) {
        out = 0;
        int shift = 0;
        while (pos < len && shift < 64) {
            uint8_t b = data[pos++];
            out |= static_cast<uint64_t>(b & 0x7F) << shift;
            if ((b & 0x80) == 0) return true;
            shift += 7;
        }
        return false;
    }

    static bool skipField(const uint8_t * data, size_t len, size_t & pos, uint32_t wire) {
        uint64_t v = 0;
        switch (wire) {
            case 0: return readVarint(data, len, pos, v);
            case 1: if (pos + 8 > len) return false; pos += 8; return true;
            case 2:
                if (!readVarint(data, len, pos, v)) return false;
                if (pos + v > len) return false;
                pos += static_cast<size_t>(v);
                return true;
            case 5: if (pos + 4 > len) return false; pos += 4; return true;
            default: return false;
        }
    }

    bool parsePiece(const uint8_t * data, size_t len, Piece & out) {
        size_t pos = 0;
        while (pos < len) {
            uint64_t tag = 0;
            if (!readVarint(data, len, pos, tag)) return false;
            uint32_t field = static_cast<uint32_t>(tag >> 3);
            uint32_t wire = static_cast<uint32_t>(tag & 0x7);
            if (field == 1 && wire == 2) {
                uint64_t n = 0;
                if (!readVarint(data, len, pos, n) || pos + n > len) return false;
                out.text.assign(reinterpret_cast<const char *>(data + pos), static_cast<size_t>(n));
                pos += static_cast<size_t>(n);
            } else if (field == 2 && wire == 5) {
                if (pos + 4 > len) return false;
                std::memcpy(&out.score, data + pos, 4);
                pos += 4;
            } else if (field == 3 && wire == 0) {
                uint64_t v = 0;
                if (!readVarint(data, len, pos, v)) return false;
                out.type = static_cast<int>(v);
            } else {
                if (!skipField(data, len, pos, wire)) return false;
            }
        }
        return true;
    }

    bool parseTrainerSpec(const uint8_t * data, size_t len) {
        size_t pos = 0;
        while (pos < len) {
            uint64_t tag = 0;
            if (!readVarint(data, len, pos, tag)) return false;
            uint32_t field = static_cast<uint32_t>(tag >> 3);
            uint32_t wire = static_cast<uint32_t>(tag & 0x7);
            if (field == 3 && wire == 0) {
                uint64_t v = 0;
                if (!readVarint(data, len, pos, v)) return false;
                model_type_ = static_cast<int>(v);
            } else if (field == 35 && wire == 0) {
                uint64_t v = 0;
                if (!readVarint(data, len, pos, v)) return false;
                byte_fallback_ = (v != 0);
            } else if (field == 40 && wire == 0) {
                uint64_t v = 0;
                if (!readVarint(data, len, pos, v)) return false;
                unk_id_ = static_cast<int32_t>(v);
            } else if (field == 41 && wire == 0) {
                uint64_t v = 0;
                if (!readVarint(data, len, pos, v)) return false;
                bos_id_ = static_cast<int32_t>(v);
            } else if (field == 42 && wire == 0) {
                uint64_t v = 0;
                if (!readVarint(data, len, pos, v)) return false;
                eos_id_ = static_cast<int32_t>(v);
            } else {
                if (!skipField(data, len, pos, wire)) return false;
            }
        }
        return true;
    }

    bool parseNormalizerSpec(const uint8_t * data, size_t len) {
        size_t pos = 0;
        while (pos < len) {
            uint64_t tag = 0;
            if (!readVarint(data, len, pos, tag)) return false;
            uint32_t field = static_cast<uint32_t>(tag >> 3);
            uint32_t wire = static_cast<uint32_t>(tag & 0x7);
            if (field == 2 && wire == 2) {
                uint64_t n = 0;
                if (!readVarint(data, len, pos, n) || pos + n > len) return false;
                if (n > 0) has_precompiled_charsmap_ = true;
                pos += static_cast<size_t>(n);
            } else if (field == 3 && wire == 0) {
                uint64_t v = 0;
                if (!readVarint(data, len, pos, v)) return false;
                add_dummy_prefix_ = (v != 0);
            } else if (field == 4 && wire == 0) {
                uint64_t v = 0;
                if (!readVarint(data, len, pos, v)) return false;
                remove_extra_whitespaces_ = (v != 0);
            } else if (field == 5 && wire == 0) {
                uint64_t v = 0;
                if (!readVarint(data, len, pos, v)) return false;
                escape_whitespaces_ = (v != 0);
            } else {
                if (!skipField(data, len, pos, wire)) return false;
            }
        }
        return true;
    }

    bool parseModelProto(const uint8_t * data, size_t len) {
        size_t pos = 0;
        while (pos < len) {
            uint64_t tag = 0;
            if (!readVarint(data, len, pos, tag)) return false;
            uint32_t field = static_cast<uint32_t>(tag >> 3);
            uint32_t wire = static_cast<uint32_t>(tag & 0x7);
            if (field == 1 && wire == 2) {
                uint64_t n = 0;
                if (!readVarint(data, len, pos, n) || pos + n > len) return false;
                Piece p;
                if (!parsePiece(data + pos, static_cast<size_t>(n), p)) return false;
                pieces_.push_back(std::move(p));
                pos += static_cast<size_t>(n);
            } else if (field == 2 && wire == 2) {
                uint64_t n = 0;
                if (!readVarint(data, len, pos, n) || pos + n > len) return false;
                if (!parseTrainerSpec(data + pos, static_cast<size_t>(n))) return false;
                pos += static_cast<size_t>(n);
            } else if (field == 3 && wire == 2) {
                uint64_t n = 0;
                if (!readVarint(data, len, pos, n) || pos + n > len) return false;
                if (!parseNormalizerSpec(data + pos, static_cast<size_t>(n))) return false;
                pos += static_cast<size_t>(n);
            } else {
                if (!skipField(data, len, pos, wire)) return false;
            }
        }
        return true;
    }
};

} // namespace mt
