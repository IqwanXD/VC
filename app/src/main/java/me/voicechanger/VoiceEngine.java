package me.voicechanger;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.NoiseSuppressor;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import rikka.shizuku.Shizuku;

public class VoiceEngine {

    private static final int SAMPLE_RATE = 48000;
    private static final int FRAME_SAMPLES = 960; // 20 ms pada 48 kHz (standar WebRTC DC & WA)
    private static final int RING_SIZE = 4096;
    private static final int RING_MASK = RING_SIZE - 1;

    private static final int PKT_CONFIG = 1;
    private static final int PKT_PCM = 2;

    private final Context context;
    private final AudioManager audioManager;
    private volatile boolean running = false;
    private Thread audioThread;

    private AudioRecord recorder;
    private NoiseSuppressor noiseSuppressor;
    private AudioTrack monitorTrack;
    private int bufferSize;

    // Proses Shizuku Injector (UID 2000 Shell)
    private java.lang.Process injectorProcess;
    private DataOutputStream injectorOut;
    private Thread shellMonitorThread;
    private volatile boolean virtualMicActive = false;
    private volatile boolean shellMicMode = false;

    private final long dspHandle = NativeDsp.create();

    private static boolean hiddenApiBypassed = false;

    private static class Helper1 {
        static Object dummyGet() { return null; }
        @SuppressWarnings("unused")
        void dummySet(String[] args) {}
    }

    private static class Helper2 {
        static void m1() {}
        static void m2() {}
    }

    private static boolean isValidNativePtr(long ptr) {
        return ptr > 0x10000L && ptr < 0x0001000000000000L && (ptr & 3L) == 0L;
    }

    @SuppressLint({"PrivateApi", "DiscouragedPrivateApi"})
    private static void bypassHiddenApi() {
        if (hiddenApiBypassed || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return;
        }
        try {
            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            Field theUnsafeField = unsafeClass.getDeclaredField("theUnsafe");
            theUnsafeField.setAccessible(true);
            Object unsafe = theUnsafeField.get(null);

            Method getIntAddr = unsafeClass.getMethod("getInt", long.class);
            Method getLongObj = unsafeClass.getMethod("getLong", Object.class, long.class);
            Method putLongObj = unsafeClass.getMethod("putLong", Object.class, long.class, long.class);

            Method m1 = Helper2.class.getDeclaredMethod("m1");
            Method m2 = Helper2.class.getDeclaredMethod("m2");
            Method mGet = Helper1.class.getDeclaredMethod("dummyGet");
            Method mSet = Helper1.class.getDeclaredMethod("dummySet", String[].class);

            long artMethodOffset = -1;
            long ptrH2 = 0;
            long stride = 0;

            for (long offA = 8; offA <= 64; offA += 4) {
                long v1 = (Long) getLongObj.invoke(unsafe, m1, offA);
                long v2 = (Long) getLongObj.invoke(unsafe, m2, offA);
                long diff = Math.abs(v2 - v1);
                if (isValidNativePtr(v1) && isValidNativePtr(v2) && diff >= 16 && diff <= 128 && (diff & 3L) == 0L) {
                    artMethodOffset = offA;
                    ptrH2 = Math.min(v1, v2);
                    stride = diff;
                    break;
                }
            }
            if (artMethodOffset == -1) return;

            long ptrH1 = (Long) getLongObj.invoke(unsafe, mGet, artMethodOffset);
            long methodsOffset = -1;
            long headerPad = 8;

            for (long offC = 8; offC <= 256; offC += 4) {
                long base1 = (Long) getLongObj.invoke(unsafe, Helper1.class, offC);
                long base2 = (Long) getLongObj.invoke(unsafe, Helper2.class, offC);
                if (isValidNativePtr(base1) && isValidNativePtr(base2)) {
                    long delta1 = ptrH1 - base1;
                    long delta2 = ptrH2 - base2;
                    if (delta1 >= 4 && delta1 <= 512 && delta2 >= 4 && delta2 <= 512
                            && (delta1 % stride) == (delta2 % stride)) {
                        methodsOffset = offC;
                        headerPad = delta1 % stride;
                        break;
                    }
                }
            }
            if (methodsOffset == -1) return;

            Class<?> vmRuntimeClass = Class.forName("dalvik.system.VMRuntime");
            long vmMethodsPtr = (Long) getLongObj.invoke(unsafe, vmRuntimeClass, methodsOffset);
            if (!isValidNativePtr(vmMethodsPtr)) return;

            int vmMethodCount = (Integer) getIntAddr.invoke(unsafe, vmMethodsPtr);
            long origM1 = (Long) getLongObj.invoke(unsafe, m1, artMethodOffset);
            long getRuntimeArt = 0;
            long setExemptionsArt = 0;

            try {
                for (int i = 0; i < vmMethodCount; i++) {
                    long candidate = vmMethodsPtr + headerPad + (i * stride);
                    putLongObj.invoke(unsafe, m1, artMethodOffset, candidate);
                    String name = m1.getName();
                    int paramCount = m1.getParameterTypes().length;
                    if ("getRuntime".equals(name) && paramCount == 0) {
                        getRuntimeArt = candidate;
                    } else if ("setHiddenApiExemptions".equals(name) && paramCount == 1) {
                        setExemptionsArt = candidate;
                    }
                }
            } finally {
                putLongObj.invoke(unsafe, m1, artMethodOffset, origM1);
            }

            if (getRuntimeArt != 0 && setExemptionsArt != 0) {
                long origGet = (Long) getLongObj.invoke(unsafe, mGet, artMethodOffset);
                long origSet = (Long) getLongObj.invoke(unsafe, mSet, artMethodOffset);
                try {
                    putLongObj.invoke(unsafe, mGet, artMethodOffset, getRuntimeArt);
                    Object vmRuntime = mGet.invoke(null);

                    putLongObj.invoke(unsafe, mSet, artMethodOffset, setExemptionsArt);
                    mSet.invoke(vmRuntime, (Object) new String[]{"L"});
                    hiddenApiBypassed = true;
                } finally {
                    putLongObj.invoke(unsafe, mGet, artMethodOffset, origGet);
                    putLongObj.invoke(unsafe, mSet, artMethodOffset, origSet);
                }
            }
        } catch (Throwable ignored) {}
    }

    private final AudioDeviceCallback deviceCallback = new AudioDeviceCallback() {
        @Override
        public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
            selectBestInputDevice(audioManager, recorder, true, !virtualMicActive);
        }

        @Override
        public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
            selectBestInputDevice(audioManager, recorder, true, !virtualMicActive);
        }
    };

    public VoiceEngine(Context context) {
        this.context = context.getApplicationContext();
        this.audioManager = (AudioManager) this.context.getSystemService(Context.AUDIO_SERVICE);
    }

    public void start() {
        if (running) return;
        running = true;
        audioManager.registerAudioDeviceCallback(deviceCallback, new Handler(Looper.getMainLooper()));
        audioThread = new Thread(this::runAudioPipeline, "PureVoiceDspThread");
        audioThread.start();
    }

    public void stop() {
        running = false;
        audioManager.unregisterAudioDeviceCallback(deviceCallback);
        if (audioThread != null) {
            try {
                audioThread.join(600);
            } catch (InterruptedException ignored) {}
        }
        releaseAll();
        NativeDsp.destroy(dspHandle);
    }

    @SuppressLint("MissingPermission")
    private void ensureLocalRecorderStarted() {
        if (recorder != null) return;
        recorder = new AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize * 2
        );
        selectBestInputDevice(audioManager, recorder, true, !virtualMicActive);
        if (NoiseSuppressor.isAvailable()) {
            noiseSuppressor = NoiseSuppressor.create(recorder.getAudioSessionId());
        }
        recorder.startRecording();
    }

    private void releaseLocalRecorder() {
        if (noiseSuppressor != null) {
            try {
                noiseSuppressor.release();
            } catch (Throwable ignored) {}
            noiseSuppressor = null;
        }
        if (recorder != null) {
            try {
                recorder.stop();
                recorder.release();
            } catch (Throwable ignored) {}
            recorder = null;
        }
    }

    private void runAudioPipeline() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);

        int minInBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int minOutBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        bufferSize = Math.max(Math.max(minInBuf, minOutBuf), FRAME_SAMPLES * 4);

        monitorTrack = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        monitorTrack.play();

        short[] pcmBuffer = new short[FRAME_SAMPLES];
        byte[] byteBuffer = new byte[FRAME_SAMPLES * 2];

        while (running) {
            syncVirtualMicState(VoiceService.useShizukuVirtualMic);

            // Mode 1: Mikrofon & DSP berjalan langsung di proses Shizuku (UID 2000)
            if (virtualMicActive && shellMicMode) {
                sendConfigToInjector();
                try {
                    Thread.sleep(25);
                } catch (InterruptedException ignored) {}
                continue;
            }

            // Mode 2: Mikrofon lokal aplikasi (Monitor Lokal / fallback pipe)
            ensureLocalRecorderStarted();

            if (noiseSuppressor != null) {
                boolean wantNs = VoiceService.enableNoiseReduction;
                if (noiseSuppressor.getEnabled() != wantNs) {
                    noiseSuppressor.setEnabled(wantNs);
                }
            }

            int read = recorder.read(pcmBuffer, 0, pcmBuffer.length);
            if (read > 0) {
                NativeDsp.process(
                        dspHandle,
                        pcmBuffer,
                        read,
                        VoiceService.pitchFactor,
                        VoiceService.composerMix,
                        VoiceService.speedRate,
                        VoiceService.enableNoiseReduction,
                        VoiceService.noiseThreshold
                );

                if (virtualMicActive && !shellMicMode && injectorOut != null) {
                    try {
                        for (int i = 0; i < read; i++) {
                            byteBuffer[i * 2] = (byte) (pcmBuffer[i] & 0xFF);
                            byteBuffer[i * 2 + 1] = (byte) ((pcmBuffer[i] >> 8) & 0xFF);
                        }
                        synchronized (injectorOut) {
                            injectorOut.writeByte(PKT_PCM);
                            injectorOut.writeShort(read * 2);
                            injectorOut.write(byteBuffer, 0, read * 2);
                            injectorOut.flush();
                        }
                    } catch (Throwable t) {
                        teardownShizukuVirtualMic();
                        VoiceService.useShizukuVirtualMic = false;
                        VoiceService.routingStatus = "Stream injector terputus";
                    }
                }

                if (VoiceService.enableMonitorHeadset && monitorTrack != null) {
                    monitorTrack.write(pcmBuffer, 0, read, AudioTrack.WRITE_NON_BLOCKING);
                }
            }
        }
    }

    private void sendConfigToInjector() {
        DataOutputStream out = injectorOut;
        if (out == null) return;
        try {
            synchronized (out) {
                out.writeByte(PKT_CONFIG);
                out.writeFloat(VoiceService.pitchFactor);
                out.writeFloat(VoiceService.composerMix);
                out.writeFloat(VoiceService.speedRate);
                out.writeBoolean(VoiceService.enableNoiseReduction);
                out.writeFloat(VoiceService.noiseThreshold);
                out.writeBoolean(VoiceService.enableMonitorHeadset);
                out.flush();
            }
        } catch (Throwable t) {
            teardownShizukuVirtualMic();
            VoiceService.useShizukuVirtualMic = false;
            VoiceService.routingStatus = "Koneksi injector terputus";
        }
    }

    private static AudioDeviceInfo selectBestInputDevice(
            AudioManager am, AudioRecord rec, boolean updateUiName, boolean manageCommRouting) {
        if (am == null) return null;
        AudioDeviceInfo[] inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS);

        AudioDeviceInfo wiredOrUsb = null;
        AudioDeviceInfo bluetooth = null;
        AudioDeviceInfo builtin = null;

        for (AudioDeviceInfo dev : inputs) {
            int type = dev.getType();
            if (type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_WIRED_HEADSET) {
                wiredOrUsb = dev;
            } else if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                    || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET)) {
                bluetooth = dev;
            } else if (type == AudioDeviceInfo.TYPE_BUILTIN_MIC) {
                builtin = dev;
            }
        }

        AudioDeviceInfo chosen = (wiredOrUsb != null) ? wiredOrUsb
                : (bluetooth != null) ? bluetooth : builtin;

        if (chosen != null) {
            if (chosen == bluetooth) {
                if (manageCommRouting) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        am.setCommunicationDevice(chosen);
                    } else {
                        am.startBluetoothSco();
                        am.setBluetoothScoOn(true);
                    }
                }
                if (updateUiName) VoiceService.activeInputName = "Headset Bluetooth";
            } else {
                if (manageCommRouting) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        am.clearCommunicationDevice();
                    } else if (am.isBluetoothScoOn()) {
                        am.stopBluetoothSco();
                        am.setBluetoothScoOn(false);
                    }
                }
                if (updateUiName) {
                    VoiceService.activeInputName = (chosen == wiredOrUsb)
                            ? "Headset Kabel / USB-C"
                            : "Mikrofon Internal HP";
                }
            }

            if (rec != null) {
                rec.setPreferredDevice(chosen);
            }
        }
        return chosen;
    }

    // --- Shizuku Privileged Process Virtual Microphone Injection ---

    private void syncVirtualMicState(boolean shouldBeActive) {
        if (shouldBeActive && !virtualMicActive) {
            setupShizukuVirtualMic();
        } else if (!shouldBeActive && virtualMicActive) {
            teardownShizukuVirtualMic();
        }
    }

    private void setupShizukuVirtualMic() {
        try {
            if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                VoiceService.useShizukuVirtualMic = false;
                VoiceService.routingStatus = "Izin Shizuku belum aktif";
                return;
            }

            VoiceService.routingStatus = "Menyiapkan Shizuku Virtual Mic...";

            // Lepas mikrofon lokal agar langsung diambil alih oleh proses Shizuku UID 2000
            releaseLocalRecorder();

            String apkPath = context.getPackageCodePath();
            int appUid = Process.myUid();
            String shellCmd = "CLASSPATH=\"" + apkPath + "\" /system/bin/app_process /system/bin "
                    + "--nice-name=voice_injector me.voicechanger.VoiceEngine " + appUid;

            Method newProcessMethod = Shizuku.class.getDeclaredMethod(
                    "newProcess", String[].class, String[].class, String.class);
            newProcessMethod.setAccessible(true);

            injectorProcess = (java.lang.Process) newProcessMethod.invoke(
                    null, new String[]{"/system/bin/sh", "-c", shellCmd}, null, null);

            InputStream rawStdout = injectorProcess.getInputStream();
            String firstLine = readLineAscii(rawStdout);

            if ("READY_SHELL_MIC".equals(firstLine) || "READY_PIPE_MIC".equals(firstLine)) {
                injectorOut = new DataOutputStream(new BufferedOutputStream(injectorProcess.getOutputStream()));
                shellMicMode = "READY_SHELL_MIC".equals(firstLine);
                virtualMicActive = true;
                sendConfigToInjector();

                if (shellMicMode) {
                    startShellMonitorReader(rawStdout);
                    VoiceService.routingStatus = "Injector aktif, mix terdaftar (belum terverifikasi di DC/WA)";
                } else {
                    VoiceService.routingStatus = "Injector aktif (pipe), mix terdaftar (belum terverifikasi di DC/WA)";
                }
            } else {
                String errDetail = (firstLine != null) ? firstLine : readAllStream(injectorProcess.getErrorStream());
                teardownShizukuVirtualMic();
                VoiceService.useShizukuVirtualMic = false;
                VoiceService.routingStatus = "Error Virtual Mic: " + errDetail;
            }
        } catch (Throwable t) {
            if (t instanceof InvocationTargetException && t.getCause() != null) {
                t = t.getCause();
            }
            teardownShizukuVirtualMic();
            VoiceService.useShizukuVirtualMic = false;
            VoiceService.routingStatus = "Error Virtual Mic: " + t.getClass().getSimpleName() + " (" + t.getMessage() + ")";
        }
    }

    private void startShellMonitorReader(InputStream rawStdout) {
        shellMonitorThread = new Thread(() -> {
            try {
                DataInputStream dis = new DataInputStream(new BufferedInputStream(rawStdout));
                byte[] buf = new byte[8192];
                while (virtualMicActive && running) {
                    int len = dis.readUnsignedShort();
                    if (len <= 0 || len > buf.length) break;
                    dis.readFully(buf, 0, len);
                    if (VoiceService.enableMonitorHeadset && monitorTrack != null) {
                        monitorTrack.write(buf, 0, len, AudioTrack.WRITE_NON_BLOCKING);
                    }
                }
            } catch (Throwable ignored) {}
        }, "ShellMonitorReader");
        shellMonitorThread.start();
    }

    private String readLineAscii(InputStream is) {
        try {
            StringBuilder sb = new StringBuilder();
            int b;
            while ((b = is.read()) != -1) {
                if (b == '\n') break;
                if (b != '\r') sb.append((char) b);
            }
            return sb.length() > 0 ? sb.toString() : null;
        } catch (Throwable e) {
            return null;
        }
    }

    private String readAllStream(InputStream is) {
        try {
            BufferedReader br = new BufferedReader(new InputStreamReader(is));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                if (sb.length() > 0) sb.append(" | ");
                sb.append(line);
            }
            return sb.length() > 0 ? sb.toString() : "Proses berhenti tanpa pesan";
        } catch (Throwable e) {
            return e.getMessage();
        }
    }

    private void teardownShizukuVirtualMic() {
        virtualMicActive = false;
        shellMicMode = false;
        if (injectorOut != null) {
            try {
                injectorOut.close();
            } catch (Throwable ignored) {}
            injectorOut = null;
        }
        if (injectorProcess != null) {
            try {
                injectorProcess.destroy();
            } catch (Throwable ignored) {}
            injectorProcess = null;
        }
        VoiceService.routingStatus = "Monitor Lokal (Virtual Mic Off)";
    }

    private void releaseAll() {
        teardownShizukuVirtualMic();
        releaseLocalRecorder();
        if (monitorTrack != null) {
            try {
                monitorTrack.stop();
                monitorTrack.release();
            } catch (Throwable ignored) {}
            monitorTrack = null;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.clearCommunicationDevice();
        } else if (audioManager.isBluetoothScoOn()) {
            audioManager.stopBluetoothSco();
            audioManager.setBluetoothScoOn(false);
        }
    }

    // --- DSP Engine (Dipakai bersama oleh Aplikasi & Proses Shizuku) ---

    private static class DspProcessor {
        private final float[] ringBuffer = new float[RING_SIZE];
        private int writePos = 0;
        private float phaseTap1 = 0f;
        private float phaseTap2 = RING_SIZE * 0.5f;
        private float gateGain = 1.0f;
        private float envFollower = 0f;
        private double carrierPhase = 0.0;
        private double lfoPhase = 0.0;

        void process(short[] pcm, int length, float pitch, float composer,
                     float speed, boolean noiseOn, float threshold) {
            double sumSq = 0.0;
            for (int i = 0; i < length; i++) {
                sumSq += (double) pcm[i] * pcm[i];
            }
            double rms = Math.sqrt(sumSq / length);
            float targetGate = (!noiseOn || rms >= threshold) ? 1.0f : 0.04f;

            boolean bypassPitch = Math.abs(pitch - 1.0f) < 0.005f;
            float phaseStep = 1.0f - pitch;
            float halfRing = RING_SIZE * 0.5f;

            for (int i = 0; i < length; i++) {
                gateGain += 0.025f * (targetGate - gateGain);
                float cleanSample = pcm[i] * gateGain;

                ringBuffer[writePos] = cleanSample;

                float pitchedSample;
                if (bypassPitch) {
                    pitchedSample = cleanSample;
                } else {
                    float readPos1 = (writePos - phaseTap1 + RING_SIZE) % RING_SIZE;
                    float readPos2 = (writePos - phaseTap2 + RING_SIZE) % RING_SIZE;

                    float s1 = readInterpolated(readPos1);
                    float s2 = readInterpolated(readPos2);

                    float weight1 = 1.0f - Math.abs((phaseTap1 - halfRing) / halfRing);
                    float weight2 = 1.0f - weight1;
                    pitchedSample = (s1 * weight1) + (s2 * weight2);

                    phaseTap1 = (phaseTap1 + phaseStep + RING_SIZE) % RING_SIZE;
                    phaseTap2 = (phaseTap2 + phaseStep + RING_SIZE) % RING_SIZE;
                }
                writePos = (writePos + 1) & RING_MASK;

                float absVal = Math.abs(pitchedSample);
                envFollower = (absVal > envFollower)
                        ? (0.15f * absVal + 0.85f * envFollower)
                        : (0.005f * absVal + 0.995f * envFollower);

                lfoPhase += (2.0 * Math.PI * (4.5 * speed)) / SAMPLE_RATE;
                if (lfoPhase > 2.0 * Math.PI) lfoPhase -= 2.0 * Math.PI;
                double vibrato = 1.0 + 0.06 * Math.sin(lfoPhase);

                double baseFreq = 115.0 * pitch * vibrato;
                carrierPhase += (2.0 * Math.PI * baseFreq) / SAMPLE_RATE;
                if (carrierPhase > 2.0 * Math.PI) carrierPhase -= 2.0 * Math.PI;

                double carrierWave = 0.6 * Math.sin(carrierPhase)
                        + 0.3 * Math.sin(2.0 * carrierPhase)
                        + 0.1 * Math.sin(3.0 * carrierPhase);

                float vocoderSample = (float) (carrierWave * envFollower * 1.45);
                float mixed = (pitchedSample * (1.0f - composer)) + (vocoderSample * composer);

                if (mixed > 32767f) mixed = 32767f;
                if (mixed < -32768f) mixed = -32768f;
                pcm[i] = (short) mixed;
            }
        }

        private float readInterpolated(float pos) {
            int idx0 = ((int) pos) & RING_MASK;
            int idx1 = (idx0 + 1) & RING_MASK;
            float frac = pos - (int) pos;
            return ringBuffer[idx0] * (1.0f - frac) + ringBuffer[idx1] * frac;
        }
    }

    // --- Entry Point Proses Shizuku (UID 2000 com.android.shell) ---

    private static volatile float sPitch = 1.0f;
    private static volatile float sComposer = 0.35f;
    private static volatile float sSpeed = 1.0f;
    private static volatile boolean sNoiseOn = true;
    private static volatile float sThreshold = 450f;
    private static volatile boolean sMonitorOn = false;
    private static volatile boolean sShellRunning = true;

    @SuppressLint({"PrivateApi", "DiscouragedPrivateApi", "MissingPermission"})
    public static void main(String[] args) {
        Object policy = null;
        AudioManager am = null;
        AudioTrack vTrack = null;
        AudioRecord shellRec = null;
        NoiseSuppressor shellNs = null;

        try {
            int appUid = (args != null && args.length > 0) ? Integer.parseInt(args[0]) : -1;

            Looper.prepareMainLooper();
            bypassHiddenApi();

            Class<?> atClass = Class.forName("android.app.ActivityThread");
            Object at = atClass.getMethod("systemMain").invoke(null);
            Context sysContext = (Context) atClass.getMethod("getSystemContext").invoke(at);

            Context shellContext = new ContextWrapper(sysContext) {
                @Override
                public String getOpPackageName() {
                    return "com.android.shell";
                }
            };

            am = (AudioManager) shellContext.getSystemService(Context.AUDIO_SERVICE);

            // 1. Daftarkan AudioPolicy Virtual Mic untuk semua preset input (termasuk DEFAULT untuk WA VN & DC)
            Class<?> ruleBuilderClass = Class.forName("android.media.audiopolicy.AudioMixingRule$Builder");
            Object ruleBuilder = ruleBuilderClass.getDeclaredConstructor().newInstance();

            Method addMixRule = ruleBuilderClass.getDeclaredMethod("addMixRule", int.class, Object.class);
            Method excludeMixRule = ruleBuilderClass.getDeclaredMethod("excludeMixRule", int.class, Object.class);

            int RULE_MATCH_ATTRIBUTE_CAPTURE_PRESET = 0x2;
            int RULE_MATCH_UID = 0x4;

            int[] capturePresets = new int[]{
                    MediaRecorder.AudioSource.DEFAULT,             // 0 (WA VN & Rekaman Standar)
                    MediaRecorder.AudioSource.MIC,                 // 1
                    MediaRecorder.AudioSource.CAMCORDER,           // 5
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,   // 6
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION, // 7 (Discord & Panggilan VoIP)
                    MediaRecorder.AudioSource.UNPROCESSED          // 9
            };
            for (int preset : capturePresets) {
                try {
                    addMixRule.invoke(ruleBuilder, RULE_MATCH_ATTRIBUTE_CAPTURE_PRESET,
                            createCaptureAttributesStatic(preset));
                } catch (Throwable ignored) {}
            }

            // Kecualikan UID shell (2000) & UID aplikasi agar pembacaan mikrofon fisik tidak ikut ter-loopback
            excludeMixRule.invoke(ruleBuilder, RULE_MATCH_UID, Process.myUid());
            if (appUid > 0 && appUid != Process.myUid()) {
                excludeMixRule.invoke(ruleBuilder, RULE_MATCH_UID, appUid);
            }

            Object mixingRule = ruleBuilderClass.getDeclaredMethod("build").invoke(ruleBuilder);

            Class<?> mixBuilderClass = Class.forName("android.media.audiopolicy.AudioMix$Builder");
            Constructor<?> mixCtor = mixBuilderClass.getDeclaredConstructor(mixingRule.getClass());
            Object mixBuilder = mixCtor.newInstance(mixingRule);

            AudioFormat mixFormat = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build();

            mixBuilderClass.getDeclaredMethod("setFormat", AudioFormat.class).invoke(mixBuilder, mixFormat);
            mixBuilderClass.getDeclaredMethod("setRouteFlags", int.class).invoke(mixBuilder, 0x2); // ROUTE_FLAG_LOOP_BACK
            Object audioMix = mixBuilderClass.getDeclaredMethod("build").invoke(mixBuilder);

            Class<?> policyBuilderClass = Class.forName("android.media.audiopolicy.AudioPolicy$Builder");
            Object policyBuilder = policyBuilderClass.getDeclaredConstructor(Context.class)
                    .newInstance(shellContext);
            policyBuilderClass.getDeclaredMethod("addMix", audioMix.getClass())
                    .invoke(policyBuilder, audioMix);
            policy = policyBuilderClass.getDeclaredMethod("build").invoke(policyBuilder);

            Method registerPolicy = AudioManager.class.getDeclaredMethod(
                    "registerAudioPolicy", policy.getClass());
            int res = (int) registerPolicy.invoke(am, policy);

            if (res != 0) {
                System.out.println("Gagal register AudioPolicy (kode " + res + ")");
                System.out.flush();
                System.exit(1);
                return;
            }

            Method createTrack = policy.getClass().getDeclaredMethod(
                    "createAudioTrackSource", audioMix.getClass());
            vTrack = (AudioTrack) createTrack.invoke(policy, audioMix);
            if (vTrack == null) {
                System.out.println("createAudioTrackSource null");
                System.out.flush();
                System.exit(1);
                return;
            }
            vTrack.play();

            // 2. Buka AudioRecord fisik langsung di UID 2000 (kebal background mic silencing saat DC/WA di depan)
            int minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int recBufSize = Math.max(minBuf, FRAME_SAMPLES * 4);
            int[] recSources = new int[]{
                    MediaRecorder.AudioSource.MIC,
                    MediaRecorder.AudioSource.VOICE_RECOGNITION
            };
            for (int src : recSources) {
                try {
                    AudioRecord candidate = new AudioRecord(
                            src,
                            SAMPLE_RATE,
                            AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                            recBufSize
                    );
                    if (candidate.getState() == AudioRecord.STATE_INITIALIZED) {
                        selectBestInputDevice(am, candidate, false, false);
                        if (NoiseSuppressor.isAvailable()) {
                            shellNs = NoiseSuppressor.create(candidate.getAudioSessionId());
                        }
                        candidate.startRecording();
                        shellRec = candidate;
                        break;
                    } else {
                        candidate.release();
                    }
                } catch (Throwable ignored) {}
            }

            final AudioRecord activeShellRec = shellRec;
            final NoiseSuppressor activeShellNs = shellNs;
            final AudioTrack activeVTrack = vTrack;

            if (activeShellRec != null) {
                System.out.println("READY_SHELL_MIC");
                System.out.flush();

                Thread captureThread = new Thread(() -> {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
                    DspProcessor shellDsp = new DspProcessor();
                    short[] sBuf = new short[FRAME_SAMPLES];
                    byte[] bBuf = new byte[FRAME_SAMPLES * 2];
                    DataOutputStream dos = new DataOutputStream(new BufferedOutputStream(System.out));

                    while (sShellRunning) {
                        if (activeShellNs != null && activeShellNs.getEnabled() != sNoiseOn) {
                            activeShellNs.setEnabled(sNoiseOn);
                        }
                        int r = activeShellRec.read(sBuf, 0, sBuf.length);
                        if (r > 0) {
                            shellDsp.process(sBuf, r, sPitch, sComposer, sSpeed, sNoiseOn, sThreshold);

                            // WRITE_NON_BLOCKING mencegah thread berhenti saat WA/DC belum menekan tombol rekam
                            activeVTrack.write(sBuf, 0, r, AudioTrack.WRITE_NON_BLOCKING);

                            if (sMonitorOn) {
                                try {
                                    for (int i = 0; i < r; i++) {
                                        bBuf[i * 2] = (byte) (sBuf[i] & 0xFF);
                                        bBuf[i * 2 + 1] = (byte) ((sBuf[i] >> 8) & 0xFF);
                                    }
                                    dos.writeShort(r * 2);
                                    dos.write(bBuf, 0, r * 2);
                                    dos.flush();
                                } catch (Throwable ignored) {}
                            }
                        }
                    }
                }, "ShellCaptureThread");
                captureThread.start();
            } else {
                System.out.println("READY_PIPE_MIC");
                System.out.flush();
            }

            // 3. Terima pembaruan parameter slider dari aplikasi secara real-time
            DataInputStream dis = new DataInputStream(new BufferedInputStream(System.in));
            byte[] pipeBuf = new byte[8192];
            while (true) {
                int pktType = dis.readUnsignedByte();
                if (pktType == PKT_CONFIG) {
                    sPitch = dis.readFloat();
                    sComposer = dis.readFloat();
                    sSpeed = dis.readFloat();
                    sNoiseOn = dis.readBoolean();
                    sThreshold = dis.readFloat();
                    sMonitorOn = dis.readBoolean();
                } else if (pktType == PKT_PCM) {
                    int len = dis.readUnsignedShort();
                    if (len > 0 && len <= pipeBuf.length) {
                        dis.readFully(pipeBuf, 0, len);
                        activeVTrack.write(pipeBuf, 0, len, AudioTrack.WRITE_NON_BLOCKING);
                    }
                }
            }
        } catch (Throwable t) {
            if (t instanceof InvocationTargetException && t.getCause() != null) {
                t = t.getCause();
            }
            System.out.println(t.getClass().getSimpleName() + ": " + t.getMessage());
            System.out.flush();
        } finally {
            sShellRunning = false;
            try {
                if (shellNs != null) shellNs.release();
                if (shellRec != null) {
                    shellRec.stop();
                    shellRec.release();
                }
                if (vTrack != null) {
                    vTrack.stop();
                    vTrack.release();
                }
                if (am != null && policy != null) {
                    Method unregister = AudioManager.class.getDeclaredMethod(
                            "unregisterAudioPolicyAsync", policy.getClass());
                    unregister.invoke(am, policy);
                }
            } catch (Throwable ignored) {}
            System.exit(0);
        }
    }

    @SuppressLint("PrivateApi")
    private static AudioAttributes createCaptureAttributesStatic(int preset) throws Exception {
        AudioAttributes.Builder builder = new AudioAttributes.Builder();
        Method setCapturePreset = AudioAttributes.Builder.class.getDeclaredMethod("setCapturePreset", int.class);
        setCapturePreset.invoke(builder, preset);
        return builder.build();
    }
}
