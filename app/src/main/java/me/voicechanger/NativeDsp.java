package me.voicechanger;

public final class NativeDsp {
    static { System.loadLibrary("voicedsp"); }

    public static native long create();
    public static native void destroy(long handle);
    public static native void process(long handle, short[] pcm, int n,
                                      float pitch, float mix, float speed,
                                      boolean noiseReduction, float threshold);
}
