package com.orbit.engine;

final class NativeEngine {
    static { System.loadLibrary("orbit_engine"); }
    interface Sink { void chunk(byte[] bytes); }
    // Only cancel crosses threads; every other native call runs on one service executor.
    static native void load(int descriptor, int context);
    static native void unload();
    static native void cancel();
    static native void resetCancel();
    static native long generate(byte[] prompt, int maxTokens, Sink sink);
    static native long[] bench();
    static native byte[] metadata(boolean template);
    static native byte[] render(byte[][] roles, byte[][] contents, byte[] fallback);
    static native int count(byte[] prompt);
    /** For the device tests: the parts that pick each word, and how much of the last prompt was already read. */
    static native byte[] samplers();
    static native int reused();
}
