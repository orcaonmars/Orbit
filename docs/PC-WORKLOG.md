# Orbit work log

Branch `orbit/pc-continuous-1.0`, from `orbit/release-lead-20261207` at `e4b3ae6`.

## Done

- Merged `orbit/cloud-security-device-tests` (`6b8cbb0`). Fast-forward, no conflicts.
- Gate 1, run on this branch:
  - `:app:testDebugUnitTest`: 2,741 tests, 0 failures, 0 errors, 2 skipped (the companion USB and Wi-Fi tests that need a real phone).
  - `:app:lintDebug`: 0 errors, 23 warnings.
  - `:app:photoFlowDeviceTest` on `emulator-5554`: `ORBIT_PHOTO_FLOW_PASS`. Requests: part 1 (8), part 2 (8), part 2 again after the stop and retry, then the answer (8).
  - `:app:securityDeviceTest` on `emulator-5554`: `ORBIT_SECURITY_DEVICE_PASS`. FileProvider share, key hiding in failure details, and many-part PDF import all passed.

## Next

1. Native emulator gates on this branch: persistence and large-history, UI, attachments, streams, and credential store. Run one at a time, with each runner's APK built from this branch.
2. Many-photo uploads: polish progress and retry UI, check per-provider caps, and capture screenshots on the emulator.
3. Review the app against the product spec on `orbit/cloud-product-spec` (`27a8a00`). Log bugs here and fix each with a test.
4. PC companion (1.1, behind an off flag): work on `orbit-desktop` branch `feat/phone-pairing`, and the Android client on its own branch.
5. Keep README, BUILDING, CHANGELOG, and release notes current.

## Rules in force

- Emulator only. Never the physical phone.
- Push work branches to origin without force. Never `main`, never tags, no releases, no signing or publishing.
- No secrets, keystores, or signing keys in commits.
- Leave the local proxy and the existing ChatGPT/Codex automations alone.
