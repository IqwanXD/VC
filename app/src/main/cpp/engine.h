#pragma once
#include <atomic>
#include <cstdint>
#include <memory>
#include <oboe/Oboe.h>

// Ring buffer SPSC (satu penulis: callback input, satu pembaca: callback output)
class PcmRing {
public:
    static constexpr int N = 16384;  // harus power of two

    int write(const int16_t* src, int n) {
        int wi = w_.load(std::memory_order_relaxed);
        int ri = r_.load(std::memory_order_acquire);
        int freeSpace = N - 1 - ((wi - ri + N) % N);
        int k = n < freeSpace ? n : freeSpace;
        for (int i = 0; i < k; ++i) buf_[(wi + i) & (N - 1)] = src[i];
        w_.store((wi + k) & (N - 1), std::memory_order_release);
        return k;
    }

    int read(int16_t* dst, int n) {
        int ri = r_.load(std::memory_order_relaxed);
        int wi = w_.load(std::memory_order_acquire);
        int avail = (wi - ri + N) % N;
        int k = n < avail ? n : avail;
        for (int i = 0; i < k; ++i) dst[i] = buf_[(ri + i) & (N - 1)];
        r_.store((ri + k) & (N - 1), std::memory_order_release);
        return k;
    }

    void reset() {
        r_.store(0);
        w_.store(0);
    }

private:
    int16_t buf_[N] = {};
    std::atomic<int> w_{0};
    std::atomic<int> r_{0};
};

class VoiceEngine : public oboe::AudioStreamDataCallback {
public:
    bool start();
    void stop();
    void setParams(float pitch, float mix, float speed, bool nr, float threshold);

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* stream,
                                          void* audioData,
                                          int32_t numFrames) override;

private:
    bool openStreams();

    std::shared_ptr<oboe::AudioStream> in_;
    std::shared_ptr<oboe::AudioStream> out_;
    PcmRing ring_;
    void* dsp_ = nullptr;  // DspState*, dibuat di start()

    std::atomic<float> pitch_{1.0f};
    std::atomic<float> mix_{1.0f};
    std::atomic<float> speed_{1.0f};
    std::atomic<bool> nr_{false};
    std::atomic<float> threshold_{0.0f};
    std::atomic<bool> running_{false};
};
