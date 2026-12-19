# Photo 37 review

Orcaonmars, 19 December 2026

The illustrated cut passed review against the [plan](PLAN.md), the [Android design](../DESIGN.md) and the [Desktop design](https://github.com/orcaonmars/orbit-desktop/blob/99fe07bdb19dcee2cd0792ed2d0b95d348692345/docs/DESIGN.md). Review covers the supplied media. Repeat it after replacing any [recording](RECORDING.md).

## Revisions

- The first edit repeated the same split screen. The train now crosses the opening ticket, the stack folds into the draft and all 200 photos fill the width for the 5 reads. A single train crosses the 3 shortlisted prints.
- The source cut briefly showed blank paper. The number now holds until the fare appears. The close-up on 14:00 trims the last strip of the bridge and carries that detail into the typed note.
- The Windows note used to occupy the position of Show turns while the panel was opening. It now appears once the control clears the space. The render checks stayed enabled.
- The first soundtrack carried similar chords across the cuts. The [new score](SOUND.md) gives the tickets, taps and batch changes their own sounds. The moving rhythm stops on photo 37. The final notes decay under a stationary address.
- A full-size check found blue and orange edges on some letters. The renderer now disables LCD subpixel smoothing. I checked the new RGB masters for the same colour outliers, including all distinct frames and the 4 stills. None remained.

## Picture checks

The [layout check](film/src/check-layout.ts) ran during rendering. It checks type, colour tokens, visible text bounds, overlap, portrait margins, shadows and copy. I inspected the decoded frames in order on 26 contact sheets, including holds, and enlarged the transitions, the lowest-scoring frames and the loop seam. All 4 stills were checked at export size.

| Cut | Zero-based frames | What to look for |
| --- | --- | --- |
| Wide | 0–329 | The question and ticket start together. The count stays clear of the attachment cost notice. The Android draft sends once. |
| Wide | 330–479 | 5 rows light in order, 30 frames per batch. The reading label agrees with each row. |
| Wide | 480–839 | The link and print select 37 together. The €17 price matches. The punch stays on the dotted rule. |
| Wide | 840–1259 | The phone enters 14:00. The same note reaches the running PC task. The next turn is still pending. |
| Wide | 1260–1439 | The mark and repository address hold through the ending. |
| Portrait | 0–899 | The grid wraps to 20 columns. Each read lights 2 rows. The answer gives way to the full source. The heading, URL and disclosure clear the reserved interface margins. |
| README | 0–199 | The 5 batches get 8 frames each. The source opens at frame 150. The Lyon ticket returns to its opening position across the cut. The loop repeats indefinitely. |

The [review script](film/scripts/review.mjs) also checks every presentation timestamp and compares all 2,540 decoded frames individually with the lossless PNG masters. Structural similarity measures encoding fidelity. The lowest result in each file is below. Frame numbers start at 0.

| Media | Format | Frames | Bytes | Minimum SSIM | Frame |
| --- | --- | ---: | ---: | ---: | ---: |
| [Wide](media/photo-37.mp4) | 1920 × 1080, 60 fps, 24 s | 1,440 | 3,499,591 | 0.996925 | 151 |
| [Portrait](media/photo-37-vertical.mp4) | 1080 × 1920, 60 fps, 15 s | 900 | 2,694,165 | 0.997031 | 151 |
| [README GIF](../brand/photo-fares.gif) | 1280 × 640, 20 fps, 10 s | 200 | 957,749 | 0.999766 | 148 |

The [reduced-motion still](../brand/photo-fares.png) shows the shortlist and source at 1280 × 640. The 1270 × 760 gallery shows [the question](media/01-set.png), [the checked fare](media/02-source.png) and [the paired task](media/03-task.png). Each file matches its PNG master byte for byte.

## Sound, inputs and handoff

- I listened to both encoded soundtracks and checked the picture cues. The wide mix measures −15.8 LUFS integrated and portrait −15.5 LUFS. Both peak at −3.9 dBTP. The MP4s use H.264, BT.709 and 48 kHz stereo AAC. The GIF works in silence.
- I generated 200 distinct 800 × 1160 inputs. I checked the 3 lowest fares against the prints and the reply. They are 37 Lyon €17, 98 Nice €21 and 164 Paris €26. These are fictional inputs and an illustrated answer. No model accuracy or timing was measured.
- I tested all 6 drop-in slots with silent synthetic clips in an isolated project. All 28 boundary checks passed across 6 placements in wide, 4 in portrait and 4 in the loop. The reviewed files contain only the illustrations. Keep secure windows protected.
- Both films credit Orcaonmars as artist and publisher. The PNGs contain only header, pixel data and end chunks. The GIF has no author tag. Raw takes, local paths, reference films, review sheets and build products stay outside the delivery.

To repeat the checks, follow [the build steps](RECORDING.md#run-locally), then run these commands in `docs/launch/film`.

```sh
npm run render
npm run review -- --tracked --sheets --all
```

Use `out/review` for the numbered motion frames and the full sheets. The final wide sheet has 40 pictures. The remaining grey cells are padding.
