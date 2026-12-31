package com.orbit.lectureengine;

import android.app.Service;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import java.util.concurrent.Executors;
import java.util.ArrayList;

/** Inference runs in an isolated UID with no storage/network permission; only input FDs cross. */
public final class LectureEngineService extends Service {
    private static boolean nativeLoaded; // Serial worker only.
    private static final LectureEngineLifetime lifetime = new LectureEngineLifetime(
        Executors.newSingleThreadExecutor(),
        () -> { NativeLectureEngine.resetCancel(); nativeLoaded = true; },
        () -> { if (nativeLoaded) NativeLectureEngine.cancel(); },
        () -> { if (nativeLoaded) NativeLectureEngine.close(); }
    );
    private LectureEngineLifetime.Lease binding;

    @Override public IBinder onBind(Intent ignored) {
        LectureEngineLifetime.Lease lease = lifetime.open();
        binding = lease;
        return new Messenger(new Handler(Looper.getMainLooper(), request -> message(lease, request))).getBinder();
    }

    private boolean message(LectureEngineLifetime.Lease lease, Message request) {
        if (request.sendingUid != getApplicationInfo().uid || request.replyTo == null) return true;
        if (request.what == LectureWire.CANCEL) { lifetime.cancel(lease, request.replyTo); return true; }
        int kind = request.what, id = request.arg1;
        Messenger recipient = request.replyTo;
        Bundle data = request.getData();
        ParcelFileDescriptor input;
        try {
            @SuppressWarnings("deprecation")
            Object value = data.getParcelable(LectureWire.INPUT);
            if (!(value instanceof ParcelFileDescriptor)) { reply(recipient, id, false, null); return true; }
            input = (ParcelFileDescriptor) value;
        } catch (RuntimeException invalid) { reply(recipient, id, false, null); return true; }
        int bytes = data.getInt(LectureWire.BYTES);
        if (id <= 0 || (kind != LectureWire.LOAD && kind != LectureWire.TRANSCRIBE)) {
            closeInput(input); reply(recipient, id, false, null); return true;
        }
        if (!lifetime.submit(lease, recipient, kind == LectureWire.LOAD, began -> {
            boolean okay = false;
            ArrayList<Bundle> segments = null;
            try (ParcelFileDescriptor owned = input) {
                if (!began) throw new IllegalStateException();
                if (kind == LectureWire.LOAD) {
                    lease.loaded = NativeLectureEngine.load(owned.getFd());
                    okay = lease.loaded;
                } else if (lease.loaded) {
                    byte[][] pieces = NativeLectureEngine.transcribe(owned.getFd(), bytes, Runtime.getRuntime().availableProcessors());
                    if (pieces != null) {
                        segments = new ArrayList<>();
                        for (byte[] piece : pieces) {
                            Bundle segment = new Bundle();
                            segment.putByteArray(LectureWire.INPUT, piece);
                            segments.add(segment);
                        }
                        okay = true;
                    }
                }
            } catch (Exception | LinkageError ignored) { /* No raw native output. */ }
            final boolean success = okay;
            final ArrayList<Bundle> result = segments;
            return () -> reply(recipient, id, success, result);
        })) { closeInput(input); reply(recipient, id, false, null); }
        return true;
    }

    private static void closeInput(ParcelFileDescriptor input) {
        try { input.close(); } catch (Exception ignored) {}
    }
    private static void reply(Messenger recipient, int id, boolean ok, ArrayList<Bundle> segments) {
        Message response = Message.obtain(null, LectureWire.RESULT, id, 0);
        Bundle data = new Bundle();
        data.putBoolean(LectureWire.OK, ok);
        if (segments != null) data.putParcelableArrayList(LectureWire.SEGMENTS, segments);
        response.setData(data);
        try { recipient.send(response); } catch (RemoteException ignored) {}
    }

    @Override public boolean onUnbind(Intent ignored) { retire(); return false; }
    @Override public void onDestroy() { retire(); super.onDestroy(); }
    private void retire() { lifetime.retire(binding); binding = null; }
}
