# Photo 37, second cut

Orcaonmars, 19 December 2026

[Watch the wide film](media/photo-37.mp4) with sound first. At 11.42 s the piano leaves room for a finger to touch a link. At 11.80 s the original fare fills the viewer. Only after the viewer is gone does the train move. That distinction matters. Orbit opens the source photo. The journey through the print belongs to the film.

## What changed after watching the first cut

- The opening gave away the cheapest fare. Now the view pulls back through two banks of 100 pictures and the entire set gathers into the attachment tray. The film spends its first close-up on the question. The second is the link that answers it.
- Repeated headings made the viewer read two things at once. The interface carries the question, source number and price. A single train travels through five windows while the reading label changes. The portrait edit goes from five windows to three shortlisted prints to one ticket.
- The first cut changed subjects as soon as the viewer found Lyon. The wide film now stays for the ride across the river. The sun becomes the dot in the supplied mark. The 14:00 arrival gets its own short film with the station clock running across the phone and PC shots.
- The repeated plucked figure and confirmation sounds obscured the pause at the link. The [piano performance and real trains](SOUND.md) give each cut a different pace. The last chord falls on the address in all three.
- The first silent recut jumped through the opening in steps. The new GIF keeps the pullback and gather, then holds on the source. The return to the opening is a direct cut from one print to many.

The [plan](PLAN.md) records the reference study, alternatives, feature limits and edit decisions. I checked the exports against it, the [Android design](../DESIGN.md) and [Desktop design](https://github.com/orcaonmars/orbit-desktop/blob/99fe07bdb19dcee2cd0792ed2d0b95d348692345/docs/DESIGN.md).

## Picture review

I watched all three encoded films with sound and checked the silent loop. I inspected every decoded frame in sequence across 33 contact sheets, including the holds. I enlarged the cuts, the loop seam and the frames with the greatest encoding differences. I also checked all four stills at export size. During revisions I corrected the bridge joins, the crop of the train windows, a change of camera direction in portrait and a strip of landscape above the arrival time in the follow-up.

| Cut | Frames, starting at 0 | Final checks |
| --- | --- | --- |
| Wide | 0–341 | The two lines get separate beats. The pictures converge on the attachment position. The count and cost notice clear the composer. The question is complete on the tighter cut. |
| Wide | 342–491 | Each reading range gets 30 frames. The train continues across the gaps between prints. The wait disclosure stays visible. |
| Wide | 492–905 | The three prices belong to the labeled simulated reply. The tap, viewer number, price and arrival agree. The ticket holds still for 3.3 s. |
| Wide | 906–1439 | The landscape starts at the printed crop. Track alongside the engine, pull back to the sun, then hold the mark and address for 2.8 s. |
| Portrait | 0–899 | The question, answer and fare each get their own vertical composition. The link and disclosures clear the reserved interface margins. The print opens vertically and closes on the same dot. |
| 14:00 | 0–659 | The punch lands on the rule. The person enters the time on Android. The note on the paired PC matches and waits for the next turn. |
| README | 0–199 | Each batch gets 8 frames. The ticket opens at 156 and holds through 199. The loop repeats indefinitely with no blank frame. |

The [layout checks](film/src/check-layout.ts) run during rendering. They check type, palette, text bounds, overlap, margins, shadows and copy. The [export checks](film/scripts/review.mjs) compare all 3,200 presentation timestamps and decoded frames with their lossless masters. Minimum structural similarity (SSIM) measures encoding fidelity. It does not judge the edit.

| Media | Size, rate and duration | Frames | Bytes | Minimum SSIM | Frame |
| --- | --- | ---: | ---: | ---: | ---: |
| [Photo 37](media/photo-37.mp4) | 1920 × 1080, 60 fps, 24 s | 1,440 | 18,469,211 | 0.993187 | 134 |
| [Portrait](media/photo-37-vertical.mp4) | 1080 × 1920, 60 fps, 15 s | 900 | 12,490,374 | 0.991852 | 45 |
| [14:00](media/14-00.mp4) | 1920 × 1080, 60 fps, 11 s | 660 | 3,056,127 | 0.997833 | 297 |
| [README GIF](../brand/photo-fares.gif) | 1280 × 640, 20 fps, 10 s | 200 | 4,509,274 | 0.999667 | 8 |

The [still alternative](../brand/photo-fares.png) shows the shortlist and original at 1280 × 640. The 1270 × 760 gallery shows [the set](media/01-set.png), [the source](media/02-source.png) and [the paired task](media/03-task.png). All four PNGs match their masters byte for byte.

## Sound

The films use BT.709 H.264 and 48 kHz stereo AAC. I checked the encoded piano entrances, paper, touches, train passes, punch and final decays against the [cue sheet](SOUND.md#cue-sheet). Around 37 points I compared decoded audio with the uncompressed stereo mix at the intended position and one video frame earlier and later. Every comparison was closest at the intended position.

| Film | Integrated loudness | True peak | Points checked |
| --- | ---: | ---: | ---: |
| Photo 37 | −16.4 LUFS | −2.6 dBTP | 15 |
| Portrait | −16.1 LUFS | −3.0 dBTP | 12 |
| 14:00 | −16.1 LUFS | −3.3 dBTP | 10 |

## Reproduction and handoff

- A clean install and a second render on the same Windows machine produced eight identical exports. The build used Node 24.19.0, Remotion 4.0.550, Chrome Headless Shell 158.0.8127.2 and FFmpeg N-125157-gefa8b20987. Prettier, TypeScript and ESLint passed. All 127 current motion proof frames matched the full render.
- I generated 200 fictional 800 × 1160 inputs and checked the ranking and originals. Photo 37 is Lyon at €17, 98 is Nice at €21 and 164 is Paris at €26. No model accuracy, elapsed time or actual fares were measured.
- I tested the six [recording slots](RECORDING.md#recording-slots) with silent synthetic clips in an isolated copy. I checked the first and last frame of each placement, four in wide, four in portrait, four in the loop and two in 14:00. All 28 checks passed. The supplied edits contain illustrations only. Keep secure windows protected and repeat the review after replacing any take.
- Artist and publisher on the films are Orcaonmars. The piano and field sources keep their performer credits and CC0 notices. No device footage, local previews or reference films are included.

After the [local setup](RECORDING.md#run-locally), run these commands in `docs/launch/film` to compare the repository files with a fresh set of masters.

```sh
npm run fares
npm run render
npm run review -- --tracked --sheets --all
```

Use `out/review` for numbered changes and complete sheets. The last wide sheet has 40 pictures and the last 14:00 sheet has 60. Unused cells are padding.
