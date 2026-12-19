# Photo 37 recording guide

Orcaonmars. The [edit](PLAN.md) ships with illustrated close-ups, fictional photos and a simulated reply. There are **no device recordings** in this delivery. Each letter in the Studio timeline is a separate drop-in take. Keep any illustration you need. The gallery and reduced-motion image always use the illustrated version.

## Run locally

Use Node 22.13 or newer, npm and a current FFmpeg installation with FFprobe, libx264, AAC, the palette filters, SSIM and drawtext on PATH. The first render downloads Remotion's Chrome Headless Shell. Run these commands from the Android repository.

```sh
cd docs/launch/film
npm ci --ignore-scripts
npm run lint
npm run render -- --proof
npm run dev
```

The proof stills are in `out/proof`. In Studio select `Photo37`, `Vertical` or `Loop`. [Composition.tsx](film/src/Composition.tsx) sets shot boundaries in frames. [Slot.tsx](film/src/Slot.tsx) controls replacements. [takes.json](film/src/takes.json) is the crop and timing list. The original [score](film/scripts/score.mjs), bundled type and site mark are prepared locally. Only the two films have sound.

## Make the demo data

1. Run `npm run fares` from `docs/launch/film`. The 200 fictional 800 × 1160 PNGs appear in `out/fares`. [The fare list](film/src/fares.ts) supplies both the printed tickets and the shortlist.
2. Use a clean demo device or profile. Bring over **only** `Fare 001.png` through `Fare 200.png`. Open a fresh chat in the [current Android source build](../GETTING-STARTED.md). Choose **Photos** from the attachment menu. Select in ascending filename order. Check the order in the tray. Different pickers can return a different order.
3. Use a supported vision connection with enough context and a 10-image effective request limit. The setting is **Maximum images per request**. Confirm the tray actually reports 200 photos in 5 rounds of 10 grids, up to 4 photos each. The phone may lower the limit. These 5 requests are in addition to the answer. Hosted requests may cost money. The [reading plan](../../app/src/main/java/com/hydrogen/ai/model/PhotoReadingPlan.kt) can vary with the connection and available memory.
4. Ask `Find the 3 cheapest train fares.` Check the result against the table below. A real model can miss a price, skip a source number or return a different answer. Keep the labeled illustration if the answer, links or order differ. Never cut a wrong reply into a correct one.
5. For E and F only, start a separate text task, `Plan a day in Lyon`, on a [paired Windows PC](../DESKTOP-PREVIEW.md#manage-fleet) with Fleet access. The script shows an example after 2 of 8 turns. Use a running task and send the note manually via **Add guidance**. No photo or chat is forwarded automatically. The PC keeps control of file approvals.

| Position | Input | Destination | Fare | Arrival |
| --- | --- | --- | --- | --- |
| 37 | Fare 037.png | Lyon | €17 | 14:00 |
| 98 | Fare 098.png | Nice | €21 | 15:20 |
| 164 | Fare 164.png | Paris | €26 | 18:05 |

## Recording slots

Crop to the relevant part of the interface. Use English, Night, Sun, Geist and the normal text scale. No device chrome, personal profile, status notifications, keys, pairing code, personal files or live account details. The contact sheet and the 3 enlarged previews are editorial illustrations. They stay outside the recording slots.

**Protected windows** may be blank in recordings. [PhotoInspector](../../app/src/main/java/com/hydrogen/ai/ui/PhotoInspector.kt) and [DesktopEntry](../../app/src/main/java/com/hydrogen/ai/desktop/DesktopEntry.kt) request secure windows. Leave D or E illustrated if capture is unavailable. Keep those protections enabled.

Prepare each file as a single silent H.264 video track at constant 60 fps, square pixels, upright, with the indicated frame count and crop. These dimensions are the minimum at the correct ratio. A larger proportional crop works. Trim or pad with Orbit's Night background (`#16181A`) without stretching text. Remove audio, filenames in view, private metadata and unrelated screens. Review the whole take before placing it in the ignored `film/public/recordings/` directory.

| Slot and filename | Pixels | Wide time | Frames | What to include |
| --- | --- | --- | --- | --- |
| A `a-draft.mp4` | 864 × 672 | 2.5–5.5 s | 180 | Stacked selection, count, cost notice, composer and send action. Finish the question early. Tap Send in the last 0.25 s. |
| B `b-reading.mp4` | 744 × 168 | 5.5–8 s | 150 | The ring and the changing reading label. Keep 30 frames each for 1–40, 41–80, 81–120, 121–160 and 161–200. Trim only waits. |
| C `c-answer.mp4` | 768 × 480 | 8–11 s | 180 | A completed reply with the correct 3 linked sources. Tap photo 37 half a second before the cut. End before the viewer opens. |
| D `d-viewer.mp4` | 672 × 864 | 11–13 s | 180 | Supply a steady 3 s hold on the viewer label and full Lyon ticket. The wide edit fits it into 2 s before the illustrated detail. Keep the price and arrival in view. |
| E `e-phone.mp4` | 864 × 720 | 14–17.5 s | 210 | Guidance on the running task. Enter `Start at the station at 14:00.` and tap Send in the last 0.25 s. |
| F `f-pc.mp4` | 864 × 624 | 17.5–21 s | 210 | The same task on Windows. Show the actual note under **Waiting for the next step**. Hold it so the viewer can compare. |

## Rebuild and review

Use `npm run render -- --proof --takes=A,B,F` to test just those replacements. Omit `--proof` for complete exports. The editor retimes each selected clip to its shot. The portrait uses 2.5 s each for A–D. The GIF uses 2 s each for A–C, then 2.5 s for D. Adjust cuts against [the sound cues](SOUND.md) if the real gestures differ. E and F appear in the wide film only. No file is selected merely because it exists. Keep `public` and `out` local. Never distribute a Studio bundle containing private footage.

Without flags the following sequence reproduces the illustrated campaign. Only the final command copies the reviewed files to their repository destinations.

```sh
npm run render
npm run review -- --sheets --all
npm run review -- --deliver
```

If memory is limited, use `npm run render -- --jobs=2`. `out/delivery` contains the seven exports. Review every file there before delivery. Check the first frame, each range, tap, source, note, end hold, GIF seam and portrait margins. Keep the demo disclosure. If a take changes the story, frame count, caption or the README description, retain the illustration until the whole edit agrees.

The review uses the uncompressed masters in `out/frames`. `--sheets` writes numbered changes and both ends of holds to `out/review`. `--all` includes every frame in order, 100 per sheet. Run `npm run review -- --tracked` to check the repository files against those same masters. See [the review record](REVIEW.md) for this cut.
