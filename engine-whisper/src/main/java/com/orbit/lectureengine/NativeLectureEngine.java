package com.orbit.lectureengine;

final class NativeLectureEngine {
    static { System.loadLibrary("orbit_whisper"); }
    static native void resetCancel();
    static native void cancel();
    static native boolean load(int fd);
    static native byte[][] transcribe(int fd, int bytes, int threads);
    static native void close();
    private NativeLectureEngine() {}
}
