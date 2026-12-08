package me.voicechanger;

public final class NativeEngine {
    static { System.loadLibrary("voicedsp"); }

    public static native boolean start();
    public static native void stop();
    public static native void setParams(float pitch, float mix, float speed,
                                        boolean noiseReduction, float threshold);
}
