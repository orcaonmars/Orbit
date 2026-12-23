# Design review

## Formulas and diagrams

The release build before and after, on an emulator with demo chats, Paper beside Night. The JVM test runtime has no WebView, so
it can't draw the diagram.

| Screen | What changed |
| --- | --- |
| `math-reply` | LaTeX is drawn in the line or on its own row. Prices such as $5 stay text. |
| `diagram-reply` | A Mermaid block is drawn as a flowchart. **Show source** brings the code back, and Copy still copies it. |

## Tide accent

Real app UI drawn by Robolectric at 360 dp with demo chats, Paper beside Night.

| Screen | What changed |
| --- | --- |
| `tide-accent-reply`, `tide-accent-appearance` | The default accent is Tide, not Sun. Paper uses a darker Tide. Sun is second in the list. |

## First pass

Before and after captures from the design refinement pass, taken on a headless emulator at 1080 × 2400, 420 dpi, night mode.

| Screen | What changed |
| --- | --- |
| `android-profile-menu` | Memory had the star (which means a favourite elsewhere) and Personalization had the edit pencil. They now use a person and a new notebook icon. |
| `android-settings` | The settings search and the drawer's search share one filled, outlined field. The same two icons changed. |

## Geist titles

Real app UI drawn by Robolectric at 360 dp with demo chats, Paper beside Night.

| Screen | What changed |
| --- | --- |
| `geist-titles-empty`, `geist-titles-settings` | Greetings and page titles are Geist 600 at the same sizes, not Instrument Serif. |

## Pass 2

Same setup, with three demo chats and a local test model. `before` is main, `after` is this pass.

| Screen | What changed |
| --- | --- |
| `android-empty-pass2` | The four prompt cards are gone. In their place: a dashed row for adding a stack of screenshots, the three latest chats with how long ago each moved, and the Orbit Desktop row. The planet is 96 dp instead of 196 and the greeting is a size smaller. |
| `android-persona-pass2` | The selected assistant is a raised neutral chip instead of a peach one. |
| `android-drawer-pass2`, `android-profile-pass2` | The open chat and the profile avatar are neutral. Peach is left for the send button. |
| `android-settings-pass2` | The Orbit Desktop entry now lists PC files with pairing and tasks, instead of a separate file-link pairing. |
| `android-desktop-pass2` | The pairing panel is unchanged when no PC is paired. The PC files part only appears for a phone with an older file pairing, which a fresh emulator can't have, so it isn't shown here. |
| `site-pass2` (`-wide` at 1440 px, `-phone` at 390 px) | The landing page, checked against Linear and Raycast. The promo clip with its glowing gradient background and two-tone slogans is gone; three real phone screens lead instead, the new empty chat first. Section headings are short sans statements, the filler "Make it yours." section is folded into providers, Orbit Desktop has one short section, and only the top download button is peach. |
| `answer-image` | An answer shared as an image, in both themes. Code wraps, the table narrows and the long formula shrinks, so nothing is cut off. |
| `site-tide` (before on the left, after on the right) | The page title is Geist 600 instead of Instrument Serif, and the download button is Tide, like the app. |

## One logo

Real app UI drawn by Robolectric at 360 dp with demo chats, Paper beside Night.

| Screen | What changed |
| --- | --- |
| `one-logo-icons` | Top to bottom: launcher and themed icon, notification, Quick Settings tile, splash (Paper only), then the marks inside the app and on the voice screen. The dot is flat, and the plain rings and the notification's speech bubble became the C and dot. |
| `one-logo-reply` | The mark beside a reply. |

## One mic

Real app UI drawn by Robolectric at 360 dp with demo chats.

| Screen | What changed |
| --- | --- |
| `one-mic-composer` | The composer has one mic, for dictation, in Paper and Night. The accent button is always Send, so it is grey until there is something to send. |
| `one-mic-menu` | Voice chat moved to the + menu: Paper, Night, and the lower half at 200% text. |

## New empty chat

Real app UI drawn by Robolectric at 360 dp with demo chats: Paper, Night and 200% text.

| Screen | What changed |
| --- | --- |
| `new-empty-state` | The mark replaces the ringed planet and the filler question is gone. The screenshot stack comes first, then three recent chats, then one line with the photo limit of the chosen service. |

## First run

Real app UI drawn by Robolectric at 360 dp with no model set up.

| Screen | What changed |
| --- | --- |
| `first-run-setup` | Paper, Night and 200% text. Gemini comes first and says what it costs, then OpenRouter's free models, a model on your PC, and the other providers. |
| `first-run-steps` | Gemini setup, the same at 200% text, and the end of the example. Coming back from Google's page, Paste key is in view, with a note above it on how free chats may be used. The example says no model was used and ends with your own photos. |
| `update-question` | Paper, Night and 200% text, then Settings after a yes. Two equal buttons with nothing chosen. Settings has the same choice as a switch, and a newer version gets a row that opens the release page. |
| `crash-report` | After a crash, the next start shows the whole report. It names the error and the code, never the error message. GitHub and the mail app open with it filled in, and nothing is sent before that. |

## Demo captures

Every picture is drawn by `scripts/capture_screens.py` from the real screens, with made-up chats and a fixed clock.

| Screen | What changed |
| --- | --- |
| `demo-captures-screens` | New chat, reply, compare and import for the README and page, then the store pictures in English and Chinese. They show the mark, Geist titles, Tide and one mic, a different time for each recent chat, and "Demo Model" instead of a real model's name. |
| `demo-captures-banner` | The README banner and social preview: the real empty chat on one flat colour, with no phone frame, light streaks or planet. |
