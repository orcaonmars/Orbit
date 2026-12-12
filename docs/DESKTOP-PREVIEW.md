# Orbit Desktop on Android

This preview is included only in Android debug builds. It targets the
[desktop phone-link v1 contract](https://github.com/orcaonmars/orbit-desktop/blob/71c1dd5547c1fde3fdeb1b884df9feca76fd26bf/docs/PROTOCOL.md)
at revision `71c1dd5`. A desktop build with the **Phone** page is required.
Use the separate **Orbit PC Companion** menu for the older Python application.

## Pair your own PC

1. On the PC, open **Phone**, enable phone access and share one project folder.
   Show a pairing code. Treat the code like a password until it expires.
2. In the Android sidebar, open the profile menu and choose **Orbit Desktop**.
   Photograph just the QR square with your trusted camera app, or paste the full
   pairing text into the masked field and choose **Review code**. Keep it out of
   chats, screenshots and issue reports.
3. Check the PC name and the address you recognize. Choose a local address on
   the same network. Only select a Tailscale address if both devices belong to
   your own network. Choose **Pair this phone**. The app tries only that address.
4. Compare the phone fingerprint on the disconnected screen with the PC's
   paired phones. Remove any pairing you don't recognize.

The phone connects directly to the PC. No port forwarding, network scanning,
Orbit account or additional Android permissions are required. The camera action
uses a temporary app cache file, which is removed after decoding. A paste may
leave the original code in your system clipboard.

## Work with a shared project

Choose a folder, describe the task and press **Create plan**. The desktop handles
the model call using its own provider settings. This can incur provider charges.
Android sends the task you enter here. It does not add your phone conversations,
memories, attachments or API settings.

Read the plan before switching to Act. Select **Review step** for proposed changes
or commands. You can reject a step with an optional note. A flagged command needs
a separate confirmation. Approve only changes you understand. Steps with shortened
or missing previews, unexpected kinds or invisible control characters must be
approved on the PC. Use **Stop task** to request cancellation.

Leaving the screen disconnects the phone. It does not stop the work.
**Connect to PC** fetches current tasks and a fresh subscribed snapshot of the
last open task when still available. After a lost reply, check the task before
repeating an action. The app never resends a write or approval automatically.

**Forget this PC** removes this phone's saved key. To revoke access from the PC,
use **Revoke** in its paired phones list. Revocation is a PC action in v1. If the
PC address changes, revoke the old pairing and pair again.

## Implementation and validation

* Debug-only Noise-Java and ZXing dependencies implement Noise IK and QR decoding.
  The encrypted link uses TCP, normally port 18813. The phone verifies the pinned
  PC key and its own device ID before saving a binding in Android Keystore-backed
  storage. One PC is saved at a time. The app stores no task history or pairing
  code with the key. **Delete all local data** also clears the binding.
* The phone accepts the server's flat event envelopes and the nested form in the
  protocol document. A sequence gap causes a fresh snapshot. A decision checks a
  fresh copy of the step against the displayed preview. This reduces stale reviews.
  Protocol v1 has no atomic preview hash. The PC must still reject obsolete steps.
* The JVM suite includes the desktop team's public Cacophony vector and a loopback
  responder. Run `./gradlew :app:testDebugUnitTest --tests '*Desk*'`. The Android
  runner below covers the real UI, a generated QR, the TCP session, storage,
  approvals, stop, reconnect and erasure with a synthetic peer.
* Physical camera capture, a live Electron build, LAN roaming, Tailscale, and
  physical phone pairing still need acceptance before enabling release builds.
  Test those with a disposable project and inspect the PC's approval and
  revocation behavior. Never record codes or task contents in a test receipt.

On a disposable debug emulator with a clean app profile, use the device install
steps in [BUILDING](BUILDING.md#android-instrumentation) with these commands.

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest \
  -Porbit.testRunner=com.hydrogen.ai.DesktopInstrumentation
# Install both APKs on the same disposable emulator, then run
adb -s <disposable-emulator> shell am instrument -w -e disposableSynthetic true \
  com.hydrogen.ai.test/com.hydrogen.ai.DesktopInstrumentation
```

Require `ORBIT_DESKTOP_PASS` and `files/desktop-receipt.json`. No commands run
on a real computer during this test.
