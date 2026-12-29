// The listening part of automatic captions, over whisper.cpp. No JNI here, so the same code is tried on a computer
// (app/src/test/cpp). One thread uses an engine; only stop() and progress() may come from another.
#pragma once

#include <atomic>
#include <cstdint>
#include <string>
#include <vector>

struct whisper_context;
struct whisper_vad_context;

namespace captions {

struct Engine {
    whisper_context * ctx = nullptr;
    whisper_vad_context * vad = nullptr;
    int threads = 4;
    std::atomic<bool> stopping{false};
    std::atomic<int> percent{0};
};

// null when either model can't be read, or there isn't the memory. [dtw] only for measuring.
Engine * open(const char * model, const char * vadModel, int threads, bool dtw = false);
void close(Engine * e);

// where someone speaks in 16 kHz mono sound: start and end in ms, in pairs; false if stopped or failed
bool speech(Engine * e, const float * samples, int n, std::vector<float> & out);

// One piece, on its own. [out] is read by CaptionNative.kt: noSpeech f32, language (i32 length, bytes), tokens i32,
// then per token t0 i64, t1 i64, dtw i64 (ms), p f32, log p f32, (i32 length, bytes). False if stopped or failed.
bool transcribe(Engine * e, const float * samples, int n, const char * language, std::vector<uint8_t> & out);

} // namespace captions
