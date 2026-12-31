# Contributing to Orbit for Android

Start with a [good first issue](docs/GOOD-FIRST-ISSUES.md). Check the existing
conversation before you begin, and follow the [code of conduct](CODE_OF_CONDUCT.md). For a bigger change, open a
[feature request](https://github.com/orcaonmars/Orbit/issues/new/choose) first
and describe the problem in a sentence or two.

## Run it locally

1. Fork Orbit and create a branch from the latest `main`.
2. Set up [JDK 21 and the Android SDK](docs/BUILDING.md#toolchain). From the
   repository root, run:

   ```sh
   bash gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
   ```

   On Windows use `.\gradlew.bat` instead of `bash gradlew`.
   [Build and test details](docs/BUILDING.md) include the expected optional skips.
3. To run one class while editing, use
   `bash gradlew :app:testDebugUnitTest --tests '*StudioMemorySearchTest'`.
   These JVM tests need no phone, model account or live keys.

## Make one focused change

- Match the surrounding Kotlin and Compose code. Reuse theme tokens, existing
  dependencies and [Orbit’s writing style](docs/VOICE.md).
- Show the problem in a test before fixing it. For layout, exercise a 320 dp
  window with 200% text, keyboard focus, high contrast and reduced motion.
  Distinguish simulated checks from device checks.
- Use synthetic data. Never include credentials, private chats, pairing codes,
  personal paths or identifying screenshots in a patch, issue or log.
- Don’t add tracking or send data to a service the person didn’t select.
- For the [landing page source](docs/index.html), check local assets and links with
  `python3 scripts/check-pages.py`. Check narrow and wide layouts and the
  video controls. Use only approved sample media.

## Open a pull request

Link the issue, explain the change and list the checks you actually ran.
For a screen change, show before and after with demo data. Keep each pull
request small and let Android verification finish. No signing or release step
is needed.

Orbit is licensed under [AGPL-3.0](LICENSE). Outside contributors agree to a short [CLA](CLA.md): you keep your
copyright, and Orcaonmars may relicense your contribution. After you open a pull request, a comment asks you to
reply with one sentence.

A new blank issue can start with `Bug:`, `Feature:` or `Question:` to pick a label.
The forms already label their reports. Unmarked titles are left for a maintainer.
