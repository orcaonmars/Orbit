# Orbit design system

Orbit on Android and [Orbit Desktop](https://github.com/orcaonmars/orbit-desktop/blob/main/docs/DESIGN.md) share one look: Geist for all text, one mark, a dark theme first and one accent, Tide. This page records the rules the Android code already follows, so new screens match. The values live in `ui/theme`; use the tokens, not raw numbers.

We aim for the restraint of tools like Linear, Raycast, Arc and Things 3: few sizes, quiet surfaces, one accent, and copy that says what happens.

## Type

| Role | Style | Size / line |
| --- | --- | --- |
| Greeting and page titles | `displaySmall`, `headlineMedium`, `headlineSmall`, `titleLarge` (600) | 34, 28, 24, 20 sp |
| Section titles | `titleMedium` (600), `titleSmall` (500) | 18/24, 16/22 |
| Reply text | `bodyLarge` | 16/26 |
| Interface text | `bodyMedium`, `labelLarge` (500) | 15/21 |
| Secondary | `labelMedium` (500) | 13/17 |
| Meta and captions | `bodySmall`, `labelSmall` (500) | 12/17, 12/16 |
| Code | `OrbitCodeStyle`, Geist Mono | 13.5/20 |

Three weights only: 400, 500, 600. No letter spacing except the 0.1 sp on `labelSmall`. Large titles are 600, never a second typeface.

## Space

`OrbitTheme.space`: 2, 4, 6, 8, 12, 16, 20, 24, 32, 48 dp. Screen edges are 16 dp; rows inside a card are 12 dp apart; a card's padding is 16 dp. 2 and 6 dp are for nudges inside a control. Tap targets are at least 48 dp (`touch`), list rows 56 dp (`row`).

## Shape

`OrbitTheme.shapes`: 6 dp for small details, 8 and 10 dp for controls, 16 dp for cards, 20 dp for panels and the drawer, 28 dp for sheet tops, pill for chips. These match the desktop's 6, 10, 16 and 20 px. Your own message bubble keeps one sharp 6 dp corner so it reads as yours. Photo thumbnails use 14 dp.

## Colour and elevation

One accent per theme; the default is Tide (`#5FD0BF`), and Sun, the warm gold, is one of the other choices. Tide is too light to read on Paper, so there it is `#0F6B63` for text and `#0F766E` for fills. The accent marks the single primary action on a screen (send, save), links, progress and focus. Selection, new chat, avatars and secondary buttons stay neutral: a step up in surface and full-strength text. The accent is never a background for a whole card. Surfaces step up by lightness (`bg`, `surface`, `surface2`, `raised`), not by shadow. Only sheets, menus and dialogs float.

## The mark

One logo everywhere: a C that reads as a speech bubble, with a flat dot in its opening. The dot is amber (`orbit_mark_dot`) on the launcher, splash and web page, the accent inside the app, and one tint where Android draws the icon itself. In the app use `OrbitMark` beside a title and `OrbitIndicator` beside a reply; it turns as one piece while Orbit works. The Stop button and the voice screen use the same C and dot as a thin line. `BrandMarkTest` keeps the copies and the store icons in step. The ringed planet belongs to the empty chat only.

## Icons

`OrbitIcons`: one original outline family on a 24 dp grid with 1.75 dp rounded strokes. Every icon in the app comes from it; there is no Material icon set. One symbol per idea, the same everywhere (copy is always `Copy`, a disclosure is always a chevron). Draw a new icon in the same style rather than borrowing one.

## Composer

One mic: it dictates into the message box. Voice chat, photos, files and saved prompts are in the + menu. The accent button is Send, or Stop while a reply is on its way, and never anything else.

## Motion

`OrbitTheme.motion`: 100 ms for taps, 150 ms for things that enter, 200 ms for panels, with one easing curve. Springs only for things the finger moves. Reduced motion turns all of it into an instant change.

## Copy

- Say what happens, in plain words. "Pair Orbit Desktop", not "Connect your companion experience".
- Buttons are verbs: Save, Import, Try again. Not "OK" when a verb fits.
- Errors say what went wrong and what is safe: "Your message is saved; tap Try again."
- No filler: no "seamless", "powerful", "magic", "Oops", "Let's get started", no exclamation marks.
- No middle dots or arrows in app strings; `CopyRulesSourceTest` checks this.
- Examples use demo data only.
- Screen readers hear each message once, in the phone's language. While a reply is being written they hear nothing new; when it ends they hear one line: ready, stopped, or failed and why.

## Screens

- Empty chat: the mark and a quiet greeting, then a dashed row for adding a stack of screenshots, up to three recent chats, and one line with the photo limit of the chosen service. The assistant picker and the Orbit Desktop row come last. A limit on screen must come from the code that enforces it. No generic prompt cards.
- Orbit Desktop is the phone's one PC entry. Reading files on the PC is a part of it, called PC files, not a second pairing.
- An open chat keeps room to read. When the window is short for its text size (568 dp at 200%, for example), the "Answers can be wrong" reminder stays on the start screen only, and the context note takes one row that opens on tap. A warning that the prompt may not fit is never shortened. A notice above the chat that is too long for its half of the space ends in "…" and opens on tap, but a notice with a button always shows all of its text above the button; a problem that just happened comes before standing hints.

## Review

Screenshots for design review are taken on a headless emulator at 1080 × 2400, 420 dpi, night mode, with the demo status bar. Before and after pairs go in [design-review](design-review/).
