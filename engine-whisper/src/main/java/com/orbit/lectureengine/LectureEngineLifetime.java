package com.orbit.lectureengine;

import java.util.concurrent.Executor;
import java.util.function.Function;

/** A bound Service can be replaced without the operating system ending its isolated process.
 * Native operations and retirement use one process-wide serial queue. A stale binding cannot cancel its successor.
 */
final class LectureEngineLifetime {
    static final class Lease {
        private boolean busy, running, retired;
        private Object peer;
        boolean loaded; // Accessed only by the serial worker.
    }
    private final Executor serial;
    private final Runnable reset, cancel, unload;
    private Lease active;

    LectureEngineLifetime(Executor serial, Runnable reset, Runnable cancel, Runnable unload) {
        this.serial = serial; this.reset = reset; this.cancel = cancel; this.unload = unload;
    }

    synchronized Lease open() {
        if (active != null) retire(active);
        active = new Lease();
        return active;
    }

    synchronized boolean submit(Lease lease, Object peer, boolean loading, Function<Boolean, Runnable> operation) {
        if (lease == null || lease != active || lease.retired || lease.busy) return false;
        if (lease.peer == null) {
            if (!loading || peer == null) return false;
            lease.peer = peer;
        } else if (!lease.peer.equals(peer)) return false;
        lease.busy = true;
        serial.execute(() -> {
            boolean began = false;
            Runnable respond = null;
            try {
                synchronized (this) {
                    if (lease == active && !lease.retired) {
                        try { reset.run(); lease.running = true; began = true; }
                        catch (LinkageError unavailable) { /* Signal no native work. */ }
                    }
                }
                respond = operation.apply(began);
            } finally {
                synchronized (this) { lease.running = false; lease.busy = false; }
            }
            if (respond != null && current(lease)) respond.run();
        });
        return true;
    }

    synchronized boolean current(Lease lease) { return lease != null && lease == active && !lease.retired; }

    synchronized void cancel(Lease lease, Object peer) {
        if (current(lease) && lease.peer != null && lease.peer.equals(peer)) retire(lease);
    }

    synchronized void retire(Lease lease) {
        if (lease == null || lease != active) return;
        lease.retired = true;
        if (lease.running) cancel.run();
        active = null;
        serial.execute(unload);
    }
}
