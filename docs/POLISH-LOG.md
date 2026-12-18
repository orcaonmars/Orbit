# Polish log

## Discoverability pass — December 18, 2026

This is a six-area self-audit of repository presentation, **not a rerun of the 120-app study**. The study's weights, source revision and scoring code were not supplied. Its reported Orbit scores (Android 37, Desktop 40; flop mean 41, hit mean 72) cannot be independently reproduced or compared numerically with this rubric.

Each row is scored out of 5: 0 absent; 1 named; 2 linked; 3 explained with verified limits; 4 complete and evidenced; 5 independently reviewed and visually verified at both widths. Baseline is this pass's starting main commit: `10171984d082dc2b55f2d80b021194d7d3ff30db`. Scores below are draft until independent review.

| Area | Before | After draft | Evidence / remaining verification |
| --- | ---: | ---: | --- |
| Providers and offline | 2 | 4 | Every preset/compatible route named; offline prerequisites and USB/LAN distinction explicit. |
| Feature proof | 2 | 3 | Demo/comparison/Fleet assets preserved. New phone-task/result captures are still needed; no unlimited claim. |
| Documentation | 3 | 4 | Index, getting started, troubleshooting join provider, pairing and FAQ guides. |
| Second language | 3 | 4 | Natural Simplified Chinese README now carries provider/offline updates and top switch. |
| Install | 3 | 4 | Release vs current source is explicit. Obtainium instructions and conditional IzzyOnDroid instructions; no unverified listing claimed. |
| Trust and discovery | 3 | 4 | Licence preserved; badges, security entry, PR form, contribution and issue forms. Topics/homepage already correct. |
| **Total / 30** | **16** | **23** | Not the study's 0–100 score. |

### Claim checks

- Publisher remains Orcaonmars. No release, tag or application-code edit.
- Presets checked in `app/src/main/java/com/hydrogen/ai/model/ProviderPresets.kt`; guides name only actual routes, not every service a custom endpoint could theoretically reach.
- Licence remains MIT. API keys are entered in the app, not in documentation samples.
- On December 18 public GitHub metadata already showed accurate platform/model topics, Pages enabled and homepage `https://orcaonmars.github.io/Orbit/`. No setting was changed by this pass.
- Screenshots use existing repository demo assets. The fare animation is explicitly simulated. New screenshot proof is not invented for UI it does not show.
- Star history is an external chart, not a claim of popularity. Its service can be unavailable. The release badge may be unavailable before the owner's first release.

### Verification

Android validation is pending exact-head hosted JVM/lint/build CI; no local Android result is claimed. Exact-head hosted CI and final independent review remain required. Phone/desktop candidate visual captures remain blocked: provided Chromium launcher has no binary; development renderer download returned HTTP 403 and was stopped; Linux Electron exited before producing a frame under managed socket restrictions. Existing approved screenshots are preserved. This is not a completed visual sign-off.

## Design refinement, December 18

A refinement pass, not a redesign; the rules are now written down in [DESIGN.md](DESIGN.md), matched to Orbit Desktop.

- One search field style. Every search field, the drawer's included, is filled and outlined, with a placeholder in place of a floating label. The outline keeps the 3:1 edge inputs need; the label stays the field's accessible name.
- One symbol per idea. Memory had the star, which marks favourites elsewhere, and Personalization had the edit pencil. They now use a new notebook icon and the person icon, in the profile menu and in Settings.
- Copy. The empty chat no longer says "What's on your mind?". A new assistant's default greeting is "Hi, I'm Chef. What are we working on?", matching the desktop; assistants saved with the older greeting still count as using the default.
- The last "Orbit PC Companion" wording left the app in #161; that link is now called PC file sharing, and existing pairings keep working.
- Before and after images: [design-review](design-review/README.md).

## Design pass 2, December 18

The first refinement was too light; this pass removes the parts that read as a template.

- Empty chat. The four generic prompt cards are gone. The start screen now offers what only Orbit has: a row for adding a whole stack of screenshots, the last three chats to pick up, and Orbit Desktop. The planet is half the size and the greeting a size smaller.
- Peach is for the one primary action. The open chat in the drawer, the profile avatar, the selected assistant and icon tiles are neutral now.
- One PC entry. Reading files on the PC is part of Orbit Desktop, called PC files. Messages no longer talk about "PC file sharing" or "file pairing" as if it were a second PC.
- Site: checked against Linear and Raycast. The promo clip (glowing gradient, two-tone slogans) is replaced by three real phone screens, the new empty chat first (`showcase/start.png`); headings are short sans statements; the "Make it yours." filler is folded into providers; one peach button. The README keeps the fare GIF. The README's chat, compare and import shots show screens this pass didn't change, so they stay.
- Before and after images: [design-review](design-review/README.md#pass-2).
