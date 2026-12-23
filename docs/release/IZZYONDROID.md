# Android store submission notes

**Decision, 20 December 2026:** Do not submit this build to IzzyOnDroid. Prepare F-Droid for later review, not as an approved listing. For now, use [GitHub Releases](https://github.com/orcaonmars/Orbit/releases) or [Obtainium](../GETTING-STARTED.md).

## IzzyOnDroid: policy prevents inclusion

Orbit offers both self-hosted models and [built-in connections to major hosted language-model services](../PROVIDERS.md). IzzyOnDroid's [inclusion policy, including its AI section](https://izzyondroid.org/docs/general/AppInclusionPolicy/#ai-policy), rejects front ends that integrate with those services. Choosing a local server does not remove the integrations from the app. The policy also has separate code-provenance requirements. A small APK, permissive license or complete listing cannot override either rule.

**Submission disposition (owner copy):** “We are not requesting inclusion of the current Orbit Android app. It integrates with major hosted language-model services and also supports self-hosted servers.” Reassess only if the published policy or the product genuinely changes. Describe the actual integrations and provenance at that time.

## F-Droid: conditional candidate

- The app is [MIT licensed](https://github.com/orcaonmars/Orbit/blob/main/LICENSE). Users can connect their own compatible server without a hosted-service account; a model server is required, but no key needs to be supplied to the packager. Selected messages and attachments go to the configured server. Optional commercial providers should be disclosed for **NonFreeNet** review. [Maid's listing](https://f-droid.org/en/packages/com.danemadsen.maid/) is a precedent for disclosure, not a decision about Orbit.
- F-Droid [normally expects six months of active public development](https://f-droid.org/en/docs/Inclusion_Policy/#quality-control). The current GitHub repository was created on 13 December 2026. By that date alone, the six-month point is 13 June 2027 if public development continues. Earlier verifiable public work or an applicable exception (for example, evidence of actual users) should be documented. An APK download counter alone does not establish that.
- Reviewers assess the exact source, all dependencies and anti-features. The publisher's signed GitHub APK is **not** a replacement for F-Droid's source build. If requesting distribution under the publisher's signing key, follow F-Droid's [reproducible builds procedure](https://f-droid.org/en/docs/Reproducible_Builds/).

## What was checked

| Artifact | Package/version | Bytes | SHA-256 |
| --- | --- | ---: | --- |
| [Published 1.1.0 APK](https://github.com/orcaonmars/Orbit/releases/tag/v1.1.0), signature verified | `io.github.orcaonmars.orbit`, 12 | 2,599,884 | `e30f54b59e4e719f7e1a4bd3478be7d69992ec70c1cf3c4a2c0e8ceb1bbc1e0b` |
| Local **unsigned** 1.2.0 candidate from [the reviewed source](https://github.com/orcaonmars/Orbit/commit/b00bff2e87a6f727ed7225d480b87a405f1c35d4), not a release checksum | same ID, 14 | 3,796,477 | `7ec072760adfe7ddb996f8f0bd1855d449a9bcd5e80bd1c3be2f81d40608f575` |

- The candidate targets Android 15 (API 35) and requires Android 8 (API 26). Manifest permissions cover network/connectivity, foreground data sync and connected-device work, notifications, microphone, and the app's non-exported receiver guard. It does not request ad-ID or package-install permission.
- The resolved release runtime graph contained **111 distinct module/version pairs** (constraints excluded). Their published POMs, including inherited declarations, identify 110 as Apache-2.0 and one as MIT. The APK includes the SIL Open Font Licenses for Geist and Instrument Serif. Its only native library was AndroidX graphics-path, packaged for four ABIs. This inventory describes runtime contents, not every build/test tool or the license of an external model.
- Compared 4,594 defined DEX classes and those 111 coordinates with 446 code and 102 Gradle signature patterns from the [F-Droid SUSS database](https://fdroid.gitlab.io/fdroid-suss/suss.json) dated 10 November 2026 (SHA-256 `a0dbbdf0dd77fb48d6043627cd07fe7a62c268f01979c0315e99e2434631d49e`). No matches were found. This was a local static comparison, not an official store scan: obfuscation and previously unknown code can escape signatures. No APK was uploaded to a scanner. It does not audit the provider a user chooses.
- **Repeat build:** Two separate checkouts of the same source tree produced byte-identical unsigned APKs (compared with `cmp`; SHA-256 above). The second build used offline dependencies and disabled the Gradle build cache. Both used one Linux host, Temurin 21, Gradle 9.6.0, SDK 35 and Build Tools 36.0.0; neither had signing credentials. The embedded version-control metadata in these worktrees did not identify a Git revision. This is a same-toolchain repeat, **not** proof that an independently built final tag matches the publisher’s signed APK.

To repeat the basic artifact checks, run the commands below from the tagged checkout with JDK 21 and the [documented SDK](../BUILDING.md). Use a clean environment without signing configuration for the first build. Replace `published.apk` with the downloaded, signed asset; do not put release credentials into a review environment.

```sh
bash gradlew :app:assembleRelease
bash gradlew :app:dependencies --configuration releaseRuntimeClasspath
sha256sum app/build/outputs/apk/release/app-release-unsigned.apk published.apk
"$ANDROID_HOME/build-tools/36.0.0/aapt2" dump badging published.apk
"$ANDROID_HOME/build-tools/36.0.0/apksigner" verify --print-certs published.apk
```

## Owner checklist after publication

1. Use the real [published release](https://github.com/orcaonmars/Orbit/releases) and its matching source tag/commit. Follow [BUILDING](../BUILDING.md), check the SHA-256 and `apksigner verify --print-certs` against the independently retained signing certificate. Confirm application ID, version code and permissions again. Do not substitute the unsigned checksum above.
2. Re-run the runtime inventory and current F-Droid source/binary scans on the tagged source and delivered APK. Investigate every match. Check that a clean build in an independent environment gives the expected unsigned payload; use the official verification procedure for any upstream-signed distribution. Keep signing keys private.
3. Review the [bilingual listing assets](https://github.com/orcaonmars/Orbit/pull/196/files) with the tagged app: titles, descriptions, version-code changelogs, launcher icon, and two screenshots per locale. The screens show native Compose chat and settings, rendered in English and Simplified Chinese with fictional local data. No personal conversations or credentials are depicted. See the [Fastlane layout reference](https://izzyondroid.org/docs/general/Fastlane/).
4. If eligibility is evidenced, follow the [F-Droid submission instructions](https://f-droid.org/en/docs/Submitting_to_F-Droid_Quick_Start_Guide/). Only the owner submits. No listing, release, tag or upstream-signed verification is implied by this file.

**F-Droid request draft** (replace bracketed fields with verified facts before sending):

> Please consider Orbit for Android (`io.github.orcaonmars.orbit`), an MIT-licensed native chat client. Users can connect their own model server or choose a hosted provider; messages and selected attachments are sent to that server. Please review the optional proprietary services for NonFreeNet. Source and issue tracker: https://github.com/orcaonmars/Orbit. Release: [published tag URL and commit]. APK: [signed asset URL and SHA-256]. Public maintenance or exception evidence: [link]. The repository carries English and Simplified Chinese Fastlane metadata. Build from the tagged source using the checked-in Gradle wrapper and the toolchain in docs/BUILDING.md; no provider credentials are needed. [Independent build/scan evidence and any outstanding discrepancies.]
