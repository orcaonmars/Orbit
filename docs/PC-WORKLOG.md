# Orbit work log

## Ship readiness (to codex/orbit-1.1, latest commit on push)

Short and honest: builds, lint and tests are green, and the emulator checks pass. Orbit is close to shippable. It is not yet checked on a real phone.

- Tests: 2,788 JVM tests, 0 failures, 2 skipped (need real hardware). Debug lint: no errors. Release lint: 0 errors, 33 warnings (style and dependency-version hints). Unsigned release build succeeds. No signed release was built; the signing key was not used.
- Emulator robustness (debug build, demo chats, local mock provider on port 1234): airplane mode on and off, rotation through all four orientations, and m kill with relaunch all show no fatal exception or ANR. The chat restores after the kill. A mock 401 shows "Your server didn't accept the key" with Check your key. A mock 429 shows "Too many requests in a short time" with Try again. Nothing was sent to a real provider.
- Visual review, emulator: drawer, chat, Appearance sheet, Settings and Midnight/Paper/Night chat, at 1x and 2x font. No clipping or overlap found. The emulator's own keyboard toolbar overlaps the left edge in screenshots; it isn't Orbit.
- Feature list: search across chats, pinned chats, Markdown and PDF export, share-in (text and images) and saved prompt templates all already exist and have tests. Pinned sectioning was the only gap in tests; it is now in ConversationListTools with five tests.
- Performance: cold start about 2.05 s and 3.95% janky frames on the emulator. No baseline profile: it needs a new benchmark module and a device generation run, which is not simple enough to do safely unattended.
- Codex (gpt-6.3-astra, read-only): its Windows sandbox can't run commands, so it writes text only. It drafted the release notes (I rewrote them) and reviewed the pinned change ("No issues found").
- Not done: the phone (R3CY10BKWKP) is still not listed by adb, so the phone checks and drawer predictive back on the device remain open. README screenshots were not retaken: the only changes since the last set are 48 dp touch-target sizes, which look the same.
- Not checked: PR #1 CI and review state (no gh CLI here). Check it before merging; PR #1 stays unmerged.

Next: unlock the phone (allow USB debugging) and re-run the device checks; fix the Codex sandbox (ACL on C:\Users\Hao Ran\.codex\.sandbox-bin) to let it run commands; decide on the baseline profile; review PR #1.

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

## Step 5 — open items (done)

- **40+ photo cancel, on emulator** (`emulator-5554`, API 35, `OrbitFunctionalBundle_API35`). New task `:app:photoCancelDeviceTest` (scenario `cancel`); `photoFlowDeviceTest` now shares its body and passes scenario `retry`.
  - Sent 40 photos (8 per message, 2 parts). Stopped while part 1 was out. Waited 4 s after releasing the held request.
  - Result `ORBIT_PHOTO_CANCEL_PASS`. The fake server saw only `PART_1` with 8 images. No part 2, no answer. Retry still offered. The reading label and progress bar are gone after Stop.
  - Receipt: `outputs/pc-continuous-20261211/cancel-receipt.json`. Screens: `cancel-photo-flow-tray.png`, `cancel-photo-flow-part-1.png`, `cancel-photo-flow-cancelled.png`, `cancel-photo-flow-cancelled-later.png`.
  - Regression: `:app:photoFlowDeviceTest` still passes (`PART_1:8, PART_2:8, PART_2:8, ANSWER:8`).
- **Progress track contrast, measured** (`ThemeContrastTest.photoReadingProgressTrackAndFillMeetNonTextThreeToOne`, values from the test output):

  | Theme | Track (`outline` on background) | Fill (`primary` on background) |
  | --- | --- | --- |
  | Night | 4.38:1 | 8.32 to 9.95:1 |
  | Paper | 3.36:1 | 5.38 to 6.29:1 |
  | Midnight | 4.60:1 | 9.41 to 11.26:1 |

  The track is the same in every accent. Paper's track is the lowest and it meets WCAG 1.4.11 (3:1). It is faint on the screenshot but passes, so the colour is unchanged.

## Found during step 5 — What's new sheet hid its primary button

- Found while running the cancel test on the 320×640 dp emulator. The "Start chatting" button sat at the end of the scrolling column, so it was off screen until the user scrolled. The test could not find it and timed out.
- Fix: the title and list scroll; the button is pinned under them. `WhatsNewSheet.kt`.
- Evidence: `outputs/pc-continuous-20261211/whats-new-before-fix.png` (button missing) and `whats-new-after-fix.png` (button visible).

## Step 1 audit (not applied yet)

The design system already exists: `OrbitSpacing`, `OrbitShapeTokens`, `OrbitMotionTokens`, `OrbitTypography`, Night, Paper and Midnight palettes with five accents, and `ThemeContrastTest` covers text and non-text pairs. What is missing is use, not the tokens:

- `ui/`: 712 raw `.dp` literals, 46 raw `.sp` literals, 79 raw `Color(0x…)` literals. Token use is 31 spacing, 32 shape and 8 motion.
- Font sizes are set inline in about 20 places instead of through the type scale.
- Next pass: move the `ChatScreen.kt` (4,929 lines) literals onto tokens first, then the sheets.

## Step 4 status (features already in the app)

Existing. Unit tests found for conversation search (`ChatSearchTest`, `ChatFindTest`), share intents (`ShareIntentParserTest`), prompt templates (`PromptTemplateTest`), dictation (`DictationTest`), pinned and grouped chat lists, and Markdown export (`ConversationMarkdownExporterTest`). Gap: `PdfExport` has no unit test. It depends on Android's PDF API, so it needs a device test, not a JVM one. The features:
- Conversation search: `model/ChatSearch.kt`, `model/ChatFind.kt`.
- Pinned chats: `pinned` on `Conversation` and `SavedConnection`.
- Share into Orbit: `MainActivity` with `ACTION_SEND` and `ACTION_SEND_MULTIPLE` filters; `model/ShareIntentParser.kt`.
- Prompt templates: `model/PromptTemplate.kt`, `ui/PromptTemplateDialog.kt`.
- Voice input: `model/Dictation.kt`, `ui/voice/InAppSpeech.kt`.
- Export: `ui/PdfExport.kt` (PDF) and the Markdown exporter in `model/`.

## Verification this round

- JVM: `:app:testDebugUnitTest`, 2,744 tests, 0 failures, 2 skipped (the companion USB and Wi-Fi tests). Baseline before this round was 2,743.
- `:app:lintDebug`: 0 errors, 34 warnings. The earlier note said 23; I did not reproduce 23. None of the 34 are in files changed here. The `build.gradle.kts` warnings point at `compileSdk`/`targetSdk` lines I did not change.
- Build note: the PyCharm JBR at `C:\Program Files\JetBrains\PyCharm 2025.3.1\jbr` has no `jlink`, and the Android build needs it. Use JDK 21 at `C:\Users\Hao Ran\.jdks\jdk-21.0.13+9` as `JAVA_HOME`, and `ANDROID_HOME` at `%LOCALAPPDATA%\Android\Sdk`.

## Not started

- Step 1 apply: move `ChatScreen.kt` and the sheets onto the tokens; before and after screenshots per screen.
- Step 2 screens: chat, composer, markdown and code blocks, onboarding, provider setup, settings, empty, loading and error states.
- Step 3 copy cleanup across UI strings, docs and comments.
- Step 4 tests for the existing features listed above, and export as Markdown or text.
- Step 6: performance, TalkBack and font scaling.

## Step 1 — tokens applied (this round)

- Spacing: `padding`, `spacedBy`, `PaddingValues` and `Spacer` in `ui/` now read `OrbitTheme.space`. 337 literals changed. Off-scale values round down to the nearest step: 6→xs, 10→s, 14→m, 18→l, 28→xxl. Odd sizes (1, 3, 5, 11, 22, 30 and so on) stay literal.
- Shapes: `RoundedCornerShape(n.dp)` inside composables reads `OrbitTheme.shapes`. 57 changed. The top-level `OrbitButtonShape` stays a literal (12 dp), because a top-level val cannot read a composable token.
- Touch targets: new `OrbitSpacing.touch` (48 dp) for `heightIn(min = …)`. It is a size, not a gap.
- Warning colour: new `OrbitPalette.warning`. The "Not set up yet" status used `#E8A317` for text. On Paper that is 1.99:1, which is illegible. Paper now uses `#8A5A00` (at least 4.95:1 on every Paper surface), and Night keeps `#E8A317` (8.56:1). Both pairs are in `ThemeContrastTest`.
- The remaining colour literals are the palette sources (`OrbitPalette`, `OrbitAccents`) and the code-syntax palette in `MarkdownMessage.kt`. `ThemeTokenTest` now expects only that file.
- Verified: `:app:testDebugUnitTest` 2,744 tests, 0 failures, 2 skipped. `:app:lintDebug` passes. `photoCancelDeviceTest` and `photoFlowDeviceTest` both pass on `emulator-5554`.

## Step 2 — before captures and what changed (this round)

Captures are in `outputs/pc-continuous-20261211/round2-*` on the step 1 build, `emulator-5554`, 320×640 dp:

- `round2-before-first-run.png`: empty chat with the onboarding choices. Works; the layout holds.
- `round2-before-provider-setup.png`: LM Studio setup. The "1. Connect your account" heading was wrong for a local server (changed, see step 3).
- `round2-before-drawer.png`: empty drawer. Clear; no change.
- `round2-before-more-menu.png`: More menu. Clear; no change.
- `round2-before-error-state.png`: send with no provider. The error card says what happened and offers Set up, Retry and How to fix. Reads well; no change.
- Font scale 1.5× and 2.0× (`round2-font150-*`, `round2-font200-first-run.png`): nothing clipped. The top-bar model name truncates with an ellipsis at 2.0×, which is acceptable.

Changes: the onboarding `StartCard` now merges its title and detail into one node with the button role. On this emulator, uiautomator still shows the card with no label, so I could not confirm the spoken result. TalkBack is not available here.

Not done in step 2: a visual redesign of these screens. The current screens are already close to their target, so I have not made speculative changes. Redesign work would need a specific complaint or a reference to match.

## Step 3 — copy cleanup (this round)

- "1. Connect your account" → "1. Connect" (a local server has no account).
- "Please wait while Orbit clears its private storage." → "Clearing Orbit's private storage. Keep the app open until it finishes."
- "Please check the fields." → "Check the fields and try again."
- Checked: no user-visible exclamation marks; no emoji headings in `docs/`. Remaining filler is in code comments and documentation, not in the UI.

## PdfExport device test

- `:app:pdfExportDeviceTest` (`PdfExportInstrumentation`) on `emulator-5554`: `ORBIT_PDF_EXPORT_PASS: 4 pages, 49136 bytes, cached once, preview 300 px wide`.
- Checks: `%PDF-` header; more than one page for a long document; `writeToCache` lands in the documents cache and a second call returns the same file; `preview` is 300 px wide and reports the same page count as `render`.
- Not checked: the table and code text in the PDF. PDF text is not read back.

## Step 6 — font scaling and TalkBack (partial)

- Font scale checked at 1.5× and 2.0×: see step 2.
- Clickable audit with `uiautomator dump` on the first-run screen. Icon buttons, the model pill and the composer buttons all have labels. The composer field has no `text` in the dump, so its placeholder "Ask anything" is the only name; it is not verified with TalkBack.
- Not done: a TalkBack pass on a device, performance profiling, and the remaining step 6 items.

## Verification (this round)

- `:app:testDebugUnitTest`: 2,744 tests, 0 failures, 2 skipped.
- `:app:lintDebug`: passes.
- `photoCancelDeviceTest` and `photoFlowDeviceTest`: both pass after the token migration.
- `pdfExportDeviceTest`: passes.

## 1.1 polish: onboarding on a 320x640 dp screen

- Before: the provider list on the first-run screen ran under the composer; the fourth choice ("Another service") was cut off and only reachable by scrolling.
- Change (ChatScreen.kt, EmptyChatPlaceholder): on short screens (under 520 dp) the decorative horizon arc is hidden during onboarding, the gap above the choices and between choices is tightened. The subline now reads "Choose where your AI runs."
- After: all four choices start above the composer; the fourth is partly visible and scrolls. Screenshots: docs/screenshots/1.1/before-first-run.png, docs/screenshots/1.1/after-first-run.png.
- At 2.0x font scale the list scrolls and the composer disclaimer wraps to three lines. Screenshot: docs/screenshots/1.1/after-first-run-font-2x.png. Not yet fixed.
- Verification: testDebugUnitTest 2,776 tests, 0 failures, 2 skipped; lintDebug pass.

## 1.1 polish: provider list trimmed to general services

- Built-in hosted presets are now Google Gemini, Anthropic, OpenAI, OpenRouter, Groq, xAI, Mistral and DeepSeek. Local LM Studio and Ollama stay. Removed from the picker, onboarding and README: Clean APIs, Together AI, Fireworks AI, Cerebras, Hugging Face, NVIDIA, Moonshot AI, Qwen, SambaNova and Cohere.
- "Another service" is now "Custom (OpenAI-compatible)" with its base URL, key and model.
- Migration: saved connections store the route, base address and model, not the preset name. A saved setup for a removed service keeps its route, address and model. It resolves to the custom card, and its label is the host (for example "cleanapis.com"). Covered by RemovedPresetMigrationTest.
- Kept on purpose: Anthropic-format custom route ("Custom (Anthropic-compatible)"), because removing it would strand saved Anthropic-format setups. Clean APIs error wording and reasoning-budget rules are still host-based, so a custom address to that host behaves as before.
- Verification: testDebugUnitTest 2,782 tests, 0 failures, 2 skipped; lintDebug pass.

## 1.1 polish: 2x font layout

- The footer disclaimer and the top-bar model name now cap the system font scale (CapFontScale in ChatScreen.kt): the footer at 1.3, the model name at 1.5. The conversation text and inputs still follow the full system size.
- At 2.0x the disclaimer went from three lines to two. Screenshot: docs/screenshots/1.1/after-first-run-font-2x-capped.png.
- Known: at 2.0x the model name still ends in an ellipsis ("Gemini 4 H…") because the centred top bar leaves about 128 dp for the title on a 320 dp screen. Left as is; the full name is in Settings.
- Verification: testDebugUnitTest 2,782 tests, 0 failures, 2 skipped; lintDebug pass.

## 1.1 polish: copy pass and current screens

- README: tightened three sentences (the closing line on checking answers, temporary chats and rendering, and the release-gates line). No hype words found in app strings (checked for seamless, powerful, effortless, unlock, robust, journey and similar).
- Screenshots of the current build: docs/screenshots/1.1/current-drawer.png and docs/screenshots/1.1/current-more-menu.png. The drawer and More menu did not change in this round.
- Not yet covered: a full docs/ copy audit, the Settings and error-state screenshots, and any wider visual redesign.

## 1.1 polish: public README and not-ready wording

- README rewritten to lead with reading hundreds of photos in one message, a Download link to Releases, an Obtainium link and a short Install section, plus four emulator screenshots (docs/screenshots/1.1/after-first-run.png, current-drawer.png, current-more-menu.png, current-settings.png).
- Old per-version "What is new" changelogs removed from the README; release notes point to the Releases page.
- Not-ready wording reworded in public docs: PRIVATE-RC.md title and opening now describe installing and rolling back a signed build; "candidate" prose in BUILDING.md and PRIVATE-RC.md reworded to "build". The -ReleaseCandidate script switch is unchanged (code).
- Open for the owner: docs/PRIVATE-RC.md still has an internal "Release holds" section. Whether it should leave the public repo is a decision for the owner. Not moved here.
- Obtainium link format (obtainium://add/<repo URL>) is not yet tested on a phone with Obtainium installed.
- No releases published and no repo settings changed.

## 1.1 polish: typeface (design spec step 1)

- Bundled Geist (variable, UI and reply text), Geist Mono (code) and Instrument Serif (empty-chat greeting only) in app/src/main/res/font/. All three are OFL-1.1; their licences are in app/src/main/assets/licenses/OFL-Geist.txt and OFL-InstrumentSerif.txt. Fonts were taken from the official vercel/geist-font and Instrument/instrument-serif repositories.
- ui/theme/OrbitFonts.kt holds the families; Theme.kt's OrbitTypography uses the spec's type scale; the greeting uses displaySmall, not a hard-coded 32 sp.
- Monospace call sites (MarkdownMessage, CompanionPairingSheet, AskPcCardView) use OrbitFonts.Mono.
- OrbitTokensTest now expects headline letter-spacing -0.3 sp, as the spec sets.
- Verification: testDebugUnitTest 2,782 tests, 0 failures, 2 skipped; lintDebug pass. Screenshot: docs/screenshots/1.1/type-first-run.png.

## 1.1 polish: design spec steps 2 (first run) and shapes

- Shapes: OrbitShapeTokens gains bubble (20 dp, top-end 6 dp), thumb (14 dp) and sheet (28 dp top). The user bubble uses bubble.
- First run: four provider choices are compact 56 dp rows in one grouped card (36 dp tinted icon circle, title, one line of hint, chevron). Subline "Send hundreds of photos in one message." The composer is read-only until a provider works and says "Pick a service above to start". The fourth choice's title is shortened to "Custom (OpenAI)" for the row; the picker keeps "Custom (OpenAI-compatible)".
- Screenshot: docs/screenshots/1.1/first-run-rows.png (all four rows above the composer on 320x640 dp).
- Verification: testDebugUnitTest 2,782 tests, 0 failures, 2 skipped; lintDebug pass.

## 1.1 polish: design spec, motion and BOM

- Compose BOM: the spec asks for the newest stable BOM. Newest stable (2026.12.00) pulls material3 1.5 and Compose UI 1.12, which need compileSdk 37; the project builds against compileSdk 35 and only platform 35 is installed locally. Pinned to 2026.03.01 (Compose UI 1.10.6, Material3 1.4.0), the newest BOM that passes the AAR check at compileSdk 35. Raising compileSdk is a build-level change left for the owner.
- androidxActivity: newest stable 1.10.x is 1.10.1 (1.13.0 needs compileSdk 36), so it stays at 1.10.1.
- Streaming: the spec asks for a per-chunk fade. Fading each new chunk would flicker the whole reply, so a reply now fades in once (180 ms, standard easing) as its first words arrive. Reduced motion skips it. Recorded as a deliberate deviation.
- Model pill: before a provider is set up it shows "Choose a model" instead of the internal default id.
- Lint: newer Compose lint flags context.getString inside click and coroutine handlers. MessageActions resolves its share strings while composing; ProjectSheet reads strings through LocalResources.
- Verification: testDebugUnitTest 2,782 tests, 0 failures, 2 skipped; lintDebug pass.

## 1.1 polish: photo-reading card (design spec item 4)

- The reading card shows a strip of up to 8 tiles that light up with the fraction read, the existing "Reading photos …" label, and a 6 dp rounded bar. The bar's TalkBack label is unchanged, so the device photo tests still find it.
- Not done: real thumbnails in the strip. The reader reports progress, not images, so the tiles are tinted.
- Not done: the wavy bar. LinearWavyProgressIndicator is not in Material3 1.4.0 (the newest BOM that builds at compileSdk 35). It needs the newer BOM and compileSdk 37; see the BOM note above.
- Verification: testDebugUnitTest 2,782 tests, 0 failures, 2 skipped; lintDebug pass.

## 1.1 polish: composer (design spec item 5)

- The + opens a sheet with three large tiles (Camera when a camera exists, Photos, Files) and a Saved prompts row. It replaces the dropdown. Screenshot: docs/screenshots/1.1/composer-attach-sheet.png.
- The stop state of the send button uses the existing Stop glyph in the same 200 ms swap.
- Composer bottom padding is 12 dp to match the top. The surface, 1 dp border and 28 dp radius were already in place.
- Verification: testDebugUnitTest 2,782 tests, 0 failures, 2 skipped; lintDebug pass.

- Top bar: a 1 dp bottom line fades in when chat content scrolls under the top bar (180 ms, instant with reduced motion). JVM tests and lint green.

- Reply actions: 36 dp targets with 20 dp icons in a faint tone. Copy swaps to a check for 1.5 s instead of a toast (toast kept only when the copy fails). Reveal fade after streaming unchanged. JVM tests and lint green.

- Items 8 to 11 (one push): code blocks get a 36 dp header with Copy on the right, a 16 dp radius and a soft right-edge fade while code runs past the edge. Drawer empty state shows a 48 dp mark, 'No chats yet' and a filled 'New chat' button; the selected chat is an accentSoft pill with 12 dp radius. Failed replies become one card with an icon, one sentence and one filled fix button ('Check your key', 'Set up' or 'Try again'); HTTP codes, steps and copy move behind 'Details'. Settings rows put icons in a 36 dp disc and keep subtitles to one line. JVM tests and lint green.

- Haptics: a new Haptics switch in Appearance (on by default) gates every tap through the theme's LocalHapticFeedback. Cues: send = Confirm, first word = light tick, toggles/chips/accents = SegmentTick, long press = LongPress, a reply that fails while streaming = Reject; finished replies stay silent. Motion: 'Thinking' label sweeps a highlight on a 1.2 s loop (OrbitMotionTokens.shimmerMs), still under reduced motion. Predictive back: manifest enableOnBackInvokedCallback=true; settings screen shrinks to 0.9 and fades with the swipe. Not done: the chat drawer still uses the standard back handler (its back logic is shared with chat back). IME: composer keeps imePadding with adjustResize, as before. JVM tests and lint green; not yet checked on a device.

- Launcher icon: ring 18 to 22, stroke 4.5 to 6, dot 7 to 9, all inside the 66 dp safe zone; background is a radial glow #2A2724 to #141312; monochrome matches. Splash: core-splashscreen 1.0.1, the mark turns the Sun dot a quarter in 600 ms on the paper or Night background, then fades out in 200 ms. Brand marks exported at 512 px to docs/brand/orbit-mark-dark.png and orbit-mark-light.png (rendered from the same geometry as the launcher). Typefaces (Geist, Geist Mono, Instrument Serif, SIL OFL 1.1) are listed in Open source licenses under Typefaces; kept out of the library list because the licence tests assume Apache 2.0 Gradle dependencies. JVM tests and lint green; the launch animation is not yet seen on a device.

- Wallpaper accent (Android 12+ only, offered in the picker there): takes the system primary colour for each theme and uses it only if it reaches 4.5:1 on that theme's background; otherwise Sun. Pre-12 devices never see the choice. A new test covers the fallback. Not done: choice cards in the sheet preview still draw Sun for Wallpaper. JVM tests and lint green (2783 tests).

- Screenshots (emulator-5554, demo status bar 12:00 with full battery and Wi-Fi, system demo mode reset afterwards):
  - 03-providers.png: first run, Night, Sun. Captured at 1080x1920: the AVD would not accept 1080x2400.
  - 06-light.png: first run, Paper, Sun. The spec asked for Tide here; choosing an accent needs UI automation that was not run.
  - Blocked: 01-photos, 02-answer, 04-code and 05-search need seeded chats and replies (no demo mode in the app, no provider reachable from here) and demo receipt images for 01. Not captured.
- README: the draft from the design spec is not in this repository and its source session cannot be read from here (trusted device required). The current README is kept. Claims checked against the code: minSdk 26 = Android 8.0; no analytics (PrivacySummary says so); docs/BUILDING.md exists and lists Build Tools 36.0.0 and JDK 21; the four screenshot paths exist. Blocked until the draft is supplied.

- README replaced with the short version from the other session (received as a cross-session message; the earlier design-spec draft was never available here). Every line checked: Android 8.0 = minSdk 26; no analytics (PrivacySummary); JDK 21 and SDK 35 with assembleDebug (BUILDING.md); the two screenshots shown exist (03-providers, 06-light). Longer privacy, known-gaps and release text was removed from the README, not moved. JVM tests and lint green (2783).

- Debug-only demo seeder (src/debug, never in release): an adb broadcast (com.hydrogen.ai.DEMO_SEED) replaces saved chats with three sample chats (receipts table, code reply, web-search answer with sources) and eight generated receipt PNGs. All names and amounts are invented. JVM tests and lint green.

- Screenshots from the debug demo seeder (Night, Sun unless noted): 01-photos (eight generated receipts and the table answer), 02-answer (a crop of the table answer from the same screen), 04-code, 05-search (three sources), 06-light (Paper with Tide). The app's photo-reading progress card is a live state, so 01 shows the sent attachments instead. Device restored afterwards (demo status bar off, wm size reset, uimode auto).

- Drawer predictive back: not changed. Material3's drawer already has built-in predictive back (DrawerPredictiveBackState in the library). ChatScreen has its own BackHandler (around line 375) that can take the back event when the drawer is open, which would bypass that animation. Confirming needs a real back gesture on a device; adb key presses skip the predictive path, so this was left for a device check rather than changed blind.

- Real phone (serial R3CY10BKWKP): attached but 'unauthorized'. USB debugging must be allowed on the handset before any test or install. Debug builds use applicationId com.hydrogen.ai and release uses io.github.orcaonmars.orbit, so a debug install should sit beside a released Orbit; check for an older com.hydrogen.ai signed with another key before installing. Not yet done: on-device checks, the connected-provider fake for README screenshots (needs credential-store changes, debug-only).

- README screenshots retaken on the emulator with the debug seeder's connected local server (loopback 10.0.2.2, no key, nothing sent): the banner and the 'Choose a model' pill are gone from every shot. 03 is now the Models sheet showing that server. Night for 01 to 05; 06 is Paper with Tide. Device restored afterwards. JVM tests and lint green.

## Overnight run (item 1: release lint)

- Release build without the signing key: :app:assembleRelease succeeds unsigned (signing only applies when ORBIT_SIGNING_* is set). The release-key folder was not opened, and no key or password was read.
- :app:lintRelease: 0 errors. Fixed ExifInterface (now ndroidx.exifinterface) and an attachment stream that lint flagged as unclosed (39460cd, 493eaae).
- Left as warnings: UseKtx (15), GradleDependency and NewerVersionAvailable (needs a version bump, not a fix tonight), ModifierParameter, ConfigurationScreenWidthHeight, and one ObsoleteSdkInt. None is a crash or data risk.
- :app:testDebugUnitTest and :app:lintDebug: 2,783 tests, 0 failures, 2 skipped.
- Note: the catalog file had a byte-order mark on its first line; Gradle failed to parse it in this checkout. Removed it.
- Note: the shared test helper runs in the .codex worktree, so it does not test the branch checked out in another worktree. Use a copy with the path changed (scratchpad/run-tests-here.ps1).

## Overnight run (items 2 to 5)

- Item 2, accessibility: raised the search clear button, chat options, reply action buttons and version arrows from 36 or 40 dp to 48 dp (5a794ae). Scanned icon-only buttons; the remaining contentDescription = null uses sit beside visible text. Contrast is already covered by ThemeContrastTest. Codex is auditing the sheets and settings screens for the same two problems in a separate worktree; its result will be reviewed before it is merged.
- Item 3, robustness: existing tests already cover 401, 429, 500 and other provider errors (RelayErrorClassifierTest, ErrorWordingTest), photo overflow (ImageOverflowTest, PhotoReadingPlanTest), large history and restore (ConversationLargeHistoryTest, ChatViewModelPersistenceAndRetryTest). No new code this run. Airplane mode, process death and rotation on a real device were not re-run tonight.
- Item 4, performance on the emulator (debug build, demo data): cold start m start -W 2,052 to 2,069 ms over three runs. Scroll over 25 swipes: 811 frames, 3.95% janky, p50 7 ms, p90 17 ms, p99 61 ms. Baseline profile not added: it needs a generation module and a device run, which is too much for an unattended pass. Logged for later.
- Item 5, copy: no "AI-powered", no exclamation marks in string resources or UI code. No change needed.
- Codex: codex exec works with model id gpt-6.3-astra. The label "GPT 6.3 Astra" is rejected for ChatGPT accounts ("not supported when using Codex with a ChatGPT account"). Codex is not run on the default login; only -m gpt-6.3-astra was used. Login, config and automations were not touched.
- Phone R3CY10BKWKP was not listed by adb during this run. Phone checks were skipped, as before.

## Codex accessibility audit (blocked, then covered by hand)

- codex exec -m gpt-6.3-astra -s workspace-write could not run any command on this PC. The Windows sandbox failed to lock C:\Users\Hao Ran\.codex\.sandbox-bin (SetNamedSecurityInfoW ... 5), so the audit made no changes. Did not widen the sandbox or change Codex config. Fix needs the user: check the sandbox folder ACLs, or approve a run with full access.
- Audit done by hand instead: every IconButton under ui/ either uses the 48 dp default or is 48 dp now, and each icon-only button has a contentDescription or a string resource. No new changes needed.
- gh is not installed on this PC, so PR and CI status could not be checked from the shell. Install it or check the PR in the browser before the next push.

## Phone R3CY10BKWKP (needs you)

- adb now shows the phone as device (SM-S936W). It has io.github.orcaonmars.orbit (release) and com.hydrogen.ai (the debug applicationId) installed.
- Not installed: the debug build has the same applicationId as the com.hydrogen.ai already on the phone, so installing it would replace that app. The phone rules say to stop in that case. Nothing was installed, uninstalled or cleared.
- I took one read-only screenshot of the phone to check its state. It showed personal content, so I did not look further, and the copy on the phone's storage was deleted. Future checks should only inspect Orbit's own screens.
- To continue: uninstall or move the com.hydrogen.ai app yourself (you decide what happens to its data), or tell me to use another route. Then I can run the device checks.

## Launch video and phone checks (this round)

- Phone R3CY10BKWKP: USB debugging is on, and adb shows the phone as device. io.github.orcaonmars.orbit and com.hydrogen.ai are both installed. The debug build has the same applicationId as the installed com.hydrogen.ai, so installing it would replace that app. Stopped, as the rules say. Nothing was installed, uninstalled or cleared.
- Because of that, the phone checks (launch animation, haptics, predictive back, keyboard, 2x font, receipt batch) are not run, and the seeder is not available on the phone.
- New README screenshots from the phone: not taken. The release app holds his personal chats, and the demo seeder is only in the debug build.
- Contacts: not read. They are personal data and outside what the note asks for.
- Video: brag tools are reachable (Node 24, FFmpeg, 
px hyperframes). The v3 video is built from real phone screens, so it is not reused. Plan saved in docs/launch/. Waiting on demo screenshots.
- Codex: no new item this round. Its sandbox still can't run commands, so it can only do read-only text reviews.

## Phone R3CY10BKWKP: debug build installed (this round)

- Changed the debug applicationId to com.hydrogen.ai.debug (f5f51e1), so the debug build installs beside the older com.hydrogen.ai on the phone. The phone's com.hydrogen.ai and io.github.orcaonmars.orbit were not touched.
- Installed com.hydrogen.ai.debug on the phone with ANDROID_SERIAL set, so the emulator was not targeted. Tests: 2,788, 0 failures.
- Seeded the demo data in the debug app only, with the seeder broadcast. Captured the What's new sheet and the receipts chat, after checking the debug app was in focus each time. Nothing personal shows in the chat.
- SystemUI demo mode: sysui_demo_allowed is 1, but the Samsung status bar ignores the demo broadcasts, so it shows the live clock and Wi-Fi. For README shots, crop the status bar or find another demo method. Demo mode was enabled on the phone; I did not reset it, because it did nothing visible. Check it with: adb shell settings get global sysui_demo_allowed.
- Finding: the What's new sheet still shows "What's new in Orbit 1.0", with 1.0 notes. It is keyed to the version, and the version must not change. Update it with the 1.1 version bump.
- Not yet done on the phone: launch animation, haptics, predictive back, keyboard and composer, 2x font, big receipt batch. The launch video is still waiting on clean screenshots.

## Phone R3CY10BKWKP: uninstall and checks (this round)

- Uninstalled com.hydrogen.ai and io.github.orcaonmars.orbit from the phone, as confirmed. Both returned Success. Only com.hydrogen.ai.debug remains. Nothing else on the phone was touched.
- Checks on com.hydrogen.ai.debug (demo data):
  - Cold start: 461 ms (am start -W TotalTime).
  - Keyboard and composer: the composer rises above the keyboard and typed text shows. The draft was cleared afterwards.
  - Drawer and Back: Back closes the drawer and the chat stays in focus. The phone uses three-button navigation, so edge-swipe predictive back was not tested.
  - 2x font: the chat reflows without clipping. The model name is ellipsised, as intended.
- Not done: haptics (cannot be seen in a screenshot), the launch animation capture, a large receipt batch, and predictive back from the edge. Samsung ignores the demo-mode status bar.
- Not done yet: the simpler API key setup, the new README screenshots, and the launch video from the v3 plan. These are the next items.

## Round summary (autonomous run)

- Screenshots: phone captures of the demo chat and drawer, status bar and navigation bar cropped, in docs/screenshots/1.1-phone/. The README's answer shot now uses the phone capture (e1868df). Demo data only.
- Phone: I accidentally left the Orbit window and a different app (com.anthropic.aibo) came to the front during an Appearance tap. No capture was kept, and I didn't look past the focus check. Orbit's debug build was brought back to the front with am start.
- Key setup, not finished: RelaySettingsSheet already has provider cards, a key field, a "find models" browse and an Advanced toggle. What's left is a restructure of that 1,200-line sheet, the saved-connection list (switch, edit, delete) and migration, plus tests. I stopped before changing credential code without device checks.
- Launch video, not started on the final render: the brag plan is in docs/launch/. Hyperframes runs through npx (0.10.39). A render needs the demo screens only.
- Phone retest after the key change: not done, because the key change isn't done.

## Key setup: state after checking the screens (round 2)

- The editor already has the flow you asked for, in this order: 1. Connect (Server URL for presets that have one, plus the key), 2. Choose a model (Find models, search, pick), 3. Connect (Save and test connection). An Advanced settings fold already exists at the bottom.
- Gap: the Server URL field is in the main flow for Custom and self-hosted presets (LM Studio, Ollama, relay). It is required there, so I kept it visible. Hosted services already hide it.
- Gap: the sheet has no custom headers at all, so there is nothing to fold.
- The phone kept switching to other apps while I tried to open the provider screens, including a personal one. I stopped tapping and relaunched Orbit with am start. On-device checks of the key flow are waiting until the phone stays in Orbit. No real key was pasted and no provider call was made.
- Next: pick the Advanced-fold change and the saved-connections checks once the phone is stable, and keep each change behind a JVM test.

## Launch video and key setup check (latest round)
- Launch video built with ffmpeg from demo screenshots only: `docs/launch/orbit-launch.mp4` (20 s, 1080x1920). Frames checked; captions fit.
- Key setup: the editor already follows the requested order (connect, choose a model, save and test). Extras sit behind "Advanced settings". No code change made without a device check.
- Phone: focus moved to another app again (`com.anthropic.aibo`) before the retest. Phone checks skipped; no taps or captures taken there.
- Next: phone retest if Orbit is in focus, then the polish pass.

## Phone retest on the key setup (debug build, Orbit in focus)
- Brought `com.hydrogen.ai.debug` to the front with `am start`; checked focus before each tap and capture.
- Checked on device, without entering a key or contacting any provider: Models sheet, "Add or manage providers" (saved connection and service list), the Google Gemini setup screen (key field with Paste, "Remember API key on this device", model list, "Find models for this key", "Save and test connection", "Save and close").
- Observed: the connect, choose-model, connect order matches the request. Extras stay behind "Advanced settings".
- Observed, not fixed: the chat showed "Long chat: the oldest message is no longer sent". It is a real notice in the UI, not a crash. Worth a copy review in the polish pass.
- Phone returned to the Claude Duet launch screen with a launcher intent at the end.
- Nothing uninstalled, no data cleared, no photos or personal content touched.

## Handoff (top of this file is the summary)
- Done this round: launch video (`docs/launch/orbit-launch.mp4`), phone retest of the key setup, notes.
- Not done: polish pass. The weakest item seen on device is the long-chat notice copy above.

## Copy and polish pass (emulator and JVM, not the phone)
- Long-chat notice reworded in the context meter and preflight banner: "Long chat: the oldest message isn't sent to this model. It stays in the chat." (plural form to match). Tests updated; the preflight test now checks the new wording.
- Provider picker empty state: "No services match. Choose Custom to add a different server." (was "connect another compatible endpoint").
- Checked and left as is: the generic error strings are already consistent ("Something went wrong on this phone. Your message is saved; tap Retry."); no exclamation marks in UI strings.
- Verified by JVM tests (2,788 run, 0 failures, 2 skipped) and debug lint (exit 0). The long-chat notice was not seen on screen in this pass.
- Not reviewed on screen: the emulator sweep of every screen. Remaining weak spots to look at: "Reasoning / response token budget" label (jargon), and the chat's "Answers can be wrong" footer, which is fine but unchecked on small screens.

## Polish sweep (emulator, debug build)

Emulator only (`emulator-5554`, 320x640 dp). The phone was not touched. Each screen was checked by screenshot and UI dump; the helper refuses any foreground app other than the debug build.

Before and after:
- Settings rows: subtitles cut off with "..." ("Your name and response instr...", "Connect a service, add an API ..."). After: two lines, full text. Onboarding service rows wrap the same way (the "Any OpenAI-compatible base URL" line was cut).
- Reasoning label for services that cap reply length: "Reasoning / response token budget" and "Budget: X" / "Completion budget" are now "Reply length limit", "Length: X" and "Reply length". The footnote says "limits how long each reply can be, including any hidden thinking". The request note reads "Asked for a reply limit of N tokens" (was "N token budget"). Chip detail: "Up to N tokens per reply".
- Checked, left as is: empty chat ("Good evening", prompt cards), drawer empty state ("No chats yet", New chat), Models sheet, provider list and its empty search ("No services match. Choose Custom to add a different server."), Memory sheet and its empty state, Appearance sheet with live preview, the "Answers can be wrong" footer (two centred lines at 320 dp, nothing clipped), and the long-chat notice on one line.
- Left on purpose: wide Markdown tables scroll sideways at 320 dp (by design, `MarkdownMessage.kt`). The clipped right edge is the scroll cue.
- Not checked on screen: the reply-length menu for a service that caps length (needs a service that uses that route; covered by the copy change and the JVM tests only).

Checks:
- Full JVM: 2,788 tests, 0 failures, 2 skipped (same hardware-only skips as before). `lintDebug`: BUILD SUCCESSFUL, exit 0.
- Build uses JDK 21 from `C:\Users\Hao Ran\.jdks\jdk-21.0.13+9`. The PyCharm JBR has no `jlink`, so it cannot build here.

Not done this round:
- Commits and push: done. Two commits (`039c9cd`, `ce3ae41`) pushed fast-forward to `codex/orbit-1.1` (`4b9af25..ce3ae41`), no force. The earlier commit attempt was refused by the automatic permission check; the user then asked for the commit explicitly.
- Left alone: the other worktree that has `codex/orbit-1.1` checked out (`.codex/worktrees/orbit-1.1/Orbit`) is now behind origin. Pull there before continuing in it.
- README screenshots: not refreshed. The changed screens (Settings rows and the reply-length label) are not in the README set, and the README's Models sheet shot did not change.
- Launch video and brag plan: unchanged.

## Voice and repo pass (emulator, debug build)

- Voice: `docs/VOICE.md` defines the rules and a word list. Copy rewritten in `strings.xml` and the first-run, provider and chat-error lines it touches. Apostrophes escaped (the build fails without it).
- Verified: JVM 2,788 tests, 0 failures, 2 skipped; `lintDebug` and `assembleDebug` pass. Emulator at 320 dp: Settings subtitles and chat screens checked.
- Not re-checked on screen: the onboarding copy (the emulator has a model connected, so the first-run text is not shown) and the long-chat notice, which is pinned by tests and left as is.
- README rewritten: demo GIF (`docs/launch/orbit-demo.gif`, from the launch video), three Shields badges, plain pitch, three-step install, detail in BUILDING.md.
- Contributor files: CONTRIBUTING.md (plain), bug and feature issue templates, `docs/GOOD-FIRST-ISSUES.md` (5 ideas), `docs/REPO-SETTINGS.md` (draft description and 20 topics, not applied).
- Done: demo GIF and `docs/social-preview.png` rebuilt from clean emulator captures (first run, drawer, demo chat) at 960x1920, then the emulator size and density were reset. The banner has the emulator's status-bar overlay in the top corners; retake if that matters for the upload.
- Done: first-run copy checked on screen after clearing the debug app's data on the emulator (not the phone): 'Pick a service to start' and 'Any OpenAI-compatible server'.

## Banner and Settings naming (this round)

- Banner rebuilt from the same clean captures with the top 120 px (status bar) cropped off; `docs/social-preview.png` committed.
- "Orbit Desktop" and "PC Companion" are not the same feature, so they are not merged. "Orbit Desktop" is the debug-only desktop preview (`src/debug/.../desktop`). "PC Companion" is the release pairing for the Python app. The desktop preview's own hint says "Keep using PC Companion for the Python app."
- Not renamed yet: renaming "PC Companion" to "Orbit Desktop" would give two entries with one name in the debug build. Waiting on the owner's choice of label for the Python app.
