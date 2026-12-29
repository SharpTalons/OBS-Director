#include "caption_engine.h"

#include "ggml-backend.h"
#include "ggml-cpu.h"
#include "whisper.h"

#include <cstring>
#include <memory>

// whisper.cpp gives its stop callback to the decoder but not to the encoder, which is most of the time taken. The linker
// sends each graph it computes through here (--wrap, see CMakeLists.txt), so every backend hears of it.
namespace captions { static thread_local Engine * working = nullptr; }
static bool stopAsked(void * data) { return static_cast<captions::Engine *>(data)->stopping.load(); }

extern "C" enum ggml_status __real_ggml_backend_sched_graph_compute(ggml_backend_sched_t sched, struct ggml_cgraph * graph);
extern "C" enum ggml_status __wrap_ggml_backend_sched_graph_compute(ggml_backend_sched_t sched, struct ggml_cgraph * graph) {
    for (int i = 0; i < ggml_backend_sched_get_n_backends(sched); i++) {
        ggml_backend_t backend = ggml_backend_sched_get_backend(sched, i);
        if (ggml_backend_is_cpu(backend))
            ggml_backend_cpu_set_abort_callback(backend, captions::working ? stopAsked : nullptr, captions::working);
    }
    return __real_ggml_backend_sched_graph_compute(sched, graph);
}

namespace captions {

static bool aborting(void * data) { return stopAsked(data); }

static void progressed(whisper_context *, whisper_state *, int progress, void * data) {
    static_cast<Engine *>(data)->percent.store(progress);
}

static void quiet(ggml_log_level, const char *, void *) {}

Engine * open(const char * model, const char * vadModel, int threads, bool dtw) {
    whisper_log_set(quiet, nullptr);
    whisper_context_params cp = whisper_context_default_params();
    cp.use_gpu = false;
    cp.flash_attn = !dtw;
    if (dtw) {
        cp.dtw_token_timestamps = true;
        cp.dtw_aheads_preset = WHISPER_AHEADS_SMALL;
    }
    Engine * e = new Engine();
    e->threads = threads;
    e->ctx = whisper_init_from_file_with_params(model, cp);
    whisper_vad_context_params vp = whisper_vad_default_context_params();
    vp.n_threads = 1;
    vp.use_gpu = false;
    e->vad = e->ctx ? whisper_vad_init_from_file_with_params(vadModel, vp) : nullptr;
    if (!e->ctx || !e->vad) {
        close(e);
        return nullptr;
    }
    return e;
}

void close(Engine * e) {
    if (!e) return;
    if (e->vad) whisper_vad_free(e->vad);
    if (e->ctx) whisper_free(e->ctx);
    delete e;
}

bool speech(Engine * e, const float * samples, int n, std::vector<float> & out) {
    out.clear();
    if (e->stopping.load()) return false;
    if (n <= 0) return true;
    whisper_vad_params p = whisper_vad_default_params();
    p.min_silence_duration_ms = 200;
    p.speech_pad_ms = 100;
    // freed however this is left
    const std::unique_ptr<whisper_vad_segments, decltype(&whisper_vad_free_segments)> s(
        whisper_vad_segments_from_samples(e->vad, p, samples, n), &whisper_vad_free_segments);
    if (!s) return false;
    const int count = whisper_vad_segments_n_segments(s.get());
    for (int i = 0; i < count; i++) {
        // hundredths of a second
        out.push_back(whisper_vad_segments_get_segment_t0(s.get(), i) * 10.0f);
        out.push_back(whisper_vad_segments_get_segment_t1(s.get(), i) * 10.0f);
    }
    return !e->stopping.load();
}

template <typename T> static void put(std::vector<uint8_t> & out, T v) {
    const uint8_t * p = reinterpret_cast<const uint8_t *>(&v);
    out.insert(out.end(), p, p + sizeof(T));
}

static void putText(std::vector<uint8_t> & out, const char * s) {
    const int32_t len = static_cast<int32_t>(std::strlen(s));
    put<int32_t>(out, len);
    out.insert(out.end(), s, s + len);
}

bool transcribe(Engine * e, const float * samples, int n, const char * language, std::vector<uint8_t> & out) {
    out.clear();
    if (e->stopping.load()) return false;
    e->percent.store(0);

    // whisper says nothing of less than a second
    std::vector<float> padded;
    const int least = WHISPER_SAMPLE_RATE * 11 / 10;
    if (n < least) {
        padded.assign(samples, samples + n);
        padded.resize(least, 0.0f);
        samples = padded.data();
        n = least;
    }

    whisper_full_params p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    p.n_threads = e->threads;
    p.language = language;
    p.translate = false;
    p.no_context = true;
    p.print_progress = false;
    p.print_realtime = false;
    p.print_special = false;
    p.print_timestamps = false;
    p.token_timestamps = true;
    p.suppress_nst = true;
    p.abort_callback = aborting;
    p.abort_callback_user_data = e;
    p.progress_callback = progressed;
    p.progress_callback_user_data = e;
    // (asked between the parts of the encoder too)
    p.encoder_begin_callback = [](whisper_context *, whisper_state *, void * data) { return !aborting(data); };
    p.encoder_begin_callback_user_data = e;

    int failed;
    {
        // the graphs computed meanwhile hear this engine's stop; let go of it even when whisper throws
        struct Working {
            explicit Working(Engine * e) { working = e; }
            ~Working() { working = nullptr; }
        } held(e);
        failed = whisper_full(e->ctx, p, samples, n);
    }
    if (failed != 0 || e->stopping.load()) return false;

    const int segments = whisper_full_n_segments(e->ctx);
    float noSpeech = segments > 0 ? 1.0f : 0.0f;
    for (int i = 0; i < segments; i++) noSpeech = std::min(noSpeech, whisper_full_get_segment_no_speech_prob(e->ctx, i));
    put<float>(out, noSpeech);
    const int lang = whisper_full_lang_id(e->ctx);
    putText(out, lang >= 0 ? whisper_lang_str(lang) : "");

    const whisper_token eot = whisper_token_eot(e->ctx);
    int32_t count = 0;
    for (int i = 0; i < segments; i++)
        for (int j = 0; j < whisper_full_n_tokens(e->ctx, i); j++)
            if (whisper_full_get_token_id(e->ctx, i, j) < eot) count++;
    put<int32_t>(out, count);
    for (int i = 0; i < segments; i++) {
        for (int j = 0; j < whisper_full_n_tokens(e->ctx, i); j++) {
            if (whisper_full_get_token_id(e->ctx, i, j) >= eot) continue;
            const whisper_token_data d = whisper_full_get_token_data(e->ctx, i, j);
            // whisper counts in hundredths of a second
            put<int64_t>(out, d.t0 * 10);
            put<int64_t>(out, d.t1 * 10);
            put<int64_t>(out, d.t_dtw < 0 ? -1 : d.t_dtw * 10);
            put<float>(out, d.p);
            put<float>(out, d.plog);
            putText(out, whisper_full_get_token_text(e->ctx, i, j));
        }
    }
    return true;
}

} // namespace captions
