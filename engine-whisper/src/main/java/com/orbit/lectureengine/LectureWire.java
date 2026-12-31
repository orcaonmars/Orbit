package com.orbit.lectureengine;

/** Requests hold read-only descriptors and bounded counts, never a URI/path. */
public final class LectureWire {
    public static final int LOAD = 1, TRANSCRIBE = 2, CANCEL = 3, RESULT = 4;
    public static final String INPUT = "input", BYTES = "bytes", OK = "ok", SEGMENTS = "segments";
    private LectureWire() {}
}
