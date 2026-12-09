package me.voicechanger;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;

/** Opens the closest available system page for Wireless Debugging setup. */
public final class WirelessDebuggingHelper {
    private WirelessDebuggingHelper() {}

    public static boolean open(Activity activity) {
        if (Build.VERSION.SDK_INT < 30) return false;
        try {
            activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
            return true;
        } catch (Throwable ignored) {
            try {
                activity.startActivity(new Intent(Settings.ACTION_SETTINGS));
                return true;
            } catch (Throwable ignoredAgain) {
                return false;
            }
        }
    }

    public static String getInstructions() {
        return "1. Buka Developer options dan aktifkan Wireless debugging.\\n"
                + "2. Pasangkan Shizuku menggunakan Pairing code.\\n"
                + "3. Jalankan Shizuku dan pastikan berjalan sebagai UID shell (2000).\\n"
                + "4. Kembali ke VC, berikan izin Shizuku, lalu coba Virtual Mic.\\n\\n"
                + "Tidak perlu root atau kabel USB. Menu Wireless debugging dan proses pairing tetap dilakukan oleh pengguna di pengaturan Android.";
    }
}
