package me.voicechanger;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

public class VoiceService extends Service {

    private static final String CHANNEL_ID = "me_voicechanger_dsp_channel";
    private static final int NOTIF_ID = 101;

    // Parameter kontrol real-time
    public static volatile boolean isServiceRunning = false;
    public static volatile boolean useShizukuVirtualMic = false;
    public static volatile boolean enableNoiseReduction = true;
    public static volatile boolean enableMonitorHeadset = false;

    public static volatile float pitchFactor = 1.0f;      // 0.5x - 2.0x
    public static volatile float composerMix = 0.35f;     // 0.0 - 1.0
    public static volatile float speedRate = 1.0f;        // 0.5x - 2.0x
    public static volatile float noiseThreshold = 450.0f; // 0 - 3000 RMS

    // Status tampilan UI
    public static volatile String activeInputName = "Tidak Aktif";
    public static volatile String routingStatus = "Standby";

    private VoiceEngine voiceEngine;

    @Override
    public void onCreate() {
        super.onCreate();
        voiceEngine = new VoiceEngine(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startAsForeground();
        if (!isServiceRunning) {
            isServiceRunning = true;
            voiceEngine.start();
        }
        return START_STICKY;
    }

    private void startAsForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Voice Changer DSP",
                    NotificationManager.IMPORTANCE_LOW
            );
            nm.createNotificationChannel(channel);
        }

        Intent openAppIntent = new Intent(this, MainActivity.class);
        int pendingFlags = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                : PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent pi = PendingIntent.getActivity(this, 0, openAppIntent, pendingFlags);

        Notification.Builder builder = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        Notification notification = builder
                .setContentTitle("Voice Vocoder Aktif")
                .setContentText("Memproses mikrofon secara real-time...")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(NOTIF_ID, notification);
        }
    }

    @Override
    public void onDestroy() {
        isServiceRunning = false;
        if (voiceEngine != null) {
            voiceEngine.stop();
        }
        activeInputName = "Tidak Aktif";
        routingStatus = "Standby";
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
