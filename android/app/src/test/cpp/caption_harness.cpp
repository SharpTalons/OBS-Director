// The engine the phone uses, tried on a computer; never part of the app.
//   caption_harness model.bin vad.bin sound.wav(16 kHz mono 16-bit) [--gap=seconds] [--twice] [--dtw] [--stop-after=ms]
// Prints where speech was found, then every token of every speech piece with its times in the whole sound.
#include "caption_engine.h"

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <thread>
#include <vector>

using captions::Engine;
using clk = std::chrono::steady_clock;

static std::vector<float> wav(const char * path) {
    std::vector<float> out;
    FILE * f = std::fopen(path, "rb");
    if (!f) return out;
    char id[5] = {};
    uint32_t size = 0;
    std::fseek(f, 12, SEEK_SET);
    while (std::fread(id, 1, 4, f) == 4 && std::fread(&size, 4, 1, f) == 1) {
        if (std::strcmp(id, "data") == 0) {
            std::vector<int16_t> s(size / 2);
            s.resize(std::fread(s.data(), 2, s.size(), f));
            for (int16_t v : s) out.push_back(v / 32768.0f);
            break;
        }
        std::fseek(f, size + (size & 1), SEEK_CUR);
    }
    std::fclose(f);
    return out;
}

template <typename T> static T take(const std::vector<uint8_t> & b, size_t & at) {
    T v;
    std::memcpy(&v, b.data() + at, sizeof(T));
    at += sizeof(T);
    return v;
}

static long ms(clk::time_point from) { return std::chrono::duration_cast<std::chrono::milliseconds>(clk::now() - from).count(); }

int main(int argc, char ** argv) {
    if (argc < 4) return 2;
    int gap = 8, stopAfter = -1;
    bool twice = false, dtw = false;
    for (int i = 4; i < argc; i++) {
        std::string a = argv[i];
        if (a.rfind("--gap=", 0) == 0) gap = std::atoi(a.c_str() + 6);
        else if (a == "--twice") twice = true;
        else if (a == "--dtw") dtw = true;
        else if (a.rfind("--stop-after=", 0) == 0) stopAfter = std::atoi(a.c_str() + 13);
    }
    std::vector<float> sound = wav(argv[3]);
    if (sound.empty()) return 2;
    if (twice) {
        std::vector<float> one = sound;
        sound.insert(sound.end(), gap * 16000, 0.0f);
        sound.insert(sound.end(), one.begin(), one.end());
    }
    Engine * e = captions::open(argv[1], argv[2], 4, dtw);
    if (!e) return 3;
    std::vector<float> found;
    if (!captions::speech(e, sound.data(), (int) sound.size(), found)) return 4;
    for (size_t i = 0; i + 1 < found.size(); i += 2) std::printf("speech %.0f %.0f\n", found[i], found[i + 1]);

    // speech less than 2 s apart goes in one piece, as long as it stays under 28 s (CaptionLines.pieces)
    std::vector<std::pair<float, float>> pieces;
    for (size_t i = 0; i + 1 < found.size(); i += 2) {
        if (!pieces.empty() && found[i] - pieces.back().second < 2000 && found[i + 1] - pieces.back().first <= 28000)
            pieces.back().second = found[i + 1];
        else pieces.emplace_back(found[i], found[i + 1]);
    }
    // and the same room at each end
    const std::vector<std::pair<float, float>> raw = pieces;
    for (size_t i = 0; i < pieces.size(); i++) {
        pieces[i].first = std::max(raw[i].first - 250, i > 0 ? (raw[i - 1].second + raw[i].first) / 2 : 0.0f);
        pieces[i].second = std::min(raw[i].second + 300, i + 1 < raw.size() ? (raw[i].second + raw[i + 1].first) / 2 : sound.size() / 16.0f);
    }
    for (auto & piece : pieces) {
        const int a = std::max(0, (int) (piece.first * 16));
        const int b = std::min((int) sound.size(), (int) (piece.second * 16));
        std::vector<uint8_t> got;
        clk::time_point began = clk::now(), asked;
        std::thread stopper;
        if (stopAfter >= 0)
            stopper = std::thread([&] {
                std::this_thread::sleep_for(std::chrono::milliseconds(stopAfter));
                asked = clk::now();
                e->stopping.store(true);
            });
        const bool ok = captions::transcribe(e, sound.data() + a, b - a, "en", got);
        const long took = ms(began);
        if (stopper.joinable()) {
            stopper.join();
            std::printf("stopped: %s, %ld ms after it was asked\n", ok ? "no (it had finished)" : "yes", ms(asked));
            e->stopping.store(false);
            stopAfter = -1;
            if (!ok) continue;
        }
        if (!ok) return 5;
        size_t at = 0;
        const float noSpeech = take<float>(got, at);
        const int langLen = take<int32_t>(got, at);
        at += langLen;
        const int n = take<int32_t>(got, at);
        std::printf("piece %.0f %.0f noSpeech %.2f took %ld ms\n", piece.first, piece.second, noSpeech, took);
        for (int i = 0; i < n; i++) {
            const long long t0 = take<int64_t>(got, at), t1 = take<int64_t>(got, at), d = take<int64_t>(got, at);
            const float p = take<float>(got, at);
            take<float>(got, at);
            const int len = take<int32_t>(got, at);
            std::string text(reinterpret_cast<const char *>(got.data()) + at, len);
            at += len;
            std::printf("token %lld %lld %lld %.2f [%s]\n", t0 + (long long) piece.first, t1 + (long long) piece.first,
                        d < 0 ? d : d + (long long) piece.first, p, text.c_str());
        }
    }
    captions::close(e);
    return 0;
}
