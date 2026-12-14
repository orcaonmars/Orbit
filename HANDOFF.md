# Handoff

Where Orbit for Android stands after the December 2026 integration work. Nothing here has been tagged or published as a release.

## Merged

| PR | What it did |
| --- | --- |
| #33 | Motion: calm shared motion tokens, stable Markdown while a reply streams, reduced-motion support, and a test that holds the composer border to the tokens. |
| #34 | Icon: the new Orbit mark on the launcher icon, splash screen, themed icon and Quick Settings tile. |
| #35 | Fleet budgets: a PC fleet task's time budget shows on the phone (for example "2 h left"). The field is optional, so older desktop builds still work. |
| this PR | Polish from a screen sweep: a shorter OpenRouter line in the provider list, and a folder icon for Orbit PC Companion so it no longer shares the Orbit Desktop icon. |

## Checked by hand

Checked on an Android 14 emulator: welcome, the provider list, the Orbit Desktop pairing screen, the drawer, Settings and About.

The Orbit Desktop dialogs set a secure-window flag, so screenshots and screen recordings of it come out black. That's intended.

## What's left

- **Steering from the phone.** The desktop can add guidance to a running fleet task (desktop #31). The phone shows the task but can't send guidance yet. The bridge would need a `fleet.steer` call.
- **Release.** The version reads 1.2.0, but no tag or store build has been made. Release notes need a pass before one is.

## Building

See [docs/BUILDING.md](docs/BUILDING.md). Unit tests: `./gradlew testDebugUnitTest`. CI runs the `verify` check on every pull request.
