# Orbit work log

Branch `orbit/pc-continuous-1.0`, from `orbit/release-lead-20261207` at `e4b3ae6`.

## Done

- Merged `orbit/cloud-security-device-tests` (`6b8cbb0`). Fast-forward, no conflicts.
- Gate 1, run on this branch:
  - `:app:testDebugUnitTest`: 2,741 tests, 0 failures, 0 errors, 2 skipped (the companion USB and Wi-Fi tests that need a real phone).
  - `:app:lintDebug`: 0 errors, 23 warnings.
  - `:app:photoFlowDeviceTest` on `emulator-5554`: `ORBIT_PHOTO_FLOW_PASS`. Requests: part 1 (8), part 2 (8), part 2 again after the stop and retry, then the answer (8).
  - `:app:securityDeviceTest` on `emulator-5554`: `ORBIT_SECURITY_DEVICE_PASS`. FileProvider share, key hiding in failure details, and many-part PDF import all passed.

- Native emulator gates on `ebeb4db` (harness copy at `outputs/pc-continuous-20261211`), all PASS:
  - Persistence and large-history UI (2,000 chats, byte-identical roundtrip; cold launch, drawer and chat scroll, crash scan clean).
  - ReleaseUi, ReleaseAttachment, ReleaseStream, CredentialStore.

## Next

2. Many-photo uploads: polish progress and retry UI, check per-provider caps, and capture screenshots on the emulator.
3. Review the app against the product spec on `orbit/cloud-product-spec` (`27a8a00`). Log bugs here and fix each with a test.
4. PC companion (1.1, behind an off flag): work on `orbit-desktop` branch `feat/phone-pairing`, and the Android client on its own branch.
5. Keep README, BUILDING, CHANGELOG, and release notes current.

## Rules in force

- Emulator only. Never the physical phone.
- Push work branches to origin without force. Never `main`, never tags, no releases, no signing or publishing.
- No secrets, keystores, or signing keys in commits.
- Leave the local proxy and the existing ChatGPT/Codex automations alone.

## Step 2 — many-photo flow polish (in progress)

Checked on emulator-5554 (40 photos, one message, service takes 8 per message):

- Screens captured: tray, reading part 1, reading part 2, stopped, answer. Node dumps saved with them.
- Per-provider caps reviewed in `ImageLimits.kt`. Groq qwen stays at 3 (conservative). Public Groq docs found in search disagree (5 vs 3) and say nothing about qwen, so the value is marked unverified.
- Dropped-message counts: the banner ("2 older messages") and the footer ("oldest 3 messages") use the same formula (`sendable.size - dispatch.size`). They were captured at different moments, before and after the answer added messages. Not a formula bug. Wording still differs between the two. Left unchanged.
- Red "Current prompt or instructions may be too large" stays visible during reading. Cause: the preflight assessment measures the full 40-photo send as one request, so `estimatedInputTokens` exceeds the budget even though the reading plan splits it. The warning is stale while the parts are read. Fix needs a decision on when the warning may be hidden, so it is logged, not changed.
- Reading progress bar is thin (3 dp) and the track colour is low-contrast in the screenshot. Accessibility pass still to do.

Open for step 2: suppress the over-limit warning while the reading plan covers the send (with a test); align the dropped-message wording; check the progress track contrast; run the 40+ photo cancel and retry path on emulator.

- Done: the preflight banner now uses the same wording as the context meter ("Long chat: the oldest N messages are not sent..."). Targeted JVM tests pass (PreflightValidatorTest, ContextMeterTest, Orbit01ContextBudget*). The meter's own wording is unchanged because seven tests pin it.
- Owner asked (via a relayed session, 15:59 UTC) for a full design pass after step 2: design system, chat/composer/markdown polish, onboarding, settings, empty and error states, before/after screenshots, then daily-use features. Queued as the next work; not started.

## Step 2 closeout

- Too-large warning: hidden only while the photo reading plan covers the send (every reading part fits the budget, and the send is not blocked). Otherwise it stays. Tests cover both cases (`PreflightValidatorTest`).
- Reading progress track now uses `outline`, not `outlineVariant`. Visual check on the emulator not repeated after this change.
- Full JVM: 2,743 tests, 0 failures, 2 skipped. `lintDebug` passes.
- Not done: the 40+ photo cancel path on the emulator. The existing `photoFlowDeviceTest` covers the retry path only.

## Not started

- Design pass (type scale, spacing, dark and light themes, markdown, code blocks, onboarding, settings, empty and error states, before and after screenshots).
- Feature work (conversation search, pinned chats, export, share-to-Orbit, and similar).
- Steps 3 to 5 from the plan above.
