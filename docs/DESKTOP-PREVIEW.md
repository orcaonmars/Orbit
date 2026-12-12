# Orbit Desktop preview

The Orbit Desktop preview lets an Android debug build pair with a PC that runs the Orbit Desktop app. It is included
only in debug builds and is not part of the released APK.

It targets the [desktop phone-link v1 protocol](https://github.com/orcaonmars/orbit-desktop/blob/71c1dd5547c1fde3fdeb1b884df9feca76fd26bf/docs/PROTOCOL.md)
at revision `71c1dd5`. The PC must run a build that has the **Phone** page. The older **Orbit PC Companion** is a
separate feature with its own menu.

## Pair a PC

1. On the PC, open **Phone**, turn on phone access, and share one project folder. Show a pairing code. Treat the
   code like a password until it expires.
2. In the Android sidebar, open the profile menu and choose **Orbit Desktop**. Photograph only the QR code with a
   camera app you trust, or paste the full pairing text into the masked field and choose **Review code**. Keep the
   code out of chats, screenshots and bug reports.
3. Check the PC name and its address. Choose a local address on the same network. Choose a Tailscale address only if
   both devices belong to your own network. Choose **Pair this phone**. The app connects only to that address.
4. Compare the phone fingerprint on the disconnected screen with the PC's list of paired phones. Remove any pairing
   you do not recognize.

The phone connects directly to the PC. It needs no port forwarding, no network scanning, no Orbit account, and no
extra Android permissions. The camera action writes a temporary file in the app cache and deletes it after decoding.
A pasted code may remain in the system clipboard.

## Work on a shared project

Choose a folder, describe the task, and choose **Create plan**. The PC makes the model call with its own provider
settings, which can incur charges there. The phone sends only the task text you type. It does not send your chats,
memories, attachments or API settings.

Read the plan before you switch to Act. Choose **Review step** to see a proposed change or command. You can reject a
step and add a note. Flagged commands need a separate confirmation. Approve only changes you understand. Steps with
shortened previews, unexpected kinds or hidden control characters must be approved on the PC. Choose **Stop task** to
request cancellation.

Leaving the screen disconnects the phone but does not stop the work on the PC. **Connect to PC** fetches the current
tasks and a fresh snapshot of the last open task. If a reply was lost, check the task before you repeat an action.
The app never resends a write or an approval on its own.

**Forget this PC** removes the saved key from this phone. To revoke access from the PC, use **Revoke** in its list of
paired phones. If the PC's address changes, revoke the old pairing and pair again.

## Implementation notes

- Debug-only Noise and ZXing libraries provide the Noise IK handshake and QR decoding. The link uses TCP, normally on
  port 18813. The phone checks the pinned PC key and its own device ID before it saves the pairing in Android
  Keystore-backed storage. Only one PC is saved at a time. The app stores no task history or pairing code with the key.
  **Delete all local data** also removes the pairing.
- The phone accepts the server's flat event format and the nested format in the protocol document. A gap in the event
  sequence triggers a fresh snapshot. Before a decision, the app checks a fresh copy of the step against the preview
  on screen. Protocol v1 has no atomic preview hash, so the PC must still reject obsolete steps.
- Unit tests cover the protocol with a test vector and a loopback responder:
  `./gradlew :app:testDebugUnitTest --tests '*Desk*'`.
- A device test covers the real UI, a generated QR code, the TCP session, storage, approvals, stop, reconnect and
  erasure with a synthetic peer. It needs a disposable debug emulator and no real computer:

  ```sh
  ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest \
    -Porbit.testRunner=com.hydrogen.ai.DesktopInstrumentation
  # Install both APKs on the same disposable emulator, then run
  adb -s <disposable-emulator> shell am instrument -w -e disposableSynthetic true \
    com.hydrogen.ai.test/com.hydrogen.ai.DesktopInstrumentation
  ```

  The test passes when its output includes `ORBIT_DESKTOP_PASS` and it writes `files/desktop-receipt.json`. It runs
  no commands on a real computer.

Physical camera capture, a live Electron build, roaming between networks, Tailscale, and pairing with a physical phone
are not covered by these tests. Test them with a disposable project, and check the PC's approval and revocation
behavior. Never record pairing codes or task contents in a test log.
