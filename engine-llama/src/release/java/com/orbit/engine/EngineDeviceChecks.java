package com.orbit.engine;

import android.app.Service;
import android.os.Message;

/** Release builds have no device-test commands. */
final class EngineDeviceChecks {
    static boolean handle(Service service, Message message) { return false; }
}
