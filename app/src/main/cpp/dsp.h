#pragma once
#include <cstdint>

struct DspState;

DspState* dsp_create();
void dsp_destroy(DspState* s);

// pcm: buffer PCM 16-bit mono, diproses di tempat (in-place)
void dsp_process(DspState* s, int16_t* pcm, int n,
                 float pitch, float mix, float speed,
                 bool noiseReduction, float noiseThreshold);
