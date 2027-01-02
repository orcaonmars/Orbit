# Pagoda design system

Pagoda on Android and [Pagoda Desktop](https://github.com/orcaonmars/orbit-desktop/blob/main/docs/DESIGN.md) share one look: Schibsted Grotesk for all text, Commit Mono for code, one mark, a dark theme first and one accent, Signal. This page records the rules the Android code already follows, so new screens match. The values live in `ui/theme`; use the tokens, not raw numbers.

We aim for restraint: few sizes, quiet surfaces, one accent, and copy that says what happens.

## Guardrails

The guardrails and tokens come first when they differ from a later section. Code that still differs moves to them step by step.

1. One accent, one job: the single primary action, links, focus ring, progress, and the logo dot. Never selection, tabs, icons, section marks, eyebrows or decoration.
2. Color means state. Warning, error and success always come with an icon and a word. No color-only dots. Nothing blinks.
3. Colors only from theme tokens. No raw hex outside theme files. No #000 except Midnight. No gradients, glow, blur, glass, grids or starfields. Allowed: the composer fade and the code-scroll edge fade.
4. Two typefaces: the UI face and one mono. Weights 400/500/600. Mono only for code, numbers and telemetry. No serif titles, italic accent words or all-caps eyebrows.
5. Sizes only from tokens: type scale, space, radius, icon sizes, widths. Child radius <= parent.
6. No card unless it holds an interaction. Never nest cards. No icon tiles on section headers. At most one primary button per screen or section.
7. Android uses OrbitDialog, OrbitTextField, OrbitButton, OrbitSnackbarHost, OrbitIndicator, OrbitListRow, OrbitSearchField, OrbitDivider. Never AlertDialog, OutlinedTextField, Toast, CircularProgressIndicator or raw icon dp sizes outside ui/components and ui/theme. Desktop uses the single .primary/.secondary, input and .modal rules.
8. Icons from the app's own set. No sparkle, robot, rocket, emoji, or stock orbit icon as the logo. The orbit motif is one tilted hairline ellipse with one dot: logo, thinking indicator, and at most one empty state.
9. Motion: keyboard and 100+/day actions don't animate. Routine UI <= 200 ms, transform and opacity only, ease-out. Standard springs (damping 0.9) for routine UI; hero spring only for send, reply finished, Fleet task done, first run done. Honor reduced motion and the in-app setting. Never block input. Never transition: all.
10. Every view designs empty, loading (nothing under 1 s, then the orbit dot; elapsed time after 3 s), error (what happened + a fix button, input kept) and long-run (step list + elapsed time, never a fake percent) states.
11. Copy: verb + object buttons, never "OK". Sentence case. No time-of-day greeting, no "Still up?", no "we" voice, no exclamation marks, no em dashes, no "seamless", "powerful", "unleash". One noun per concept: model (what you chat with), provider (who hosts it), assistant (saved persona). Strings over 120 characters need a Details disclosure. Whole interpolated strings, never glued fragments. Curly apostrophes.
12. Every visual PR shows before/after screenshots, dark and light. Text >= 4.5:1, control borders >= 3:1, checked by test.

## Shared tokens

The same values on Android and desktop.

```text
Night (default for new installs; never change a saved choice):
 bg #111315, sidebar #15181B, surface #1B1E22, raised #202428, surface2 and bubble #272B30, code #0C0E10,
 line #343A40 (dividers only), fieldLine #6E747B (borders of inputs and controls, >=3:1 on every surface),
 text #ECEEF0, textReading #DCDFE3 (long replies), muted #A6ADB4, faint #8E959D, scrim #080A0C at 68%.
Paper (light): bg #F6F7F8, sidebar #EFF1F3, surface/raised #FFFFFF, surface2/bubble #ECEEF0, code #F1F3F5, line #DADDE1,
 fieldLine #7B828A, text and textReading #15181B, muted #4A5158, faint #5F666E, scrim #15181B at 38%.
Midnight (OLED option): bg #000000, sidebar #0B0C0D, surface #111315, raised #15181B, surface2 #1B1E22, line #2A2F34, Night text tiers.
State (Night / Paper): negative #FF8A80 / #B3261E, positive #6FCF8E / #2F6B3A. Warning: orange, #FF9548 / #A34A00, because amber is the accent. Always with an icon and a word.
Changed lines (Night / Paper), behind text-colored words: diffAdd #213A2B / #DAFBE1, diffRemove #4A221D / #FFEBE9. Keep the + and -.
Accent: Signal (Night #FFC53D, hover #FFD36B, on-accent #111315; Paper text #8A5A00, fill #FFC53D with a 1px #8A5A00 edge, on-accent #15181B).
Type scale (size/line, weight): caption 12/16 400; label 13/18 500; UI 14/20 desktop, 15/21 Android, 400; reading 16/26 400;
 subtitle 16/22 500 (Android titleSmall); title 18/24 600 (-0.01em); large title 20/26 600 (Android titleLarge);
 headline 24/30 600 (-0.015em); display 32/38 desktop, 34/40 Android, 600 (-0.02em), first run only; code 13/20.
 Weights 400/500/600 only. Tabular figures for numbers (CSS font-variant-numeric: tabular-nums; Compose fontFeatureSettings "tnum").
Space: 2, 4, 8, 12, 16, 20, 24, 32, 48. No new uses of 6.
Radius: small 6 (inline code, tags, kbd); control 10 (buttons, inputs, rows, notices, snackbar); card 16 (cards, menus, popovers, tiles);
 panel 20 (dialogs, composer, sheet tops, side panels); pill (chips, segment tracks); circle (avatars, Send). Child radius <= parent.
Icons: the apps' own sets only, 24 grid, 1.75 stroke; sizes 16, 20, 24.
Elevation: lighter surface + 1px line hairline. Shadows only on desktop menus, popovers, dialogs:
 0 1px 0 rgba(0,0,0,.12), 0 2px 3px rgba(0,0,0,.12), 0 6px 12px rgba(0,0,0,.08).
Desktop z-index: --z-bar 10, --z-popover 20, --z-scrim 21, --z-overlay 30, --z-toast 40.
Wide screens (from 840 dp wide and 480 dp tall, more with larger text): the chat list, and the task list of a paired PC, stay open in a 320 dp pane. What is chosen shows beside it, at most as wide as the chat column.
Motion durations: instant 0, tap 100, follow 128, enter 150, panel 200, sheet 300, cycle 1200 ms. Exits about 70% of enter.
Easing: default cubic-bezier(.22,.75,.24,1); strong out (.23,1,.32,1); move (.2,0,0,1); exit (.3,0,1,1); drawer (.32,.72,0,1).
Springs (Compose spring(dampingRatio, stiffness)): fast 0.9/1400, default 0.9/700, slow 0.9/300; effects 1.0/3800, 1600, 800;
 hero 0.8/380 (send bubble, first-run mark only).
CSS --ease-spring: linear(0, 0.043, 0.142, 0.265, 0.392, 0.51, 0.615, 0.704, 0.776, 0.835, 0.88, 0.915, 0.941, 0.961, 0.974, 0.984, 0.991, 0.995, 1)
CSS --ease-spring-hero (410ms): linear(0, 0.078, 0.246, 0.433, 0.604, 0.744, 0.848, 0.92, 0.967, 0.994, 1.008, 1.014, 1.015, 1.013, 1.011, 1.008, 1.005, 1.003, 1)
 Wrap linear() in @supports with a cubic-bezier fallback; transform only.
```

## Type

| Role | Style | Size / line |
| --- | --- | --- |
| Page titles | `displaySmall`, `headlineMedium`, `headlineSmall`, `titleLarge` (600) | 34, 28, 24, 20 sp |
| Section titles | `titleMedium` (600), `titleSmall` (500) | 18/24, 16/22 |
| Reply text | `bodyLarge` | 16/26 |
| Interface text | `bodyMedium` | 15/21 |
| Labels and small headings | `labelMedium` (500) | 13/18 |
| Meta and captions | `bodySmall` | 12/16 |
| Code | `OrbitCodeStyle`, Commit Mono | 13.5/20 |

Three weights only: 400, 500, 600. `labelLarge` and `labelSmall` belong to stock Material components; screens don't use them (`ThemeTokenTest`). Large titles are 600, never a second typeface.

## Space

`OrbitTheme.space`: 2, 4, 8, 12, 16, 20, 24, 32, 48 dp. Screen edges are 16 dp; rows inside a card are 12 dp apart; a card's padding is 16 dp. 2 dp is for nudges inside a control. A few old places still use 6; new ones don't. Tap targets are at least 48 dp (`touch`), list rows 56 dp (`row`). `OrbitTheme.width` caps a column: 420 dp for text to read, 560 for a dialog, 640 for a settings page, 720 for the chat.

## Shape

`OrbitTheme.shapes`: 6 dp for small details, 10 dp for controls, 16 dp for cards, 20 dp for panels, the composer, sheet tops and the drawer, pill for chips. These match the desktop's 6, 10, 16 and 20 px. Your own message bubble keeps one sharp 6 dp corner so it reads as yours. Photo thumbnails use 10 dp.

## Colour and elevation

One accent per theme; a new install has Signal (`#FFC53D`). Amber is too light to read on Paper, so text there is `#8A5A00`, and a fill has an edge in that color (`accentEdge`). Tide, Sun, Nebula, Ember, Glacier and the wallpaper color are the other choices. A phone updated from 1.1 or older keeps the accent it showed. The accent marks the single primary action on a screen (send, save), links, progress and focus. Selection, new chat, avatars and secondary buttons stay neutral: a step up in surface and full-strength text. The accent is never a background for a whole card. Surfaces step up by lightness (`bg`, `surface`, `surface2`, `raised`), not by shadow. Only sheets, menus and dialogs float.

## The mark

One logo everywhere: a C that reads as a speech bubble, with a flat dot in its opening. It is flat: the text color with the dot in the accent. The launcher, the splash and the web page use the default accent (`orbit_mark_dot`), the app uses the chosen one, and where Android draws the icon itself it is one tint. The launcher tile is plain `#111315`. In the app use `OrbitMark` beside a title and `OrbitIndicator` beside a reply. While Pagoda works, the indicator becomes one dot travelling a hairline ellipse tilted 20 degrees, once every 1200 ms with no glow; with reduced motion the dot stays still beside "Thinking". The Stop button and the voice screen use the same C and dot as a thin line. `BrandMarkTest` keeps the copies and the store icons in step.

## Icons

`OrbitIcons`: one original outline family on a 24 dp grid with 1.75 dp rounded strokes. Every icon in the app comes from it; there is no Material icon set. One symbol per idea, the same everywhere (copy is always `Copy`, a disclosure is always a chevron). Draw a new icon in the same style rather than borrowing one.

## Composer

From the left: + (camera, photos, files, saved prompts), thinking and web search. On the right: voice chat, only while nothing is waiting to be sent, then the mic, which dictates into the message box, then the accent button. The tray above shows four photos and one tile for the rest. A paste over 1,000 characters or 20 lines becomes a card with its first words and its length; a tap turns it back into words. The accent button is Send, or Stop while a reply is on its way, and never anything else.

Voice chat takes the place of the message box with one 64 dp bar: the ring with its one action, what Pagoda is doing, Mute and End. The chat stays readable, your words appear above the bar until they are a message, and replies stream into the chat. Opening a page or changing a message ends it, so the microphone is never on unseen. "Full-screen voice chat" in Appearance brings back the large ring over the chat (`AppearancePrefs.VOICE_FULL_SCREEN`).

What you write during a reply gets its own Send button beside Stop. It waits in a strip above the message box and goes when the reply has finished, one message per reply; a long press sends it now. The strip shows three messages with Edit, Remove and Send now, then how many more. After Stop, a failure or a restart, nothing goes until you tap.

## Motion

`OrbitTheme.motion`: 100 ms for taps, 150 ms for things that enter, 200 ms for panels, with one easing curve. Springs only for things the finger moves and for what rises into place; they are calm (`spatial()`), and only the message you send settles with a little more life (`arrival()`). Reduced motion turns all of it into an instant change.

- Settings slides 24 dp and fades, in and out. The chat list slides 16 dp between all chats, a project and the archive.
- The start screen fades out while the first turn lifts in. Another version of a turn fades over the one it replaces. A new paragraph of a reply fades in once; code, tables and formulas appear at once.
- Words are shown at most once a frame, however fast they arrive (`StreamBuffer`). The list follows a reply until you scroll up, and again once you scroll back to within 60 dp of its end.
- Waiting for the first word shows nothing for a second, then the turning mark and "Thinking", and from three seconds how long it has been. Screen readers don't hear the seconds.
- A stopped reply keeps its words and says "Stopped". Continue adds the rest to the same reply; Try again starts over (`ContinuePolicy`).
- A picked suggestion shrinks slightly under the finger and its words fade into the message box.
- A page on its way out gets `Modifier.leaving`, so nobody can tap it or hear it. Read animated values inside `graphicsLayer {}`.

## Haptics

`OrbitHaptics.kt` holds every cue, and the Haptics switch silences them all. Use `Modifier.orbitToggle`, `Modifier.orbitChoice` and `OrbitFilterChip`, which play theirs by themselves.

- `lightTick()`: send, stop, copy, a picked suggestion, an opened chat, the menu button that opens the chat list, dictation and voice chat starting and ending.
- `toggled(on)` for switches, `segmentTick()` for one choice out of several. Both need Android 14; older phones stay still.
- `longPress()` for a long press.
- `confirm()` when a batch of photos or a run over a minute finishes on screen, `reject()` when a send or a run fails there. `reject()` needs Android 11.
- Screens never call `performHapticFeedback` themselves; `SharedComponentsSourceTest` checks this.
- Nothing on tokens, scrolling or typing.

## Copy

- Say what happens, in plain words. "Pair Pagoda Desktop", not "Connect your companion experience".
- Buttons are verbs: Save, Import, Try again. Never "OK".
- One word for one idea: a model is what you chat with, a provider hosts it, an assistant is saved instructions. The message box says "Message" and the model's name.
- One short sentence at a time. A string over 120 characters goes behind Details: use `OrbitNote`, or `details` on `OrbitDialog`, with a second string named `…_details`. What costs money, deletes or shares something stays in the first sentence. `CopyRulesSourceTest` checks the words, the buttons and the length.
- When you reword an error that is saved in chats, add the old English to `OlderCopy`, so older chats still read in the phone's language.
- Errors say what went wrong and what is safe: "Your message is saved; tap Try again."
- No filler: no "seamless", "powerful", "magic", "Oops", "Let's get started", no exclamation marks.
- No middle dots or arrows in app strings, except in the telemetry line under the newest reply: model, tokens, cost and time in Commit Mono 12, faint, with unknown parts left out; `CopyRulesSourceTest` checks this.
- Examples use demo data only.
- Screen readers hear each message once, in the phone's language. While a reply is being written they hear nothing new; when it ends they hear one line: ready, stopped, or failed and why.

## Screens

- Empty chat: the mark and the name of the model that will answer, then a dashed row for adding a stack of screenshots, up to two recent chats, and one line with the photo limit of the chosen provider. The assistant picker and the row for pairing Pagoda Desktop come last; hiding that row, or pairing once, moves it to the foot of the chat list. "Answers can be wrong" shows before a model is set up and in About, not under the message box. A limit on screen must come from the code that enforces it. Someone with no chats yet gets three short example questions instead of recent chats; a tap only fills the message box.
- First run: one filled button. It is the phone's own model when this phone can run one, otherwise "Get a free Gemini key" with its detail line under it. The other ways to start are three plain rows with muted icons: OpenRouter, a model on your PC and more providers. A new key is tested with one short message to the chosen model, with room for one token of reply; a server without a key is only asked for its models.
- A question from the PC fills the screen: what is asked, the folder, the risk, then the exact command or change. Run once and Don't run stay at the bottom, full width and in that order. Back decides nothing. The phone can allow one step, never a kind of step or full access. Tasks that wait for you come first in the list.
- Pagoda Desktop is the phone's one PC entry. Reading files on the PC is a part of it, called PC files, not a second pairing.
- A page over the chat, such as a form, a list or a preview, is an `OrbitPanel`; one question is an `OrbitDialog`. Entries in a panel are rows with a divider between them, not cards.
- What went wrong is an `OrbitProblem`: a mark in the state color and the words in full-strength text. Red words alone are not enough. `SharedComponentsSourceTest` checks this.
- A tool a model wants to use is asked about like a step from the PC: what it is, everything it would send in a code well, then Allow once, Always allow and Don't allow, full width and in that order.
- Suggested questions are quiet pills on `surface2` with full-strength text, no border and no accent.
- A long press on any message opens a sheet: its first three lines, then 48 dp rows, with Delete last after a line. Copy answers in its own row with a check. TalkBack has the same rows as actions on the message. Deleting asks first and says what goes with it.
- An open chat keeps room to read. When the window is short for its text size (568 dp at 200%, for example), the context note takes one row that opens on tap. A warning that the prompt may not fit is never shortened. A notice above the chat that is too long for its half of the space ends in "…" and opens on tap, but a notice with a button always shows all of its text above the button; a problem that just happened comes before standing hints.

## Review

Screenshots for design review are taken on a headless emulator at 1080 × 2400, 420 dpi, night mode, with the demo status bar. Before and after pairs go in the pull request.
