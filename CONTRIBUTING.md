# Contributing to Orbit

Orbit aims to make everyday AI conversations dependable and easy to use. Reliability, clear recovery paths,
accessibility and a consistent interface come before adding more features.

## Before changing code

Check existing issues and pull requests. For a larger feature, describe the user problem, existing alternatives
and a small way to measure improvement first. Keep fixes focused and preserve the app's visual identity.

Use a branch or isolated worktree. Follow the existing Kotlin and Compose conventions. Avoid new dependencies
when the current Android and Kotlin libraries can do the job.

## Build and verify

Follow [BUILDING.md](docs/BUILDING.md). Run the tests relevant to the change, then the full JVM suite, lint and
debug build before requesting integration. Run device checks when changing keyboard/IME behavior, accessibility,
layout, storage, credentials or lifecycle handling. Use disposable test data and synthetic keys.

Add a regression case that explains the failure. Keep its original assertion strong. If existing tests disagree,
document the intended contract and source evidence, then request independent review before changing expectations.
Report failures and skipped tests by name; a skipped check has not passed.

## Pull requests

Explain the concrete problem, the resulting behavior and how you verified it. Include:

- The source commit and relevant test commands, results and skipped test IDs.
- Before/after screenshots for visible changes, with light/dark themes and large text when relevant.
- Compatibility, migration and known limitations, including any checks you could not run.

Do not include keys, private conversations, signing material, local machine paths or unreviewed internal evidence.
Review logs and screenshots before attaching them. Discuss a suspected sensitive issue through the repository's
configured private reporting route if one is available; do not place sensitive details in a public issue.

Changes require independent review before integration. Publishing, production signing and release approval are
maintainer-controlled steps. A passing development workflow does not approve a release.

## Bug reports

Include the Orbit version, Android version, device or emulator, the steps to reproduce and what you expected.
Use fictional prompts or a minimal synthetic fixture. For provider issues, include the service and API format,
but remove credentials, private endpoints and conversation content.

Contributions are made under the project's [MIT license](LICENSE). Preserve third-party notices and attribution.
