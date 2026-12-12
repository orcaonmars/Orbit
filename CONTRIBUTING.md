# Contributing to Orbit

Thanks for looking. Orbit is a small app, and the most useful help is a focused fix with a test. Reliability and clear error messages come before new features.

## Start here

1. Look at [good first issues](docs/GOOD-FIRST-ISSUES.md) or the open issues.
2. For a bigger change, open an issue first and say what problem it solves.
3. Keep one change per pull request.

## Build and test

Follow [docs/BUILDING.md](docs/BUILDING.md). Before you open a pull request, run:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

If you change layout, text on screen, keyboard, storage or sign-in, also check it on an emulator at 320 dp. Use test data and fake keys only.

## Code and copy

- Follow the Kotlin and Compose style already in the code.
- Don't add a dependency when the current libraries can do the job.
- Words in the app follow [docs/VOICE.md](docs/VOICE.md): short, plain, no hype.
- Every bug fix comes with a test that fails before the fix.
- If you change a string that a test checks, change the test in the same commit.

## Pull requests

- Describe what changed and why, in plain words.
- Say how you checked it (which tests, which screen).
- Keep commit messages short and in the present tense.

## Not accepted

- Keys, keystores, or anything with real personal data.
- Telemetry or analytics.
- Changes that send chats or photos anywhere other than the model the user picked.

## Questions

Open a discussion or an issue. Please don't send private details about your key or your chats.
