# Orbit / Totality · 12 December 2026

Branch `codex/launch-ad-totality` continues thread `01a26c25-4834-72b1-85e5-eba5e34dc7a1`. Base `779098a` contains the earlier 31-second masters. Implementation `d5dbb29ab884891de71d5d62e8c65c39af55d1f4` contains the revised masters, Android sample, tests, poster and transcript. The rejected receipts concept stays retired. No merge, tag or release was made.

[Product direction](../../ORBIT-VISION.md) · [Research](RESEARCH.md) · [Repository sample](REPOSITORIES.csv) · [Source credits and build instructions](film/README.md) · [Descriptive transcript](TRANSCRIPT.md)

## Deliveries

| Master | Size | SHA-256 | Proof |
| --- | ---: | --- | --- |
| [Portrait, 1080×1920](orbit-vertical.mp4?raw=true) | 10,031,574 bytes | `837166bde6dc196e477bd36f2ff17ba671944fae393b0b25072846466998632e` | [20 frames](proof/vertical.jpg) |
| [Wide, 1920×1080](orbit-wide.mp4?raw=true) | 11,488,307 bytes | `0cd5d485d47af3dfe6725c69d8d37e2dcc723f08aca1d776c70b1f057039c28d` | [20 frames](proof/wide.jpg) |

- Both video streams are 31.000 s, 1,860 frames at 60 fps, H.264, BT.709, yuv420p, with fast start. Stereo AAC is 48 kHz and 31.019 s including encoder padding. Both streams start at zero. FFmpeg decoded both masters in full with error checking. Both decoded audio tracks have SHA-256 `92812a8beeeaadb7bc0f556a50d53f55430fbdca20d88f1e8b890d02fd86dc2b`.
- The original and revised edits have identical decoded audio. The rebuilt source WAV preserves all original samples and adds 239 silent sample frames to reach exactly 1,488,000. FFmpeg measured −15.3 LUFS integrated, 6.1 LU range and −2.1 dBTP on both MP4s.
- Node 24.19.0, npm 11.17.0, Remotion 4.0.549. Offline dependency install, ESLint, TypeScript, poster, preview sheets, both renders and `npm run verify -- --sheets` passed. A second independent invocation of `npm run verify` returned the same hashes.

## Creative review

Reviewed 24 frames per original cut, generated 30 preview frames per revised cut, then inspected 20 proof and 24 additional transition frames from each delivered MP4. The numbered opening now matches the illustrated phases. The logo and counter retain contrast against the Sun. Opening cuts land at frames 42, 74 and 101 against measured accents. The shutter cue at 9.59 s leads into the corona at frame 578.

The scripted label spans the question, photo 147 and comparison. The first title precedes the first comparison action. Three later actions add one answer each. The amber period in “No tracking” becomes an eclipse leading to the Blender macro. Inspected the two still-to-motion boundaries at frames 1493/1494 and 1613/1614. Copy enters after the phone clears its space. The URL and provider-fee notice are fully visible from frame 1671 through 1859. The [poster](totality.jpg) now shows the task.

## Product verification

- With a limit of eight images and 2×2 grids, the tested reading ranges are 1–29, 30–58, 59–87, 88–116, 117–144, 145–172 and 173–200. The eight UI tiles show progress. The new fake-service test traces all 200 IDs through seven reading requests and verifies all 200 short notes in a separate answer request. Each of those eight requests carries eight image attachments. Other service limits, context budgets and retries can change the count and cost.
- Comparison uses the latest eligible completed turn on the same service. Four answers include the original, which remains the one used in later context. The Android dialog explains resending chat data and possible charges. The welcome sample is scripted, preserves its position across recreation, supports reduced motion and explains the request count without calling a service.
- Rebuilt the [exercise](../../ECLIPSE.md) separately. All 200 JPEG payloads, the contact sheet and the Sun texture matched the originals byte for byte. The archive has 200 unique 480×480 images. Only 147 lacks an orange partial phase. The nine film thumbnails match their ZIP entries.
- JDK 21.0.13+9, offline Gradle. `:app:assembleDebug`, `:app:testDebugUnitTest` with the filters below, and `:app:lintDebug` passed. XML reports total **165 tests across 18 suites, zero failures, errors or skips**. Lint reported 0 errors, 36 warnings and 3 hints, none in the four changed Kotlin files. Debug APK is 23,542,660 bytes with SHA-256 `f9bf0f09fa1a126e295503b9b4767fdf278a96724e7baf4a8c9618afb2c078d9`.

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest `
  --tests '*EclipseSampleTest' --tests '*PhotoReadingPlanTest' --tests '*PhotoBatchReaderTest' `
  --tests '*PreflightValidatorTest' --tests '*ImageOverflowTest' --tests '*CompareModelsPolicyTest' `
  --tests '*Orbit18ComparisonProfiles*' --tests '*Orbit15Onboarding*' --tests '*ManyPhotoRequestSizeTest' `
  --tests '*UnreadableHistoryPhotoTest' --tests '*ImagePayloadLoaderTest' --tests '*ImageEncodingRegressionTest' `
  --tests '*AttachmentPolicyRegressionTest' :app:lintDebug --offline --no-configuration-cache --console=plain --continue
```

## Publication checks still open

1. **Public checksum.** [Latest release](https://github.com/orcaonmars/Orbit/releases/latest) resolved to v1.1.0. The downloaded 2,599,884-byte APK matched the GitHub asset digest. Android Build Tools 35 verified its v2 signature, published certificate, package `io.github.orcaonmars.orbit`, version code 12 and minimum API 26. The release description’s APK hash is 63 characters, missing its final `b`. [The complete values](../../../RELEASE-NOTES.md#verify-orbit-110) are on this branch. The live description still needs correction by the release owner.
2. **Recording.** Commons lists Public Domain Mark 1.0. Its title and the Ogg title name Modena, while the artist tag names Orpheus. Resolve the conflicting performer and rights information before campaign use. Shutter and eclipse sources list CC0. The three bundled font notices are OFL 1.1. Exact source links and hashes are in the [film credits](film/README.md#recordings-and-rights).
3. **Playback and device.** Music timing and levels were checked from the decoded waveform and edit, without a full listening pass. Check playback on phone speakers and headphones. No physical-device run or live model inference was performed. The v1.1.0 source at `8ae3abe` has the batching and comparison policies, the earlier icon and no welcome sample. The [project page](../../../README.md) distinguishes the available APK from builds of this branch.
