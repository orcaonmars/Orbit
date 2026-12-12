# Building and verifying Orbit

These commands build the checked-out source. They do not download a published APK or approve it for release.
Run commands from the repository root; record `git rev-parse HEAD` and `git status --porcelain` with results.

## Toolchain

| Input | Repository setting |
| --- | --- |
| JDK used for development/CI | 21 (record the exact vendor and patch with `java -version`) |
| Gradle runtime | 9.1.0, selected by the checked-in Wrapper |
| Android Gradle plugin | 9.0.1 |
| Kotlin plugins | 2.3.20 |
| Android platform | `platforms;android-35` (compile and target SDK 35) |
| Android Build Tools | `build-tools;36.0.0`, the AGP 9.0 default |
| Minimum Android device | API 26 / Android 8.0 |
| Report accounting | Python 3, standard library only |

JVM bytecode targets Java 17. JDK 21 runs the build. AGP's [compatibility table](https://developer.android.com/build/releases/agp-9-0-0-release-notes#compatibility)
defines the Gradle and Build Tools requirements.

Install Android Studio or Android SDK Command-Line Tools from [Android Developers](https://developer.android.com/studio).
Set `JAVA_HOME` to JDK 21 and `ANDROID_HOME` to your SDK directory. Add the SDK command-line tools and
`platform-tools` directories to your path. Alternatively, put `sdk.dir=/absolute/path/to/sdk` in the ignored
`local.properties` file. Do not commit machine-specific paths.

The command-line tools distributed with this build environment support:

```sh
sdkmanager "platform-tools" "platforms;android-35" "build-tools;36.0.0"
sdkmanager --licenses
```

Review the licenses when prompted. Android Studio's SDK Manager can install the same packages. The current
[sdkmanager reference](https://developer.android.com/tools/sdkmanager) also documents its replacement Android CLI.

## Clean checkout

Clone the repository and check out the intended commit. Use the checked-in Wrapper, including its JAR. On
Linux/macOS, set `chmod +x gradlew` if your checkout did not preserve the executable bit. On Windows, substitute
`gradlew.bat` for `./gradlew` in the commands below.

```sh
./gradlew --version
./gradlew --no-build-cache --max-workers=2 --continue --console=plain \
  :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
python3 .github/scripts/check_test_results.py app/build/test-results/testDebugUnitTest
```

The initial build needs network access for the Gradle distribution and Maven dependencies. After provisioning
the full toolchain and required caches, `--offline` can be added for local verification. It cannot populate an empty
cache. JVM tests use synthetic fixtures; they do not require provider keys. No provider credentials belong in CI.

Outputs include:

- `app/build/outputs/apk/debug/app-debug.apk`: development certificate, app ID `com.hydrogen.ai`.
- `app/build/outputs/apk/release/app-release-unsigned.apk`: optimized, unsigned, app ID `io.github.orcaonmars.orbit`.
- `app/build/test-results/testDebugUnitTest/TEST-*.xml`: authoritative JVM case results, including skips.
- `app/build/reports/lint-results-debug.html`: Android lint report.

The debug ID installs beside the public app. It does not exercise a public-app upgrade. This configuration does
not sign release output by default.

## Signing a release

Orbit is published as a signed APK on GitHub Releases. To sign your own build, first create your own signing key.

### Create your signing key

Run `scripts/New-OrbitSigningKey.ps1` in PowerShell. It creates your own signing key, asks you to choose a password,
and saves the key outside the source tree. It stores no key or password in the repository. Keep the key file and its
password somewhere safe: if you lose either, you cannot publish updates that existing installs will accept. Never commit a key file, its
password or a `keystore.properties` file, and never put the password in a `gradle.properties` file. Every release
must be signed with the same key, or phones refuse it as an update.

There are two ways to sign:

- **Build-Android.ps1 (recommended):** `-ReleaseCandidate` with its signing parameters builds the unsigned APK,
  signs it with `apksigner` and stops unless the certificate matches the fingerprint you pass. Leave the variables
  below unset for this route, because the script expects the unsigned APK.
- **Gradle:** when all three variables below are set, `:app:assembleRelease` signs the APK itself and writes
  `app/build/outputs/apk/release/app-release.apk`.

| Variable | Value |
| --- | --- |
| `ORBIT_SIGNING_STORE` | Absolute path to the key file, for example `%USERPROFILE%\OrbitSigning\orbit-release.p12` |
| `ORBIT_SIGNING_ALIAS` | The key alias, `orbit` unless you chose another |
| `ORBIT_SIGNING_PASS` | The key password. Set it only in the window that runs the build. |

The path and alias can also go in the user-level `~/.gradle/gradle.properties` as `orbit.signing.store` and
`orbit.signing.alias`. The password is read only from the environment. If only some of the three are set, the
build stops instead of producing an unsigned file by mistake.

In PowerShell:

```powershell
$env:ORBIT_SIGNING_STORE = "$env:USERPROFILE\OrbitSigning\orbit-release.p12"
$env:ORBIT_SIGNING_ALIAS = 'orbit'
$secure = Read-Host 'Signing key password' -AsSecureString
$env:ORBIT_SIGNING_PASS = [Runtime.InteropServices.Marshal]::PtrToStringBSTR(
    [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure))
.\gradlew.bat --console=plain :app:assembleRelease
Remove-Item Env:ORBIT_SIGNING_PASS
```

The Gradle route does not compare the certificate for you. Before publishing, run
`apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk` from the SDK build tools and check
that its SHA-256 digest matches `orbit-release-fingerprint.txt`.

For each GitHub release, attach the signed APK and list its SHA-256 and the signing certificate's SHA-256 in the
release notes, so people can check what they install. Raise `versionCode` for every release, because Android will
not install a lower version over a higher one, then rewrite `model/WhatsNew.kt` as the comment in
`app/build.gradle.kts` says.

## Companion tests

Two JVM tests use the real Orbit PC Companion in a throwaway loopback process:

- `com.hydrogen.ai.companion.CompanionInteropTest.overUsbThePhonePairsAndTalksToTheRealCompanion`
- `com.hydrogen.ai.companion.CompanionInteropTest.overWifiThePhonePairsWithAProofOnlyAndTalksToTheRealCompanion`

They use JUnit assumptions to skip unless `ORBIT_INTEROP_PYTHON`, `ORBIT_INTEROP_HARNESS` and
`ORBIT_INTEROP_AGENT_DIR` are configured. The companion source and `orbit_interop_companion.py` harness are
external to this repository. Use reviewed, compatible copies and a disposable state directory. Do not substitute
a mock and describe that as companion interoperability. The harness stops at a pending approval request and must
not connect to an existing personal Companion.

Once the three variables identify the interpreter, harness file and companion source directory, run:

```sh
./gradlew :app:testDebugUnitTest --rerun-tasks \
  --tests 'com.hydrogen.ai.companion.CompanionInteropTest'
```

Default CI explicitly allows only these two skipped IDs and reports them as unverified. Its result checker fails
on missing reports, failures, errors or other skips. A green CI run with these two skips is not a complete
companion regression run.

## Android instrumentation

For the debug-only coding client, see the [Orbit Desktop preview](DESKTOP-PREVIEW.md).
It adds Noise-Java and ZXing core to debug builds. The test-only loopback peer is shared by
`testDebug` and `androidTest`. Neither the peer nor those two dependencies ship in release builds.

Use an isolated emulator with no real keys, conversations or pairing state. The credential instrumentation
modifies and clears credential/pairing fixtures; do not run it on your everyday phone or profile.

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb -s <disposable-emulator> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <disposable-emulator> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <disposable-emulator> shell am instrument -w \
  com.hydrogen.ai.test/com.hydrogen.ai.CredentialStoreInstrumentation
```

Check the instrumentation result and explicit `ORBIT_CREDENTIAL_INSTRUMENTATION_PASS` marker; installing the
APK or a zero shell exit alone does not establish success. Record the check count, emulator/API, source commit,
APK SHA-256 and raw result. This runner checks credential/pairing storage. Keyboard, accessibility, UI and
lifecycle behavior need separate device evidence. This CI workflow does not run device tests.

The separate native accessibility regression uses no additional test libraries. Build its test APK with
`-Porbit.testRunner=com.hydrogen.ai.ReleaseUiInstrumentation`, then run
`adb -s <disposable-emulator> shell am instrument -w -r -e disposableSynthetic true com.hydrogen.ai.test/com.hydrogen.ai.ReleaseUiInstrumentation`.
It requires a debug emulator, overwrites synthetic chat/config fixtures, dismisses the real update sheet,
and asserts that a completed long reply exposes its final text in the accessibility tree. Never use a personal
profile. It also seeds a real owned PNG in a normal draft. The release-lead external device harness then
enters two chat-specific drafts, force-stops/relaunches with PID proof, verifies both texts and the unchanged
staged image, and removes the image through the real UI. Instrumentation PASS alone covers the label/seeded
preview, not those external process-kill steps. The default build still selects the credential runner.
Record the selected runner, both APK hashes and external draft-restart receipt.

For synthetic attachment imports, select `-Porbit.testRunner=com.hydrogen.ai.ReleaseAttachmentInstrumentation`
and run that component with the same `disposableSynthetic=true` flag. Its nine cases use the real Android
ContentResolver/FileProvider, image decoder, EXIF rotation and PDF renderer. A corrupt image may be retained as
original bytes but must be rejected by payload decoding before a request. PDF/DOCX malformed/oversize errors
are checked at import. The JSON receipt is `files/release-attachments.json` in the disposable target app. Five valid fixtures also
pass through the actual Android image payload loader/backend to a keyless loopback HTTP receiver. It checks
exact imported text, image counts/decodability, EXIF dimensions, correlation headers and response handling.
The malformed current PNG must fail in the client without an accepted HTTP connection. This verifies the
native import-to-request path, not a real provider or the file-picker UI. Receiver bodies/headers, sockets and
thread lifetimes are bounded; no new dependencies or permissions are required.

`ReleasePersistenceInstrumentation` is another optional runner. It measures a 2,000-chat/102,000-message
synthetic file on Android's actual heap, then verifies a byte-identical save/load/resave. Its native result is
`files/release-persistence.json`; do not substitute a host-JVM run for this measurement or raise the heap to
obtain a pass. The fixture is removed afterwards and requires the same disposable-debug-emulator flag.

`PhotoFlowInstrumentation` checks reading a large photo set in parts through the real UI, against a keyless fake
OpenAI-compatible server on the emulator's loopback. Run it with one command, on an emulator only:

```
.\gradlew.bat :app:photoFlowDeviceTest
```

The task installs the debug app and test APK, refuses any device that isn't an emulator, clears the debug app's
data, and runs the test. With more than one device connected, set `ANDROID_SERIAL` to the emulator's serial first.
It stages 40 photos on an 8-per-message connection and checks the tray text, the "Reading photos 1 to 20 of 40"
and "21 to 40" labels with a moving progress bar, that Stop then Retry reads only the second part again, that no
request carries more than 8 images, and that the answer arrives with notes from both parts. The receipt is
`files/photo-flow.json`; on failure, screenshots and node dumps (`photo-flow-*.png`, `photo-flow-*-nodes.txt`) are
in the same folder.

`SecurityDeviceInstrumentation` checks three security fixes on the device, with fake keys and a fake server on the
emulator's loopback only. Run it with one command, on an emulator only:

```
$env:ANDROID_SERIAL = "emulator-5554"
.\gradlew.bat :app:securityDeviceTest
```

Like the photo flow task, it installs the debug app and test APK, refuses any device that isn't an emulator, clears
the debug app's data, and runs the test. Run it on its own, not in the same Gradle command as `photoFlowDeviceTest`:
each task installs its own test runner. It checks:

- **FileProvider:** Orbit's provider is not exported and refuses paths outside `cache/camera` and `cache/documents`;
  the share guard refuses Orbit's own authority in every spelling (case, user name, port, trailing dot, escapes) for
  both the development and released app IDs, and still accepts other apps' providers; sharing Orbit's own camera and
  PDF cache files into the running app, together with a photo the test puts in the gallery, attaches only the
  gallery photo (the gallery control needs Android 10 or later).
- **Keys:** a fake server refuses every key and repeats it in its error. Four fake keys (one with no known shape and
  three shaped like real services) go through the real router for the OpenAI-compatible and Anthropic connections
  (chat with and without streaming, health check, model list) and Google's model list; none of the results holds the
  key. Google chat and health always go to Google's own address, so they stay covered by the JVM test only.
- **PDFs:** a file of about 1.5 MB made of many compressed parts, which would expand past a gigabyte without the
  48 MB budget, imports in under 30 seconds as its first page's text, marked partial, without reading parts past the
  budget; a file over 16 MB is read up to 16 MB and marked partial; a 20-page scanned PDF stages 8 page images.

The receipt is `files/security-device.json`; for a failed check, a screenshot and node dump
(`security-device-*.png`, `security-device-*-nodes.txt`) are in the same folder.

### Search controls and citations

On a fresh disposable API 35 emulator, build both debug APKs with
`-Porbit.testRunner=com.hydrogen.ai.WebSearchInstrumentation`. Install both on that emulator using the
commands above, then run the following command.

```sh
adb -s <disposable-emulator> shell am instrument -w -e disposableSynthetic true \
  com.hydrogen.ai.test/com.hydrogen.ai.WebSearchInstrumentation
```

Look for `ORBIT_WEB_SEARCH_PASS`. The runner writes a synthetic chat and provider settings, checks that
an old Google preference cannot grant OpenAI search permission, exercises Cancel, Allow and opt-out,
and expands a list of safe citations. It leaves screenshots and accessibility dumps under
`files/web-search-*`. It never enters a key, sends a prompt or opens a browser. JVM fixtures cover tool
selection, JSON and streaming responses, failed searches, malformed annotations, cancellation and photo isolation.
Testing against real providers is a separate step that needs your own key.

## Reproducibility and CI

The Wrapper pins the Gradle distribution SHA-256 to
`a17ddd85a26b6a7f5ddb71ff8b05fc5104c0202c6e64782429790c933686c806`.
The checked-in bootstrap JAR SHA-256 is
`381dff8aa434499aa93bc25572b049c8c586a67faff2c02f375e4f23e17e49de`, listed for Gradle 4.6 in the official
[checksum reference](https://gradle.org/release-checksums/#4.6); the selected runtime is still Gradle 9.1.0.
CI verifies that bootstrap hash before executing it. Review and update this check when intentionally replacing
the Wrapper JAR. [Distribution verification](https://docs.gradle.org/9.1.0/userguide/gradle_wrapper.html#sec:verification)
checks a new distribution download; it does not revalidate an already populated local cache.

[Android CI](../.github/workflows/android.yml) uses read-only repository permission, full action commit SHAs,
no persisted checkout credentials and no provider or signing secrets. It runs JVM tests, lint, debug assembly and
optimized unsigned release assembly on push, pull request and manual dispatch. Reports record the tested commit,
tool versions, APK hashes and skipped cases. Actions upload build reports, not a production release.

Versioned build inputs make a build repeatable; byte-identical APKs have not been established. JDK patch versions,
the hosted runner image, platform-tools revisions, dependency caches, timestamps and development certificates can
vary. Compare clean builds on recorded environments before making a reproducible-binary claim. There is no
dependency lockfile or complete dependency checksum inventory in this build.

## Release evidence checklist

Before calling a build ready, obtain independent review of its exact commits and retain:

- Clean-tree proof, complete build commands, test XML totals and every skipped test ID/reason.
- Lint/debug/optimized unsigned release results on that commit and SHA-256 for each APK.
- Device instrumentation, interruption/cancel/recovery, keyboard/IME and accessibility evidence on the same build.
- Real-provider coverage, physical-device and upgrade results, with incomplete routes clearly documented.
- Reviewed screenshots, changelog, dependency/license checks and resolution of outstanding release holds.
- Maintainer approval for production signing, final certificate/hash checks, beta feedback and publication.

This checklist records required evidence. It does not assert that those checks have been completed.

## Normal draft persistence

Normal unsent text and staged-file references use a separate, streamed atomic snapshot, `orbit_drafts.json`,
so typing does not rewrite a large chat history. Its total encoded size is bounded at 4 MiB. Failed or oversized
writes preserve the previous snapshot and show a save notice. Damaged originals are copied once by content
hash. Newer-schema or oversized originals remain read-only until recovery or confirmed privacy deletion.
Temporary drafts and active unsubmitted edits are excluded; the unrelated draft parked before editing is kept.
Chat exports do not include unsent drafts. Pending user-message IDs bridge a send into durable history, so
restart can recover input after a failed history save without duplicating a send already written to history.
No recovered input is sent automatically. Delete all local data clears draft primary/recovery/temp files under
the same draft-write lock; late input/import callbacks are ignored during deletion.
