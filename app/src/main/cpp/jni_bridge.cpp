#include <jni.h>
#include "dsp.h"
#include "engine.h"

// --- Bridge lama (NativeDsp), tetap dipakai VoiceEngine.java ---

extern "C" JNIEXPORT jlong JNICALL
Java_me_voicechanger_NativeDsp_create(JNIEnv*, jclass) {
    return reinterpret_cast<jlong>(dsp_create());
}

extern "C" JNIEXPORT void JNICALL
Java_me_voicechanger_NativeDsp_destroy(JNIEnv*, jclass, jlong h) {
    dsp_destroy(reinterpret_cast<DspState*>(h));
}

extern "C" JNIEXPORT void JNICALL
Java_me_voicechanger_NativeDsp_process(JNIEnv* env, jclass, jlong h,
                                       jshortArray buf, jint n,
                                       jfloat pitch, jfloat mix, jfloat speed,
                                       jboolean nr, jfloat threshold) {
    jshort* p = env->GetShortArrayElements(buf, nullptr);
    if (p == nullptr) return;
    dsp_process(reinterpret_cast<DspState*>(h), p, n,
                pitch, mix, speed, nr == JNI_TRUE, threshold);
    env->ReleaseShortArrayElements(buf, p, 0);
}

// --- Engine Oboe realtime (dipakai MicService) ---

static VoiceEngine* g_engine = nullptr;

extern "C" JNIEXPORT jboolean JNICALL
Java_me_voicechanger_NativeEngine_start(JNIEnv*, jclass) {
    if (g_engine == nullptr) g_engine = new VoiceEngine();
    return g_engine->start() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_me_voicechanger_NativeEngine_stop(JNIEnv*, jclass) {
    if (g_engine != nullptr) g_engine->stop();
}

extern "C" JNIEXPORT void JNICALL
Java_me_voicechanger_NativeEngine_setParams(JNIEnv*, jclass,
                                            jfloat pitch, jfloat mix, jfloat speed,
                                            jboolean nr, jfloat threshold) {
    if (g_engine != nullptr) {
        g_engine->setParams(pitch, mix, speed, nr == JNI_TRUE, threshold);
    }
}
