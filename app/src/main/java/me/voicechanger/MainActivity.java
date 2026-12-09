package me.voicechanger;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {

    private static final int REQ_PERMISSIONS = 1001;
    private static final int REQ_SHIZUKU = 1002;

    private Switch switchMaster;
    private Switch switchShizuku;
    private Switch switchNoise;
    private Switch switchMonitor;
    private TextView tvStatus;

    private final Handler statusHandler = new Handler(Looper.getMainLooper());

    private final Shizuku.OnRequestPermissionResultListener shizukuPermissionListener =
            (requestCode, grantResult) -> {
                if (requestCode == REQ_SHIZUKU) {
                    boolean granted = (grantResult == PackageManager.PERMISSION_GRANTED);
                    VoiceService.useShizukuVirtualMic = granted;
                    if (switchShizuku != null) {
                        switchShizuku.setChecked(granted);
                    }
                    Toast.makeText(this,
                            granted ? "Izin Shizuku diberikan; injector belum aktif" : "Izin Shizuku ditolak",
                            Toast.LENGTH_SHORT).show();
                }
            };

    private final Runnable statusTicker = new Runnable() {
        @Override
        public void run() {
            updateStatusBanner();
            statusHandler.postDelayed(this, 800);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        try {
            Shizuku.addRequestPermissionResultListener(shizukuPermissionListener);
        } catch (Throwable ignored) {}

        requestRuntimePermissions();
        buildProgrammaticUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (switchMaster != null) {
            switchMaster.setChecked(VoiceService.isServiceRunning);
        }
        statusHandler.post(statusTicker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        statusHandler.removeCallbacks(statusTicker);
    }

    @Override
    protected void onDestroy() {
        try {
            Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener);
        } catch (Throwable ignored) {}
        super.onDestroy();
    }

    private void buildProgrammaticUi() {
        ScrollView scrollView = new ScrollView(this);
        scrollView.setBackgroundColor(Color.parseColor("#0F172A"));
        scrollView.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, dp(32));
        scrollView.addView(root);

        // Header
        TextView tvTitle = new TextView(this);
        tvTitle.setText("Voice Changer & Vocoder");
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(tvTitle);

        TextView tvSub = new TextView(this);
        tvSub.setText("Oboe DSP • Android 13+ • Experimental Virtual Input");
        tvSub.setTextColor(Color.parseColor("#94A3B8"));
        tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvSub.setPadding(0, dp(2), 0, dp(14));
        root.addView(tvSub);

        // Status Banner Card
        LinearLayout statusCard = createCard("#1E293B", "#334155");
        tvStatus = new TextView(this);
        tvStatus.setTextColor(Color.parseColor("#38BDF8"));
        tvStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvStatus.setLineSpacing(dp(3), 1.0f);
        statusCard.addView(tvStatus);
        root.addView(statusCard);

        // Card 1: Kontrol Layanan & Routing
        LinearLayout cardService = createCard("#1E293B", "#334155");
        addSectionTitle(cardService, "KONTROL UTAMA & ROUTING");

        switchMaster = addSwitchRow(cardService,
                "Aktifkan Voice Changer",
                "Menjalankan Foreground Service pemroses suara",
                VoiceService.isServiceRunning,
                (btn, isChecked) -> toggleVoiceService(isChecked));

        switchShizuku = addSwitchRow(cardService,
                "Eksperimen Virtual Mic (Shizuku)",
                "Android 13+ • proses shell UID 2000 • belum dijamin untuk semua aplikasi",
                VoiceService.useShizukuVirtualMic,
                (btn, isChecked) -> handleShizukuSwitch(isChecked));

        switchMonitor = addSwitchRow(cardService,
                "Monitor Suara di Headset",
                "Dengarkan hasil efek suara secara langsung",
                VoiceService.enableMonitorHeadset,
                (btn, isChecked) -> VoiceService.enableMonitorHeadset = isChecked);

        root.addView(cardService);

        LinearLayout cardCompatibility = createCard("#172554", "#1D4ED8");
        addSectionTitle(cardCompatibility, "UJI VIRTUAL INPUT — ANDROID 13+");
        TextView compatibilityText = new TextView(this);
        compatibilityText.setText("1. Aktifkan Shizuku melalui Wireless Debugging.\n"
                + "2. Berikan izin Shizuku kepada VC. Pastikan Shizuku berjalan sebagai UID shell (2000), bukan root.\n"
                + "3. Aktifkan Voice Changer, lalu aktifkan Eksperimen Virtual Mic.\n"
                + "4. Coba rekam dari aplikasi lain seperti Discord atau VN.\n\n"
                + "Status AudioPolicy terdaftar hanya berarti injector berhasil membuat jalur audio. Itu belum membuktikan Discord/VN benar-benar menerima suara efek. Hasil bergantung pada firmware Samsung dan preset capture aplikasi tujuan.");
        compatibilityText.setTextColor(Color.parseColor("#CBD5E1"));
        compatibilityText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        compatibilityText.setLineSpacing(dp(3), 1.0f);
        cardCompatibility.addView(compatibilityText);
        root.addView(cardCompatibility);

        // Card 2: Parameter Vocoder & Pitch
        LinearLayout cardDsp = createCard("#1E293B", "#334155");
        addSectionTitle(cardDsp, "EFEK SUARA & VOCODER");

        // Pitch: 0..150 -> 0.50x .. 2.00x (default 50 -> 1.00x)
        addSliderRow(cardDsp, "Pitch (Nada Suara)", 150,
                Math.round((VoiceService.pitchFactor - 0.5f) * 100f),
                progress -> String.format("%.2fx", 0.5f + (progress / 100f)),
                progress -> VoiceService.pitchFactor = 0.5f + (progress / 100f));

        // Composer / Vocoder Mix: 0..100 -> 0% .. 100%
        addSliderRow(cardDsp, "Composer / Vocoder Mix", 100,
                Math.round(VoiceService.composerMix * 100f),
                progress -> progress + "%",
                progress -> VoiceService.composerMix = progress / 100f);

        // Speed / LFO Formant Modulation: 0..150 -> 0.50x .. 2.00x (default 50 -> 1.00x)
        addSliderRow(cardDsp, "Speed (Modulasi & Formant)", 150,
                Math.round((VoiceService.speedRate - 0.5f) * 100f),
                progress -> String.format("%.2fx", 0.5f + (progress / 100f)),
                progress -> VoiceService.speedRate = 0.5f + (progress / 100f));

        root.addView(cardDsp);

        // Card 3: Penghilang Noise
        LinearLayout cardNoise = createCard("#1E293B", "#334155");
        addSectionTitle(cardNoise, "PENGHILANG NOISE");

        switchNoise = addSwitchRow(cardNoise,
                "Noise Suppressor + Gate",
                "Meredam desis kipas & suara latar saat diam",
                VoiceService.enableNoiseReduction,
                (btn, isChecked) -> VoiceService.enableNoiseReduction = isChecked);

        // Noise Gate Threshold: 0..3000 RMS
        addSliderRow(cardNoise, "Sensitivitas Noise Gate", 3000,
                Math.round(VoiceService.noiseThreshold),
                progress -> progress + " RMS",
                progress -> VoiceService.noiseThreshold = (float) progress);

        root.addView(cardNoise);

        setContentView(scrollView);
        updateStatusBanner();
    }

    private void toggleVoiceService(boolean enable) {
        if (enable && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            switchMaster.setChecked(false);
            requestRuntimePermissions();
            Toast.makeText(this, "Izin mikrofon wajib diaktifkan", Toast.LENGTH_SHORT).show();
            return;
        }

        Intent intent = new Intent(this, VoiceService.class);
        if (enable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
        } else {
            stopService(intent);
        }
    }

    private void handleShizukuSwitch(boolean enable) {
        if (!enable) {
            VoiceService.useShizukuVirtualMic = false;
            return;
        }
        try {
            if (Build.VERSION.SDK_INT < 33) {
                switchShizuku.setChecked(false);
                Toast.makeText(this, "Virtual input eksperimental memerlukan Android 13+", Toast.LENGTH_LONG).show();
                return;
            }
            if (!Shizuku.pingBinder()) {
                switchShizuku.setChecked(false);
                Toast.makeText(this, "Layanan Shizuku belum berjalan! Aktifkan Wireless Debugging.", Toast.LENGTH_LONG).show();
                return;
            }
            if (Shizuku.getUid() != 2000) {
                switchShizuku.setChecked(false);
                Toast.makeText(this, "Mode non-root memerlukan Shizuku UID shell (2000).", Toast.LENGTH_LONG).show();
                return;
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                VoiceService.useShizukuVirtualMic = true;
            } else {
                Shizuku.requestPermission(REQ_SHIZUKU);
            }
        } catch (Throwable t) {
            switchShizuku.setChecked(false);
            Toast.makeText(this, "Shizuku error: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void updateStatusBanner() {
        if (tvStatus == null) return;
        boolean shizukuAlive = false;
        try {
            shizukuAlive = Shizuku.pingBinder();
        } catch (Throwable ignored) {}

        String shizukuInfo = shizukuAlive ? "Terhubung" : "Tidak Aktif";
        if (shizukuAlive) {
            try {
                shizukuInfo += " (UID " + Shizuku.getUid() + ")";
            } catch (Throwable ignored) {}
        }
        String statusText =
                "• Android       : " + Build.VERSION.RELEASE + " / API " + Build.VERSION.SDK_INT + "\n" +
                "• Status Engine : " + (VoiceService.isServiceRunning ? "AKTIF" : "MATI") + "\n" +
                "• Input Mic     : " + VoiceService.activeInputName + "\n" +
                "• Shizuku       : " + shizukuInfo + "\n" +
                "• Virtual Input : " + VoiceService.routingStatus;
        tvStatus.setText(statusText);
    }

    private void requestRuntimePermissions() {
        List<String> perms = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.RECORD_AUDIO);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!perms.isEmpty()) {
            requestPermissions(perms.toArray(new String[0]), REQ_PERMISSIONS);
        }
    }

    private LinearLayout createCard(String bgHex, String strokeHex) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(bgHex));
        gd.setCornerRadius(dp(14));
        gd.setStroke(dp(1), Color.parseColor(strokeHex));
        card.setBackground(gd);

        int p = dp(14);
        card.setPadding(p, p, p, p);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        card.setLayoutParams(lp);
        return card;
    }

    private void addSectionTitle(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#94A3B8"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, 0, 0, dp(8));
        parent.addView(tv);
    }

    private Switch addSwitchRow(LinearLayout parent, String title, String desc,
                                boolean checked, CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f));

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        textCol.addView(tvTitle);

        TextView tvDesc = new TextView(this);
        tvDesc.setText(desc);
        tvDesc.setTextColor(Color.parseColor("#94A3B8"));
        tvDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        textCol.addView(tvDesc);

        Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener(listener);

        row.addView(textCol);
        row.addView(sw);
        parent.addView(row);
        return sw;
    }

    private interface LabelFormatter {
        String format(int progress);
    }

    private interface ProgressCallback {
        void onChanged(int progress);
    }

    private void addSliderRow(LinearLayout parent, String label, int max, int initial,
                              LabelFormatter formatter, ProgressCallback callback) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setPadding(0, dp(10), 0, dp(4));

        TextView tvLabel = new TextView(this);
        tvLabel.setText(label);
        tvLabel.setTextColor(Color.WHITE);
        tvLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvLabel.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f));

        TextView tvVal = new TextView(this);
        tvVal.setText(formatter.format(initial));
        tvVal.setTextColor(Color.parseColor("#38BDF8"));
        tvVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvVal.setTypeface(Typeface.DEFAULT_BOLD);

        header.addView(tvLabel);
        header.addView(tvVal);
        parent.addView(header);

        SeekBar seekBar = new SeekBar(this);
        seekBar.setMax(max);
        seekBar.setProgress(initial);
        seekBar.setPadding(0, dp(4), 0, dp(8));
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                tvVal.setText(formatter.format(progress));
                callback.onChanged(progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {}

            @Override
            public void onStopTrackingTouch(SeekBar sb) {}
        });
        parent.addView(seekBar);
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }
}
