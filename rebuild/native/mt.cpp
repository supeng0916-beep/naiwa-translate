#include <jni.h>
#include <algorithm>
#include <exception>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>
#include <ctranslate2/translator.h>
#include <sentencepiece_processor.h>

namespace {
using Pieces = std::vector<std::string>;
using Processor = sentencepiece::SentencePieceProcessor;

struct Engine {
  Processor source, target;
  std::unique_ptr<ctranslate2::Translator> translator;
  const bool english, useHant;
  Engine(const std::string& path, bool en, bool hant) : english(en), useHant(hant) {
    if (!source.Load(path + "/source.spm").ok() || !target.Load(path + "/target.spm").ok())
      throw std::runtime_error("Cannot load tokenizer");
    ctranslate2::ReplicaPoolConfig config;
    config.num_threads_per_replica = 3;
    translator = std::make_unique<ctranslate2::Translator>(
        path, ctranslate2::Device::CPU, ctranslate2::ComputeType::INT8_FLOAT32,
        std::vector<int>{0}, false, config);
  }

  std::string translate(const std::string& text, int beam, int mode) {
    // 0: single translation; 1: independent Hans review; 2: undivided context window.
    const bool alternatives = mode != 0;
    Pieces tokens;
    if (!source.Encode(text, &tokens).ok()) throw std::runtime_error("Tokenization failed");
    if (tokens.empty()) return {};
    // A sentence or context window must fit in one call. Never split the window across batches.
    constexpr size_t limit = 112;
    if (alternatives && tokens.size() > limit) return {};
    // Keep the language marker separate from ordinary SentencePiece tokens.
    std::vector<Pieces> input;
    size_t longest = 0;
    for (size_t i = 0; i < tokens.size(); i += limit) {
      const size_t end = std::min(tokens.size(), i + limit);
      auto& chunk = input.emplace_back();
      if (english) chunk.emplace_back(useHant && mode != 1 ? ">>cmn_Hant<<" : ">>cmn_Hans<<");
      chunk.insert(chunk.end(), tokens.begin() + i, tokens.begin() + end);
      chunk.emplace_back("</s>");
      longest = std::max(longest, chunk.size());
    }
    ctranslate2::TranslationOptions options;
    options.beam_size = beam == 4 ? 4 : (beam == 2 ? 2 : 1);
    if (alternatives) options.num_hypotheses = options.beam_size;
    options.max_input_length = limit + 2;
    options.max_decoding_length = std::min<size_t>(192, 2 * longest + 12);
    options.no_repeat_ngram_size = english ? 2 : 3;
    options.repetition_penalty = english ? 1.2f : 1.0f;
    options.disable_unk = true;
    // Marian uses <pad> as the initial decoder token only. Do not emit it as text.
    options.suppress_sequences = {{"<pad>"}};
    auto results = translator->translate_batch(input, options, 4);
    std::string answer;
    for (const auto& result : results) {
      for (const auto& choice : result.hypotheses) {
        std::string part;
        if (!target.Decode(choice, &part).ok()) throw std::runtime_error("Detokenization failed");
        if (alternatives && !answer.empty()) answer.push_back('\n');
        answer += part;
        if (!alternatives) break;
      }
    }
    return answer;
  }
};

std::string readBytes(JNIEnv* env, jbyteArray bytes) {
  if (!bytes) throw std::invalid_argument("Missing argument");
  const jsize size = env->GetArrayLength(bytes);
  std::string result(static_cast<size_t>(size), '\0');
  if (size > 0) env->GetByteArrayRegion(bytes, 0, size, reinterpret_cast<jbyte*>(result.data()));
  if (env->ExceptionCheck()) throw std::runtime_error("Cannot read data");
  return result;
}

void fail(JNIEnv* env, const char* message) {
  if (env->ExceptionCheck()) return;
  jclass cls = env->FindClass("java/lang/IllegalStateException");
  if (cls) env->ThrowNew(cls, message);
}
}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_cn_zimu_local_NativeMT_openModel(JNIEnv* env, jclass, jbyteArray path, jboolean english, jboolean hant) {
  try {
    return reinterpret_cast<jlong>(new Engine(readBytes(env, path), english != 0, hant != 0));
  } catch (const std::exception& e) {
    fail(env, e.what());
  } catch (...) {
    fail(env, "Cannot initialize translator");
  }
  return 0;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_cn_zimu_local_NativeMT_infer(JNIEnv* env, jclass, jlong ptr, jbyteArray input, jint beam, jint mode) {
  try {
    auto* engine = reinterpret_cast<Engine*>(ptr);
    if (!engine) throw std::invalid_argument("Translator closed");
    std::string output = engine->translate(readBytes(env, input), beam, mode);
    auto* bytes = env->NewByteArray(static_cast<jsize>(output.size()));
    if (bytes && !output.empty())
      env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(output.size()), reinterpret_cast<const jbyte*>(output.data()));
    return bytes;
  } catch (const std::exception& e) {
    fail(env, e.what());
  } catch (...) {
    fail(env, "Local inference failed");
  }
  return nullptr;
}

extern "C" JNIEXPORT void JNICALL
Java_cn_zimu_local_NativeMT_releaseModel(JNIEnv*, jclass, jlong ptr) {
  delete reinterpret_cast<Engine*>(ptr);
}
