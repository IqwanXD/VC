package me.voicechanger;

import android.os.Build;

/**
 * Capability selector for the single-APK multi-Android design.
 * This class deliberately distinguishes DSP compatibility from virtual-input support.
 * A normal APK cannot register a system microphone on Android 8-12.
 */
public final class VirtualMicManager {
    public enum Method {
        SHIZUKU_AUDIO_POLICY,
        LEGACY_DSP_ONLY,
        UNSUPPORTED
    }

    public static final class Capability {
        public final Method method;
        public final String title;
        public final String detail;
        public final boolean virtualInputPossible;

        Capability(Method method, String title, String detail, boolean possible) {
            this.method = method;
            this.title = title;
            this.detail = detail;
            this.virtualInputPossible = possible;
        }
    }

    private VirtualMicManager() {}

    public static Capability detect() {
        if (Build.VERSION.SDK_INT >= 33) {
            return new Capability(Method.SHIZUKU_AUDIO_POLICY,
                    "Method A — Shizuku / AudioPolicy",
                    "Android 13+. Memerlukan Shizuku UID shell (2000) dan izin khusus. Backend masih eksperimental; keberhasilan registrasi belum membuktikan Discord/VN menerima input.",
                    true);
        }
        if (Build.VERSION.SDK_INT >= 26) {
            return new Capability(Method.LEGACY_DSP_ONLY,
                    "Method B — Compatibility Audio",
                    "Android 8–12. Audio Engine dan efek suara dapat berjalan, tetapi APK biasa belum memiliki backend universal untuk mendaftarkan virtual microphone ke aplikasi lain.",
                    false);
        }
        if (Build.VERSION.SDK_INT >= 21) {
            return new Capability(Method.LEGACY_DSP_ONLY,
                    "Method B — Legacy Audio",
                    "Android 5–7. Pemrosesan audio bergantung pada dukungan perangkat; virtual microphone sistem tidak tersedia melalui jalur APK biasa.",
                    false);
        }
        return new Capability(Method.UNSUPPORTED,
                "Tidak didukung",
                "Versi Android ini berada di bawah minSdk 21.", false);
    }

    public static boolean isShizukuMethodSelected() {
        return Build.VERSION.SDK_INT >= 33;
    }

    public static boolean canAttemptVirtualInput() {
        return detect().virtualInputPossible;
    }

    /** Shizuku permission is necessary but does not prove that AudioPolicy injection works. */
    public static boolean isShellShizuku(int uid, boolean binderReady, boolean permissionGranted) {
        return Build.VERSION.SDK_INT >= 33 && binderReady && uid == 2000 && permissionGranted;
    }
}
