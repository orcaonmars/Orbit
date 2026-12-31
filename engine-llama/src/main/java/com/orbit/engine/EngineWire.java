package com.orbit.engine;

/** Messenger request id is arg1. CHUNK carries UTF-8 bytes; exactly one OK or ERROR ends a request. */
public final class EngineWire {
    private EngineWire() {}
    public static final String GENERATION_NANOS = "generationNanos";
    public static final String MODEL_DESCRIPTOR = "modelDescriptor";
    public static final int LOAD=1, UNLOAD=2, GENERATE=3, CANCEL=4, BENCH=5, METADATA=6, RENDER=7, COUNT=8;
    public static final int OK=101, CHUNK=102, ERROR=103;
}
