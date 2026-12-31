package com.vengi.tinyasrime;

public final class Native {
    static { System.loadLibrary("tinyasr_jni"); }
    private Native() {}
    public static native long loadModel(String asrPath, String vadPath);
    public static native String lastError();
    public static native long newSession(long model, String lang);
    public static native String push(long session, float[] pcm, int n);
    public static native String finish(long session);
    public static native void freeSession(long session);
    public static native void freeModel(long model);
}
