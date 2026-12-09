# VC — Single APK / Multi-Android Methods (v1.4 experimental)

## Yang diperbarui

- Satu APK tetap memakai `minSdk 21`, ABI `arm64-v8a` dan `armeabi-v7a`.
- `VirtualMicManager` memisahkan deteksi kemampuan perangkat dari Audio Engine.
- Android 13+ memilih jalur eksperimen Shizuku / AudioPolicy.
- Android 5–12 tetap dapat memakai Audio Engine yang tersedia, tetapi UI menyatakan bahwa virtual microphone universal belum tersedia pada jalur APK biasa.
- `WirelessDebuggingHelper` menyediakan petunjuk dan shortcut ke Developer options.
- Versi aplikasi dinaikkan menjadi `1.4-multi-android-experimental`.

## Batasan yang tidak boleh disalahartikan

Ini adalah pembaruan arsitektur pemilihan metode dan UI kompatibilitas, bukan bukti bahwa virtual mic sudah berfungsi di semua perangkat. System-app packaging saja tidak otomatis memberi `MODIFY_AUDIO_ROUTING` / `CAPTURE_AUDIO_OUTPUT`; izin tersebut memerlukan hak privileged/platform yang sesuai. Pada build ini, Android 13+ tetap menggunakan bridge AudioPolicy eksperimental yang sudah ada. Android 8–12 belum mempunyai backend virtual input universal.

## Tes wajib pada perangkat nyata

1. Build dan instal APK.
2. Android 13+: jalankan Shizuku melalui Wireless Debugging dengan UID shell 2000, berikan izin, lalu coba injector.
3. Periksa status dan log error.
4. Uji Discord dan VN satu per satu dengan voice test/rekaman.
5. Jangan menyatakan berhasil hanya dari status `AudioPolicy terdaftar`; suara hasil efek harus benar-benar terdengar di sisi penerima.

## Build

Workflow GitHub Actions yang ada membangun `assembleDebug` menggunakan JDK 17, Gradle 8.7, NDK 26.1.10909125 dan CMake 3.22.1. Build fisik belum dijalankan atau diverifikasi pada Galaxy A51 dalam paket ini.
