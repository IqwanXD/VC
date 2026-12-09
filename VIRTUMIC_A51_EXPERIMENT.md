# VC — Eksperimen Virtual Microphone untuk Samsung Galaxy A51 (Android 13)

## Status teknis

Build ini mengembalikan jalur eksperimen AudioPolicy yang berjalan di proses `app_process` milik Shizuku (UID shell 2000), bukan mengklaim bahwa aplikasi biasa dapat membuat mikrofon virtual. Target pengujian: Samsung Galaxy A51 dengan Android 13 / API 33 atau lebih baru.

Proyek upstream [VirtuMic](https://github.com/IndiTheo/VirtuMic) mendokumentasikan kebutuhan Android 13+, `MODIFY_AUDIO_ROUTING` dan `CAPTURE_AUDIO_OUTPUT`, serta mode ADB shell tanpa root. Dokumentasi upstream juga menyatakan integrasi Shizuku belum tersedia (planned), sehingga VC memakai bridge shell eksperimental sendiri untuk pengujian. VirtuMic Core berlisensi MIT, tetapi repositori saat ini menggunakan struktur build Bazel dan belum menyediakan artefak Gradle/Maven siap pakai untuk ditambahkan sebagai dependency biasa. Jangan menganggap source bridge ini sebagai bundling resmi VirtuMic.

## Persiapan perangkat

1. Pastikan Android 13 (API 33+) dan Shizuku terpasang.
2. Buka Developer options, aktifkan Wireless debugging, lalu pasangkan dan jalankan Shizuku. Tidak perlu kabel USB setelah pairing melalui Wi-Fi.
3. Buka VC, berikan izin mikrofon dan izin Shizuku. Untuk mode non-root, Shizuku harus berjalan dengan UID `2000` (`shell`).
4. Aktifkan Voice Changer terlebih dahulu.
5. Aktifkan `Eksperimen Virtual Mic (Shizuku)`.
6. Coba rekam dari aplikasi lain, satu per satu: Discord (voice input) dan VN (rekaman suara).

## Cara membaca status

- `AudioPolicy terdaftar` berarti proses shell berhasil mendaftarkan policy dan membuat jalur injeksi.
- Status itu **bukan** bukti bahwa Discord atau VN menerima audio virtual. Aplikasi dapat memilih capture preset yang berbeda; firmware Samsung juga dapat membatasi routing.
- Jika gagal, simpan pesan error yang muncul pada `Virtual Input`. Jangan menganggap monitor headset sebagai bukti virtual mic.

## Batasan eksperimen

- Belum ada jaminan bahwa seluruh aplikasi VoIP atau perekam akan memakai virtual input ini.
- Kode menggunakan API audio internal melalui reflection. API tersebut bukan API publik stabil dan dapat berubah antar firmware/patch.
- Penghindaran hidden-API berbasis manipulasi memori ART dihapus karena berisiko crash. Jika firmware menolak reflection, bridge akan gagal dan harus ditangani berdasarkan log nyata.
- Jangan menjalankan injector bersamaan dengan aplikasi lain yang memodifikasi AudioPolicy. Tutup VC untuk melepaskan policy.

## Referensi

- [VirtuMic repository](https://github.com/IndiTheo/VirtuMic)
- [VirtuMic Core README](https://github.com/IndiTheo/VirtuMic/blob/main/virtumic-core/README.md)
- [Android AudioPolicy source](https://android.googlesource.com/platform/frameworks/base/+/HEAD/media/java/android/media/audiopolicy/AudioPolicy.java)

## Build

GitHub Actions workflow `Build VChanger APK` builds `assembleDebug` with JDK 17, Gradle 8.7, Android NDK 26.1.10909125 and CMake 3.22.1.
