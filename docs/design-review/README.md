# Design review

Before and after captures from the design refinement pass, taken on a headless emulator at 1080 × 2400, 420 dpi, night mode.

| Screen | What changed |
| --- | --- |
| `android-profile-menu` | Memory had the star (which means a favourite elsewhere) and Personalization had the edit pencil. They now use a person and a new notebook icon. |
| `android-settings` | The settings search and the drawer's search share one filled, outlined field. The same two icons changed. |

## Pass 2

Same setup, with three demo chats and a local test model. `before` is main, `after` is this pass.

| Screen | What changed |
| --- | --- |
| `android-empty-pass2` | The four prompt cards are gone. In their place: a dashed row for adding a stack of screenshots, the three latest chats with how long ago each moved, and the Orbit Desktop row. The planet is 96 dp instead of 196 and the greeting is a size smaller. |
| `android-persona-pass2` | The selected assistant is a raised neutral chip instead of a peach one. |
| `android-drawer-pass2`, `android-profile-pass2` | The open chat and the profile avatar are neutral. Peach is left for the send button. |
| `android-settings-pass2` | The Orbit Desktop entry now lists PC files with pairing and tasks, instead of a separate file-link pairing. |
| `android-desktop-pass2` | The pairing panel is unchanged when no PC is paired. The PC files part only appears for a phone with an older file pairing, which a fresh emulator can't have, so it isn't shown here. |
