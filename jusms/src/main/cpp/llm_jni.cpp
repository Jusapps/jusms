// JNI bridge to llama.cpp for on-device message categorisation.
//
// One Engine holds a loaded model, its context and the tokens currently in
// the KV cache. Each completion reuses the longest common prefix with the
// previous prompt, so the system prompt (the category list, the bulk of the
// tokens) is evaluated once and not again for every message. The state after
// each of the last few system prompts is also kept as a snapshot: models
// whose memory can't drop a partial sequence (recurrent or hybrid ones)
// restore it, and every model does when the app switches between features.
//
// Callers serialise access per handle (LlamaEngine does, with a mutex).

#include <jni.h>
#include <unistd.h>
#include <cstdio>
#include <android/log.h>

#include <algorithm>
#include <string>
#include <vector>

#include "llama.h"

#define TAG "smsllm"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

struct Snapshot {
    std::string sys_text;
    std::vector<llama_token> sys_tokens;  // the template applied to (system, "")
    std::vector<llama_token> tokens;      // the prefix the state covers
    std::vector<uint8_t> data;
    uint64_t used = 0;
};

struct Engine {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    const llama_vocab *vocab = nullptr;
    std::string chat_template;
    std::vector<llama_token> cached;  // tokens whose KV is in the context
    bool partial_rm = true;           // memory can drop a partial sequence

    // The state right after each recent system prompt, restored instead of
    // re-evaluating it. Several features share the model (filing, replies,
    // search, translation...), each with its own system prompt: keeping one
    // per prompt means switching between them doesn't redo the long one.
    std::vector<Snapshot> snaps;
    uint64_t clock = 0;
};

// Snapshots kept: by count, and by bytes (a phone's memory is shared).
constexpr size_t kMaxSnaps = 4;
constexpr size_t kMaxSnapBytes = 96u << 20;

void log_callback(ggml_log_level level, const char *text, void *) {
    if (level == GGML_LOG_LEVEL_ERROR) {
        __android_log_write(ANDROID_LOG_ERROR, TAG, text);
    } else if (level == GGML_LOG_LEVEL_WARN) {
        __android_log_write(ANDROID_LOG_WARN, TAG, text);
    }
}

bool backend_ready = false;

std::string jstring_to_string(JNIEnv *env, jstring s) {
    if (s == nullptr) return {};
    const char *chars = env->GetStringUTFChars(s, nullptr);
    std::string out(chars);
    env->ReleaseStringUTFChars(s, chars);
    return out;
}

// Java's NewStringUTF wants modified UTF-8 and aborts on invalid bytes, and
// a token piece can end mid-character. Build the string from UTF-16 instead.
jstring string_to_jstring(JNIEnv *env, const std::string &s) {
    std::u16string u16;
    size_t i = 0;
    while (i < s.size()) {
        unsigned char c = s[i];
        uint32_t cp;
        int len;
        if (c < 0x80) { cp = c; len = 1; }
        else if ((c >> 5) == 0x6) { cp = c & 0x1F; len = 2; }
        else if ((c >> 4) == 0xE) { cp = c & 0x0F; len = 3; }
        else if ((c >> 3) == 0x1E) { cp = c & 0x07; len = 4; }
        else { i++; continue; }
        if (i + len > s.size()) break;
        bool ok = true;
        for (int k = 1; k < len; k++) {
            unsigned char cc = s[i + k];
            if ((cc >> 6) != 0x2) { ok = false; break; }
            cp = (cp << 6) | (cc & 0x3F);
        }
        if (!ok) { i++; continue; }
        i += len;
        if (cp >= 0x10000) {
            cp -= 0x10000;
            u16.push_back(static_cast<char16_t>(0xD800 + (cp >> 10)));
            u16.push_back(static_cast<char16_t>(0xDC00 + (cp & 0x3FF)));
        } else {
            u16.push_back(static_cast<char16_t>(cp));
        }
    }
    return env->NewString(reinterpret_cast<const jchar *>(u16.data()),
                          static_cast<jsize>(u16.size()));
}

std::vector<llama_token> tokenize(const llama_vocab *vocab, const std::string &text) {
    int n = -llama_tokenize(vocab, text.c_str(), (int32_t) text.size(), nullptr, 0, true, true);
    std::vector<llama_token> tokens(std::max(n, 0));
    if (n > 0) {
        llama_tokenize(vocab, text.c_str(), (int32_t) text.size(), tokens.data(), n, true, true);
    }
    return tokens;
}

std::string token_to_piece(const llama_vocab *vocab, llama_token token) {
    char buf[256];
    int n = llama_token_to_piece(vocab, token, buf, sizeof(buf), 0, false);
    if (n < 0) {
        std::string big(-n, '\0');
        llama_token_to_piece(vocab, token, big.data(), -n, 0, false);
        return big;
    }
    return std::string(buf, n);
}

std::string apply_template(const Engine *e, const std::string &system, const std::string &user) {
    llama_chat_message msgs[2] = {
        {"system", system.c_str()},
        {"user", user.c_str()},
    };
    const char *tmpl = e->chat_template.empty() ? nullptr : e->chat_template.c_str();
    std::vector<char> buf(2 * (system.size() + user.size()) + 512);
    int n = llama_chat_apply_template(tmpl, msgs, 2, true, buf.data(), (int32_t) buf.size());
    if (n < 0) {
        // Unknown template: fall back to ChatML, which most small models use.
        n = llama_chat_apply_template("chatml", msgs, 2, true, buf.data(), (int32_t) buf.size());
    }
    if (n > (int) buf.size()) {
        buf.resize(n);
        n = llama_chat_apply_template(tmpl, msgs, 2, true, buf.data(), (int32_t) buf.size());
        if (n < 0) {
            n = llama_chat_apply_template("chatml", msgs, 2, true, buf.data(), (int32_t) buf.size());
        }
    }
    if (n < 0) return {};
    return std::string(buf.data(), n);
}

size_t common_prefix(const std::vector<llama_token> &a, const std::vector<llama_token> &b) {
    size_t n = 0;
    while (n < a.size() && n < b.size() && a[n] == b[n]) n++;
    return n;
}

// Evaluates tokens[from..] in batches of at most n_batch.
bool decode_tokens(Engine *e, std::vector<llama_token> &tokens, size_t from) {
    const size_t n_batch = llama_n_batch(e->ctx);
    for (size_t i = from; i < tokens.size(); i += n_batch) {
        size_t n = std::min(n_batch, tokens.size() - i);
        llama_batch batch = llama_batch_get_one(tokens.data() + i, (int32_t) n);
        int rc = llama_decode(e->ctx, batch);
        if (rc != 0) {
            LOGE("llama_decode failed: %d", rc);
            return false;
        }
    }
    return true;
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_org_jusapps_jusms_llm_LlamaNative_nativeLoad(
        JNIEnv *env, jobject, jint fd, jstring jname, jint n_ctx, jint n_threads) {
    if (!backend_ready) {
        llama_log_set(log_callback, nullptr);
        llama_backend_init();
        backend_ready = true;
    }
    std::string path = jstring_to_string(env, jname);

    // Load from the descriptor itself. A shared-storage file opened through
    // SAF can't be re-opened by path (not even /proc/self/fd/N), but the
    // descriptor can be read and mmapped. The mapping outlives the FILE.
    int own = dup(fd);
    FILE *file = own >= 0 ? fdopen(own, "rb") : nullptr;
    if (file == nullptr) {
        if (own >= 0) close(own);
        LOGE("could not open descriptor for %s", path.c_str());
        return 0;
    }
    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;
    llama_model *model = llama_model_load_from_file_ptr(file, mparams);
    fclose(file);
    if (model == nullptr) {
        LOGE("could not load model %s", path.c_str());
        return 0;
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = (uint32_t) n_ctx;
    cparams.n_batch = 512;
    cparams.n_threads = n_threads;
    cparams.n_threads_batch = n_threads;
    cparams.no_perf = true;
    llama_context *ctx = llama_init_from_model(model, cparams);
    if (ctx == nullptr) {
        LOGE("could not create context");
        llama_model_free(model);
        return 0;
    }

    auto *e = new Engine();
    e->model = model;
    e->ctx = ctx;
    e->vocab = llama_model_get_vocab(model);
    const char *tmpl = llama_model_chat_template(model, nullptr);
    if (tmpl != nullptr) e->chat_template = tmpl;
    LOGI("model loaded: %s (ctx %d, threads %d)", path.c_str(), n_ctx, n_threads);
    return reinterpret_cast<jlong>(e);
}

extern "C" JNIEXPORT void JNICALL
Java_org_jusapps_jusms_llm_LlamaNative_nativeFree(JNIEnv *, jobject, jlong handle) {
    auto *e = reinterpret_cast<Engine *>(handle);
    if (e == nullptr) return;
    llama_free(e->ctx);
    llama_model_free(e->model);
    delete e;
}

// Returns the completion, or null on failure. With a grammar, the output is
// constrained to it (GBNF); generation stops at end of turn or max_tokens.
extern "C" JNIEXPORT jstring JNICALL
Java_org_jusapps_jusms_llm_LlamaNative_nativeComplete(
        JNIEnv *env, jobject, jlong handle, jstring jsystem, jstring juser,
        jstring jgrammar, jint max_tokens) {
    auto *e = reinterpret_cast<Engine *>(handle);
    if (e == nullptr) return nullptr;

    std::string prompt = apply_template(e, jstring_to_string(env, jsystem),
                                        jstring_to_string(env, juser));
    if (prompt.empty()) return nullptr;
    std::vector<llama_token> tokens = tokenize(e->vocab, prompt);
    if (tokens.empty()) return nullptr;

    const int n_ctx = (int) llama_n_ctx(e->ctx);
    if ((int) tokens.size() + max_tokens >= n_ctx) {
        LOGW("prompt too long: %zu tokens", tokens.size());
        return nullptr;
    }

    std::string system = jstring_to_string(env, jsystem);
    Snapshot *snap = nullptr;
    for (auto &x : e->snaps) if (x.sys_text == system) snap = &x;
    if (snap == nullptr) {
        // Make room: drop the least recently used.
        if (e->snaps.size() >= kMaxSnaps) {
            e->snaps.erase(std::min_element(e->snaps.begin(), e->snaps.end(),
                [](const Snapshot &a, const Snapshot &b) { return a.used < b.used; }));
        }
        e->snaps.push_back(Snapshot{system, tokenize(e->vocab, apply_template(e, system, "")), {}, {}, 0});
        snap = &e->snaps.back();
    }
    snap->used = ++e->clock;

    llama_memory_t mem = llama_get_memory(e->ctx);
    size_t from = 0;

    // Keep the common prefix's KV when it covers the system prompt (the same
    // feature again); at least the last token is re-evaluated, so there are
    // logits to sample from. Otherwise restore or build the snapshot.
    size_t common = common_prefix(e->cached, tokens);
    if (common >= tokens.size()) common = tokens.size() - 1;
    size_t sys_len = std::min(common_prefix(snap->sys_tokens, tokens), tokens.size() - 1);
    bool use_prefix = false;
    if (e->partial_rm && common > 0 && (common >= sys_len || sys_len < 16)) {
        if (llama_memory_seq_rm(mem, 0, (llama_pos) common, -1)) use_prefix = true;
        else e->partial_rm = false;
    }
    // (Recurrent state can't be cut back to a prefix: those models always
    // start from the snapshot.)
    if (use_prefix) {
        from = common;
        e->cached.assign(tokens.begin(), tokens.begin() + common);
    } else {
        llama_memory_clear(mem, true);
        e->cached.clear();
        bool restored = false;
        if (!snap->data.empty() && snap->tokens.size() <= sys_len
            && std::equal(snap->tokens.begin(), snap->tokens.end(), tokens.begin())) {
            restored = llama_state_seq_set_data(e->ctx, snap->data.data(), snap->data.size(), 0) > 0;
            if (restored) {
                from = snap->tokens.size();
            } else {
                llama_memory_clear(mem, true);
            }
        }
        if (!restored && sys_len >= 16) {
            std::vector<llama_token> prefix(tokens.begin(), tokens.begin() + sys_len);
            if (decode_tokens(e, prefix, 0)) {
                size_t size = llama_state_seq_get_size(e->ctx, 0);
                // Over budget with the others: drop older ones first.
                size_t others = 0;
                for (auto &x : e->snaps) if (&x != snap) others += x.data.size();
                while (others + size > kMaxSnapBytes) {
                    Snapshot *oldest = nullptr;
                    for (auto &x : e->snaps) if (&x != snap && !x.data.empty() && (oldest == nullptr || x.used < oldest->used)) oldest = &x;
                    if (oldest == nullptr) break;
                    others -= oldest->data.size();
                    std::vector<uint8_t>().swap(oldest->data);
                    oldest->tokens.clear();
                }
                if (others + size <= kMaxSnapBytes) {
                    snap->data.resize(size);
                    if (llama_state_seq_get_data(e->ctx, snap->data.data(), size, 0) == size) {
                        snap->tokens = prefix;
                        LOGI("cached a system prompt: %zu tokens, %zu KB (%zu kept)", prefix.size(), size / 1024, e->snaps.size());
                    } else {
                        snap->data.clear();
                        snap->tokens.clear();
                    }
                }
                from = sys_len;
            } else {
                llama_memory_clear(mem, true);
                from = 0;
            }
        }
        e->cached.assign(tokens.begin(), tokens.begin() + from);
    }

    if (!decode_tokens(e, tokens, from)) {
        llama_memory_clear(mem, true);
        e->cached.clear();
        return nullptr;
    }
    e->cached = tokens;

    llama_sampler *smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    std::string grammar = jstring_to_string(env, jgrammar);
    if (!grammar.empty()) {
        llama_sampler *g = llama_sampler_init_grammar(e->vocab, grammar.c_str(), "root");
        if (g == nullptr) {
            LOGE("invalid grammar");
            llama_sampler_free(smpl);
            return nullptr;
        }
        llama_sampler_chain_add(smpl, g);
    }
    llama_sampler_chain_add(smpl, llama_sampler_init_greedy());

    std::string out;
    bool failed = false;
    for (int i = 0; i < max_tokens; i++) {
        llama_token tok = llama_sampler_sample(smpl, e->ctx, -1);
        if (llama_vocab_is_eog(e->vocab, tok)) break;
        out += token_to_piece(e->vocab, tok);
        llama_batch batch = llama_batch_get_one(&tok, 1);
        if (llama_decode(e->ctx, batch) != 0) {
            failed = true;
            break;
        }
        e->cached.push_back(tok);
    }
    llama_sampler_free(smpl);

    if (failed) {
        llama_memory_clear(mem, true);
        e->cached.clear();
        if (out.empty()) return nullptr;
    }
    return string_to_jstring(env, out);
}

