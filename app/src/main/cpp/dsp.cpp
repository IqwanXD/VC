#include "dsp.h"
#include <cmath>
#include <algorithm>

namespace {
constexpr int kRing = 8192;   // harus power of two
constexpr int kLag  = 1536;  // 32 ms pada 48 kHz
}

struct DspState {
    float ring[kRing] = {};
    int   writeIdx = 0;
    double readPos = 0.0;
    float gateEnv  = 0.0f;
};

DspState* dsp_create() { return new DspState(); }
void dsp_destroy(DspState* s) { delete s; }

void dsp_process(DspState* s, int16_t* pcm, int n,
                 float pitch, float mix, float speed,
                 bool noiseReduction, float noiseThreshold) {
    const double rate = (double)pitch * (double)speed;
    const float wet = std::clamp(mix, 0.0f, 1.0f);
    const float dry = 1.0f - wet;

    for (int i = 0; i < n; ++i) {
        const float x = pcm[i] / 32768.0f;
        s->ring[s->writeIdx] = x;

        double r = std::fmod(s->readPos, (double)kRing);
        if (r < 0) r += kRing;
        const int i0 = (int)r;
        const float frac = (float)(r - i0);
        const int i1 = (i0 + 1) & (kRing - 1);
        float y = s->ring[i0] * (1.0f - frac) + s->ring[i1] * frac;

        s->readPos += rate;

        double lag = std::fmod((double)s->writeIdx - s->readPos + 2.0 * kRing, (double)kRing);
        if (lag < 64.0 || lag > kRing - 64.0) {
            s->readPos = (double)s->writeIdx - kLag;
        }
        s->writeIdx = (s->writeIdx + 1) & (kRing - 1);

        s->gateEnv = 0.99f * s->gateEnv + 0.01f * std::fabs(x);
        if (noiseReduction && s->gateEnv < noiseThreshold) {
            y = 0.0f;
        }

        float out = x * dry + y * wet;
        out = std::clamp(out, -1.0f, 1.0f);
        pcm[i] = (int16_t)(out * 32767.0f);
    }
}
