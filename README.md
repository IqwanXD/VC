# VC — Voice Changer (A51 Android 13 experimental)

Aplikasi Android voice changer dengan DSP native dan percobaan virtual audio input menggunakan proses shell Shizuku. Tidak memerlukan root; Shizuku harus berjalan melalui Wireless Debugging sebagai UID shell 2000.

## Fitur
- Pemrosesan suara native / Oboe.
- Pitch, vocoder mix, modulasi, dan noise gate.
- Monitor audio lokal.
- Eksperimen AudioPolicy virtual input Android 13+ melalui proses `app_process` Shizuku.

## Peringatan
Virtual input masih eksperimental. `AudioPolicy terdaftar` tidak membuktikan Discord/VN menerima suara hasil efek. Pengujian langsung pada Samsung Galaxy A51 Android 13 tetap diperlukan. API audio internal bukan API publik stabil. Lihat [VIRTUMIC_A51_EXPERIMENT.md](VIRTUMIC_A51_EXPERIMENT.md).

## Referensi eksternal
[ VirtuMic ](https://github.com/IndiTheo/VirtuMic) mendokumentasikan jalur virtual microphone Android 13+ melalui ADB shell. Shizuku mode upstream masih planned, jadi proyek ini menggunakan bridge shell eksperimental sendiri; bukan mengklaim menyematkan VirtuMic Core sebagai dependency Gradle.

## Build APK
Buka repository di Android Studio atau jalankan workflow GitHub Actions `Build VChanger APK`.
