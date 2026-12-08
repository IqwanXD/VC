#include "engine.h"
#include "dsp.h"
#include <android/log.h>
#include <vector>

#define LOG_TAG "VChangerEngine"

bool VoiceEngine::openStreams() {
    oboe::AudioStreamBuilder inB;
    inB.setDirection(oboe::Direction::Input)
       ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
       ->setSharingMode(oboe::SharingMode::Shared)
       ->setFormat(oboe::AudioFormat::I16)
       ->setFormatConversionAllowed(true)
       ->setChannelCount(oboe::Mono)
       ->setChannelConversionAllowed(true)
       ->setSampleRate(48000)
       ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
       ->setInputPreset(oboe::InputPreset::VoiceRecognition)
       ->setDataCallback(this);
    if (inB.openStream(in_) != oboe::Result::OK) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "Gagal membuka input stream");
        return false;
    }

    oboe::AudioStreamBuilder outB;
    outB.setDirection(oboe::Direction::Output)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
        ->setSharingMode(oboe::SharingMode::Shared)
        ->setFormat(oboe::AudioFormat::I16)
        ->setFormatConversionAllowed(true)
        ->setChannelCount(oboe::Mono)
        ->setChannelConversionAllowed(true)
        ->setSampleRate(48000)
        ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
        ->setUsage(oboe::Usage::Media)
        ->setContentType(oboe::ContentType::Speech)
        ->setDataCallback(this);
    if (outB.openStream(out_) != oboe::Result::OK) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "Gagal membuka output stream");
        return false;
    }
    return true;
}

bool VoiceEngine::start() {
    if (running_.load()) return true;
    if (!openStreams()) return false;

    ring_.reset();
    dsp_ = dsp_create();

    // Pakai buffer burst terkecil agar latensi rendah
    in_->setBufferSizeInFrames(in_->getFramesPerBurst() * 2);
    out_->setBufferSizeInFrames(out_->getFramesPerBurst() * 2);

    running_.store(true);
    if (in_->requestStart() != oboe::Result::OK ||
        out_->requestStart() != oboe::Result::OK) {
        stop();
        return false;
    }
    __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "Engine mulai, burst=%d",
                        out_->getFramesPerBurst());
    return true;
}

void VoiceEngine::stop() {
    running_.store(false);
    if (in_) { in_->requestStop(); in_->close(); in_.reset(); }
    if (out_) { out_->requestStop(); out_->close(); out_.reset(); }
    if (dsp_) { dsp_destroy(static_cast<DspState*>(dsp_)); dsp_ = nullptr; }
    ring_.reset();
}

void VoiceEngine::setParams(float pitch, float mix, float speed, bool nr, float threshold) {
    pitch_.store(pitch);
    mix_.store(mix);
    speed_.store(speed);
    nr_.store(nr);
    threshold_.store(threshold);
}

oboe::DataCallbackResult VoiceEngine::onAudioReady(oboe::AudioStream* stream,
                                                   void* audioData,
                                                   int32_t numFrames) {
    int16_t* pcm = static_cast<int16_t*>(audioData);

    if (stream->getDirection() == oboe::Direction::Input) {
        ring_.write(pcm, numFrames);
        return oboe::DataCallbackResult::Continue;
    }

    // Output: ambil dari ring, proses DSP, lalu kirim ke speaker/headset
    int got = ring_.read(pcm, numFrames);
    for (int i = got; i < numFrames; ++i) pcm[i] = 0;  // underflow -> diam

    if (dsp_ != nullptr) {
        dsp_process(static_cast<DspState*>(dsp_), pcm, numFrames,
                    pitch_.load(), mix_.load(), speed_.load(),
                    nr_.load(), threshold_.load());
    }
    return oboe::DataCallbackResult::Continue;
}
