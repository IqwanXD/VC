# Voice Changer (VC)

Single APK voice changer project with a shared Oboe/native DSP engine and capability-based virtual-input method selection.

- Min Android: API 21 (Android 5.0)
- ABIs: arm64-v8a, armeabi-v7a
- Android 13+: experimental Shizuku / AudioPolicy virtual-input route
- Android 5–12: compatibility audio/DSP path; universal system virtual microphone is not claimed

See [MULTI_ANDROID_METHODS.md](MULTI_ANDROID_METHODS.md) and [VIRTUMIC_A51_EXPERIMENT.md](VIRTUMIC_A51_EXPERIMENT.md) before testing.

**Important:** This project is experimental. A successful policy registration does not prove Discord, VN, or another app is receiving the processed microphone stream. Test on the target firmware and in each target app.
