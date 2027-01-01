package com.orbit.engine;

import android.app.Service;
import android.os.Build;
import android.os.Bundle;
import android.os.Message;
import android.os.Process;
import android.os.RemoteException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/** Disposable emulator only; fixed synthetic markers, not caller-chosen paths. */
final class EngineDeviceChecks {
    private static final int INSPECT = 16901, STOP = 16902;
    private static boolean readable(File path) {
        try (FileInputStream in = new FileInputStream(path)) { return in.read() >= 0; }
        catch (IOException | SecurityException denied) { return false; }
    }
    static boolean handle(Service service, Message message) {
        if (!service.getPackageName().endsWith(".debug") ||
                !("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE))) return false;
        if (message.what == STOP) {
            if (message.arg2 == Process.myPid()) Process.killProcess(Process.myPid());
            return true;
        }
        if (message.what != INSPECT) return false;
        File root = new File(service.getApplicationInfo().dataDir);
        Bundle result = new Bundle();
        result.putInt("pid", Process.myPid());
        result.putInt("uid", Process.myUid());
        result.putBoolean("privatePreferences", readable(new File(root,"shared_prefs/orbit-engine-boundary.fixture")));
        result.putBoolean("privateChat", readable(new File(root,"files/hydrogen_chats/.engine-boundary.fixture")));
        result.putString("samplers", new String(NativeEngine.samplers(), java.nio.charset.StandardCharsets.UTF_8));
        result.putInt("reused", NativeEngine.reused());
        Message reply = Message.obtain(null, EngineWire.OK, message.arg1, 0);
        reply.setData(result);
        try { message.replyTo.send(reply); } catch (RemoteException disconnected) { /* Test disconnected. */ }
        return true;
    }
}
