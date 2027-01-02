# Building and testing Pagoda

Run the commands below from the repository root.

## Toolchain

| Item | Version |
| --- | --- |
| JDK | 21 (a full JDK with `javac` and `jlink`). CI and releases use Eclipse Temurin 21.0.13+9 |
| Gradle | 9.6.0, selected by the included Wrapper |
| Android Gradle Plugin | 9.5.3 |
| Kotlin | 2.4.21 |
| Compile and target SDK | Android 16 (API 36) |
| Build Tools | 36.0.0 |
| Minimum Android version | Android 8.0 (API 26) |

Java bytecode targets Java 17. The JDK runs the build.

Install the Android SDK from [developer.android.com/studio](https://developer.android.com/studio), or with the
command-line tools:

```sh
sdkmanager "platform-tools" "platforms;android-36" "build-tools;36.0.0"
sdkmanager --licenses
```

Set `JAVA_HOME` to the JDK and `ANDROID_HOME` to the SDK folder. You can also put `sdk.dir=/absolute/path/to/sdk` in
`local.properties`. That file is ignored by git, so it stays on your machine.

**Windows note:** some JDKs, such as the JetBrains Runtime that ships with PyCharm, lack `jlink.exe`. The build then
fails with `jlink executable ... does not exist`. Use a full JDK 21. Check that `bin\jlink.exe` exists in the JDK folder.

## Build

```sh
bash gradlew :app:assembleDebug
```

On Windows, run `.\gradlew.bat :app:assembleDebug` in PowerShell. For the commands below, replace
`./gradlew` with `.\gradlew.bat` on Windows or `bash gradlew` on macOS and Linux.

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`. It is signed with the Android debug key and has the
application ID `io.github.orcaonmars.orbit.debug`, so it installs next to the released app.

## Test and check

Before you open a pull request, run:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The JVM tests use synthetic fixtures and need no provider keys. Results are in
`app/build/test-results/testDebugUnitTest/`. To summarize them, including skipped tests:

```sh
python3 .github/scripts/check_test_results.py app/build/test-results/testDebugUnitTest
```

Lint results are in `app/build/reports/lint-results-debug.html`.

A full clean verification, matching CI, is:

```sh
./gradlew --no-build-cache --max-workers=2 --continue --console=plain \
  :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
```

The release build without signing variables produces `app/build/outputs/apk/release/app-release-unsigned.apk`, with
the application ID `io.github.orcaonmars.orbit`.

Two companion tests skip unless you point them at the external Pagoda PC Companion sources. See
[Companion interop tests](#companion-interop-tests).

## Screen tests

Run the 28 phone views on the JVM in both themes at font scales 1.0 and 1.3.

```sh
./gradlew :app:testDebugUnitTest --tests '*.ScreenGoldenTest'
python3 .github/scripts/check_screen_goldens.py app
```

Review the PNGs in `app/build/reports/screen-goldens/` or the Android verification artifact.
After an intentional change, copy the matching digest line into
`app/src/testDebug/resources/screen-goldens.sha256` and attach the images to the pull request.
Each digest covers the image size and every pixel.

## App pictures

The README, page, store and social preview pictures are drawn from the real screens, with made-up chats and a fixed clock.
After a change to a screen, draw them again with Python 3.9 or newer. No phone or emulator is needed:

```sh
python scripts/capture_screens.py
```

Add `--check` to compare without changing a file. Add `--demo` for the README's ten-second demo instead; it needs ffmpeg. Add
`--export-fares <new folder>` to save the 200 made-up train tickets for a recording. The normal test run leaves these drawings out. Another computer or
Android runtime may smooth edges a little differently, so commit only pictures whose screen really changed.

## Reproducible release builds

The same commit gives the same unsigned release APK, byte for byte. To check it with Python 3.10 or newer and Git:

```sh
python scripts/reproducible_build.py
```

This clones the current commit into two temporary folders, builds each with its own Gradle home and no shared build
cache, and compares the two APKs. Both builds use the commit time in `SOURCE_DATE_EPOCH`. The check rejects
local build paths and timestamps that differ from the Android packager's fixed time. The byte comparison also
checks the order of entries. If the files differ, it lists the differences. Uncommitted changes are left out. It
downloads Gradle and the libraries again, so expect it to take 10 minutes or more. Use the exact JDK listed under
[Toolchain](#toolchain).

To compare a published APK with your own build, make a fresh clone, check out the commit it was released from, and build
it without signing variables. Then leave the signature out of the comparison:

```sh
python scripts/reproducible_build.py compare --ignore-signature Pagoda-Android-X.Y.Z.apk app/build/outputs/apk/release/app-release-unsigned.apk
```

This does not check who signed the file; use `apksigner` for [that](#3-check-the-signature). Releases before 1.2.0 came
before this setup and are not expected to match.

## Device tests

These tests run on an Android emulator with fake keys and a fake server on the emulator's loopback address. They clear
the debug app's data, so they refuse to run on a physical phone. Use a disposable emulator. If more than one device is
connected, set `ANDROID_SERIAL` to the emulator first.

| Task | What it checks |
| --- | --- |
| `:app:photoFlowDeviceTest` | Reading 40 photos in parts, Stop, Retry, and the final answer |
| `:app:photoCancelDeviceTest` | Stopping during the first part leaves nothing else read or answered |
| `:app:securityDeviceTest` | FileProvider access, key hiding, and PDF import limits |
| `:app:pdfExportDeviceTest` | PDF and Word files of a reply with formulas, diagrams, a chart, code, a long table and Chinese text, then a 10-slide PowerPoint file and a 3-sheet Excel file with formulas |
| `:app:diagramDeviceTest` | Diagrams and charts in the real WebView, the full-screen view, and that no network request leaves the page |
| `:app:visualDeviceTest` | Interactive visuals in the real WebView, and that no script, frame or call gets out of one |

Run each one on its own, for example:

```powershell
$env:ANDROID_SERIAL = "emulator-5554"
.\gradlew.bat :app:securityDeviceTest
```

Each task writes a JSON receipt under the debug app's files folder and prints a pass marker. Screenshots and
accessibility dumps are saved there when a check fails.

## Phone and PC link

For the steps a user follows, see [pairing](PAIRING.md).

- The [phone link](https://github.com/orcaonmars/orbit-desktop/blob/main/docs/PROTOCOL.md) uses Noise IK for authentication and ZXing to read QR codes. The link uses TCP, normally on
  port 18813. The phone checks the pinned PC key and its own device ID before it saves the pairing in Android
  Keystore-backed storage. Only one PC is saved at a time. The app stores no task history or pairing code with the key.
  **Delete all local data** also removes the pairing.
- The phone accepts the server's flat event format and the nested format in the protocol document. A gap in the event
  sequence triggers a fresh snapshot. Before a decision, the app checks a fresh copy of the step against the preview
  on screen. Protocol v1 has no atomic preview hash, so the PC must still reject obsolete steps.
- Unit tests cover the protocol with a test vector and a loopback responder:
  `bash gradlew :app:testDebugUnitTest --tests '*Desk*'`.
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

## Companion interop tests

`CompanionInteropTest` runs the real Pagoda PC Companion in a throwaway local process. It needs three environment
variables: `ORBIT_INTEROP_PYTHON` (the interpreter), `ORBIT_INTEROP_HARNESS` (the harness script), and
`ORBIT_INTEROP_AGENT_DIR` (the companion source folder). Without them, the two tests skip. CI reports those skips
explicitly. Use a disposable state folder, and never point these tests at a personal companion installation.

```sh
./gradlew :app:testDebugUnitTest --rerun-tasks --tests 'com.hydrogen.ai.companion.CompanionInteropTest'
```

## Signing a release

Releases are signed APKs published on GitHub Releases. You need your own signing key, and every update must use the
same key. Otherwise Android refuses to install it over the previous version.

### 1. Create the key once

Run this in PowerShell and choose the password when asked:

```powershell
.\scripts\New-OrbitSigningKey.ps1
```

The script creates a PKCS12 key outside the repository (by default `%USERPROFILE%\OrbitSigning\orbit-release.p12`) and
writes its public SHA-256 fingerprint to `orbit-release-fingerprint.txt` next to it. It never overwrites an existing key.
Back up the key file and its password. If you lose either, you cannot publish updates that existing installs accept.

Do not commit key files, passwords, or `keystore.properties`. The `.gitignore` blocks common key file types, but keep
keys outside the project folder anyway.

### 2. Build the signed APK

Set the three variables in the same PowerShell window that runs the build:

```powershell
$env:ORBIT_SIGNING_STORE = "$env:USERPROFILE\OrbitSigning\orbit-release.p12"
$env:ORBIT_SIGNING_ALIAS = 'orbit'
$secure = Read-Host 'Signing key password' -AsSecureString
$env:ORBIT_SIGNING_PASS = [Runtime.InteropServices.Marshal]::PtrToStringBSTR(
    [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure))
.\gradlew.bat --console=plain :app:assembleRelease
Remove-Item Env:ORBIT_SIGNING_PASS
```

The output is `app/build/outputs/apk/release/app-release.apk`. If only some of the three variables are set, the build
stops instead of producing an unsigned file by mistake. You can put the store path and alias in the user-level
`~/.gradle/gradle.properties` as `orbit.signing.store` and `orbit.signing.alias`. The password is read only from the
environment.

### 3. Check the signature

Use `apksigner` from the SDK build tools, and compare the certificate digest with `orbit-release-fingerprint.txt`:

```powershell
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --print-certs app\build\outputs\apk\release\app-release.apk
```

### 4. Publish

Before each release:

- Raise `versionCode` and `versionName` in `app/build.gradle.kts`. Android will not install a lower version over a
  higher one.
- Run `python .github/scripts/store_text.py` to write the store's "what's new" text from `docs/RELEASE-NOTES.md`.
- Update `model/WhatsNew.kt` so the next update shows its own notes.
- Attach the signed APK to the GitHub release, and list its SHA-256 and the certificate's SHA-256 in the release notes.

### Publish from GitHub Actions

**Actions → Publish release → Run workflow** builds, signs and publishes a release in one manual run. It never runs on a
push or pull request. Set three repository secrets first, in **Settings → Secrets and variables → Actions**:

- `ORBIT_SIGNING_KEY_BASE64`: the key file from step 1, as base64 (`[Convert]::ToBase64String([IO.File]::ReadAllBytes($path))`)
- `ORBIT_SIGNING_ALIAS`: the key alias, such as `orbit`
- `ORBIT_SIGNING_PASS`: the key password

The job that reads them runs in the `release` environment. To have every run wait for your approval, open **Settings →
Environments → release**, add yourself as a required reviewer and allow only the `main` branch. The secrets can then move there.

Enter the `versionName` from `app/build.gradle.kts` (for example `1.2.0`). The run stops before building if a secret is
missing, the version differs or tag `vX.Y.Z` exists. It also stops if `verify`, `reproducible-release` or `emulator` has not passed on
that commit (**Run CI on this commit first**), so it doesn't run the tests again. It builds the release APK with the key, which exists only for that job. The run stops if the APK isn't signed with the same certificate as earlier releases. A
separate job attests the APK and `SHA256SUMS.txt` and checks both with `gh attestation verify`. The run then creates release
**Pagoda for Android X.Y.Z** with tag `vX.Y.Z` on the selected commit, with notes from `.github/release-notes-template.md`.

Check **Build and attest a test APK** for a dry run. It uses a throwaway key, never gets the signing secrets, and makes no tag or
release. Its attestations are public and permanent, like those of a release.

## Continuous integration

[`.github/workflows/android.yml`](../.github/workflows/android.yml) runs on `main`, pull requests and manual
dispatch. It uses read-only repository permission and no provider or signing secrets. It runs the JVM tests, lint,
debug assembly and unsigned release assembly, then uploads test and lint reports with APK checksums. The
`reproducible-release` job also runs the [reproducible build check](#reproducible-release-builds).

[`android-device.yml`](../.github/workflows/android-device.yml) runs the device tests on an emulator, then times five cold launches of
the release build, signed with a throwaway key. A pull request that changes only documentation or store text skips it. `main` never does,
because a release needs it. [`codeql.yml`](../.github/workflows/codeql.yml) looks for security problems.
