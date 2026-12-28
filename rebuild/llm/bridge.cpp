#include <jni.h>
#include "llama.h"
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

namespace {
constexpr int kContext = 1024;
constexpr int kBatch = 128;
constexpr int kMaxGenerate = 256;
constexpr int kMaxPromptBytes = 16384;
constexpr int kMaxReplyBytes = 8192;

std::string readBytes(JNIEnv *env, jbyteArray bytes, int limit) {
    if (!bytes) return {};
    const int n = env->GetArrayLength(bytes);
    if (n < 1 || n > limit) return {};
    std::string result(n, '\0');
    env->GetByteArrayRegion(bytes, 0, n, reinterpret_cast<jbyte *>(result.data()));
    if (env->ExceptionCheck() || result.find('\0') != std::string::npos) return {};
    return result;
}

jbyteArray asBytes(JNIEnv *env, const std::string &s) {
    if (env->ExceptionCheck()) return nullptr;
    const auto n = static_cast<jsize>(s.size());
    jbyteArray out = env->NewByteArray(n);
    if (out && n) env->SetByteArrayRegion(out, 0, n, reinterpret_cast<const jbyte *>(s.data()));
    return out;
}

struct Session {
    std::mutex decodeLock;
    std::atomic<bool> cancelled{false};
    std::unique_ptr<llama_model, decltype(&llama_model_free)> model{nullptr, llama_model_free};
    std::unique_ptr<llama_context, decltype(&llama_free)> ctx{nullptr, llama_free};
    std::unique_ptr<llama_batch_ext, decltype(&llama_batch_ext_free)> batch{nullptr, llama_batch_ext_free};
    const llama_vocab *vocab = nullptr;
    std::vector<llama_token> previous;

    bool load(const std::string &path, int threads) {
        auto mp = llama_model_default_params();
        mp.n_gpu_layers = 0;
        mp.load_mode = LLAMA_LOAD_MODE_MMAP;
        mp.use_extra_bufts = false;
        model.reset(llama_model_load_from_file(path.c_str(), mp));
        if (!model) return false;
        vocab = llama_model_get_vocab(model.get());
        // The Java template and the termination checks are specific to HY-MT1.5.
        if (!vocab || llama_vocab_bos(vocab) != 120000 || llama_vocab_eos(vocab) != 120020)
            return false;
        auto cp = llama_context_default_params();
        cp.n_ctx = kContext;
        cp.n_seq_max = 1;
        cp.n_batch = cp.n_ubatch = kBatch;
        cp.n_outputs_max = 1;
        cp.n_threads = cp.n_threads_batch = std::clamp(threads, 1, 6);
        cp.offload_kqv = cp.op_offload = false;
        cp.abort_callback_data = this;
        cp.abort_callback = [](void *data) {
            return static_cast<Session *>(data)->cancelled.load(std::memory_order_relaxed);
        };
        ctx.reset(llama_init_from_model(model.get(), cp));
        if (!ctx || !llama_get_memory(ctx.get())) return false;
        batch.reset(llama_batch_ext_init(ctx.get()));
        return static_cast<bool>(batch);
    }

    bool decode(const llama_token *tokens, int size, int start) {
        if (cancelled.load(std::memory_order_relaxed)) return false;
        auto *b = batch.get();
        llama_batch_ext_clear(b);
        for (int i = 0; i < size; ++i) {
            int idx = llama_batch_ext_add_token(b, 0, tokens[i]);
            const llama_pos p = start + i;
            if (idx < 0 || !llama_batch_ext_set_pos(b, idx, &p)) return false;
        }
        if (!llama_batch_ext_set_output_logits(b, size-1, true)) return false;
        return llama_process(ctx.get(), LLAMA_PROCESS_TYPE_DECODE, b) == 0;
    }

    std::string generate(const std::string &prompt, int limit) {
        if (prompt.empty() || limit < 1 || limit > kMaxGenerate) return {};
        std::lock_guard<std::mutex> lock(decodeLock);
        if (cancelled.load()) return {};
        std::vector<llama_token> tokens(kContext);
        const int n = llama_tokenize(vocab, prompt.data(), static_cast<int32_t>(prompt.size()),
                                     tokens.data(), kContext, false, true);
        if (n <= 0 || n > kContext-limit || tokens[0] != llama_vocab_bos(vocab)) return {};
        tokens.resize(n);

        // Retain only an exact token prefix. Recompute the last token's logits even
        // for an identical prompt. A failed decode can't be used for the next call.
        int keep = 0;
        while (keep < n-1 && keep < static_cast<int>(previous.size()) &&
               previous[keep] == tokens[keep]) ++keep;
        previous.clear();
        auto mem = llama_get_memory(ctx.get());
        if (!keep || !llama_memory_seq_rm(mem, 0, keep, -1) ||
            llama_memory_seq_pos_max(mem, 0) != keep-1) {
            llama_memory_clear(mem, false);
            keep = 0;
        }
        for (int i = keep; i < n; i += kBatch) {
            if (!decode(tokens.data()+i, std::min(kBatch, n-i), i)) return {};
        }

        const int numTokens = llama_vocab_n_tokens(vocab);
        std::string reply;
        for (int i = 0; i < limit; ++i) {
            if (cancelled.load() || numTokens <= 0) return {};
            const float *logits = llama_get_logits_ith(ctx.get(), -1);
            if (!logits) return {};
            const llama_token next = static_cast<llama_token>(
                std::max_element(logits, logits + numTokens) - logits);
            if (!std::isfinite(logits[next])) return {};
            if (llama_vocab_is_eog(vocab, next)) {
                if (cancelled.load() || reply.empty() || reply.find('\0') != std::string::npos)
                    return {};
                previous = std::move(tokens);
                return reply;
            }
            if (i+1 == limit || llama_vocab_is_control(vocab, next)) return {};
            char piece[512];
            int bytes = llama_token_to_piece(vocab, next, piece, sizeof(piece), 0, false);
            if (bytes <= 0 || reply.size()+bytes > kMaxReplyBytes) return {};
            reply.append(piece, bytes);
            if (!decode(&next, 1, n+i)) return {};
        }
        return {};
    }
};

// Opaque IDs avoid dereferencing Java-supplied pointers. An in-flight decode owns
// its session until it unwinds, even if another thread calls close() concurrently.
std::once_flag initFlag;
std::mutex registryLock;
std::unordered_map<jlong, std::shared_ptr<Session>> registry;
jlong serial = 0;
std::shared_ptr<Session> get(jlong id, bool remove = false) {
    std::lock_guard<std::mutex> lock(registryLock);
    auto it = registry.find(id);
    if (it == registry.end()) return {};
    auto session = it->second;
    if (remove) registry.erase(it);
    return session;
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_cn_zimu_local_NaiwaLLM_open(JNIEnv *env, jclass, jbyteArray path, jint threads) {
    try {
        std::string file = readBytes(env, path, 4096);
        if (file.empty()) return 0;
        std::call_once(initFlag, [] {
            llama_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
#ifndef __ANDROID__
            ggml_backend_load_all(); // Optional macOS smoke test with Homebrew libraries.
#endif
            llama_backend_init();
        });
        auto session = std::make_shared<Session>();
        if (!session->load(file, threads)) return 0;
        std::lock_guard<std::mutex> lock(registryLock);
        if (serial == INT64_MAX) return 0;
        registry.emplace(++serial, std::move(session));
        return serial;
    } catch (...) { return 0; }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_cn_zimu_local_NaiwaLLM_generate(JNIEnv *env, jclass, jlong id, jbyteArray prompt, jint maxTokens) {
    try {
        auto session = get(id);
        if (session) return asBytes(env, session->generate(readBytes(env, prompt, kMaxPromptBytes), maxTokens));
    } catch (...) {}
    return asBytes(env, {});
}

extern "C" JNIEXPORT void JNICALL
Java_cn_zimu_local_NaiwaLLM_cancel(JNIEnv *, jclass, jlong id) {
    try {
        if (auto session = get(id)) session->cancelled.store(true);
    } catch (...) {}
}

extern "C" JNIEXPORT void JNICALL
Java_cn_zimu_local_NaiwaLLM_close(JNIEnv *, jclass, jlong id) {
    try {
        if (auto session = get(id, true)) session->cancelled.store(true);
    } catch (...) {}
}
