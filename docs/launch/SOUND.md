# Platform 37

Original instrumental music and effects for **Photo 37**. Credit **Orcaonmars** as the publisher.

## Source and rights

The [score](film/scripts/score.mjs) and [instrument code](film/scripts/instruments.mjs) were written for this campaign and ship under the repository's [MIT license](../../LICENSE). Both soundtracks are generated from those files. The 48 kHz stereo masters contain only this synthesis. No third-party recordings, compositions, loops, sample libraries, speech or device audio are included. The films cited in the [research](PLAN.md) were references for timing and craft. No part of their sound or footage enters the render.

The station call is D5, A4 and E5 on two slightly detuned reeds. It first plays as the illustrated train advances. It returns across the 3 prints, then settles on D at the closing mark. The low part is a plucked delay line. Damped metal strikes count the batches. Short resonances and filtered noise provide the key returns, paper slips, passing train and punch. A fixed seed keeps the attacks in place on every render.

## Cue sheet

Times in seconds, measured from the first picture. Each film has its own arrangement. The GIF is silent.

| Wide | Portrait | Picture and sound |
| --- | --- | --- |
| 0, 0.125, 0.25 | Same | The punch starts the film. Two paper slips spread the covers. The reed call follows at 0.375. |
| 2.50 | 2.50 | The fan folds into the Android tray. Short strokes follow the last 12 typed characters. |
| 5.35 | 4.85 | The send control reaches its pressed state. |
| 5.50–7.50 | 5.00–7.00 | A different tuned strike opens each of 5 reads, half a second apart. |
| 8.00, 8.125, 8.25 | 7.50, 7.625, 7.75 | Three tickets come forward. Wheel pairs follow the engine between prints. |
| 10.50 | 9.50 | The tap on photo 37 interrupts the rhythm. |
| 11.00 | 10.00 | A paper slip and a ringing rail leave room to read the source. |
| 13.00–14.00 | | The ticket fills the picture. The punch travels along 32 marks from 13.375 to 13.525. |
| 14.50–15.33 | | Six keystrokes spell out `14:00.` on the phone. |
| 17.35–17.90 | | Send on the left. The sound moves across the frame. A metal reply lands with the queued note on the right. |
| 21.00–24.00 | 12.50–15.00 | The station call returns. Hold the address through its decay. |

Run `npm run assets` from `docs/launch/film` to rebuild `public/wide.wav` and `public/vertical.wav`. Studio uses these exact tracks. The [encoder](film/scripts/exports.mjs) pairs them with the two silent picture sequences and writes AAC at 192 kb/s. [Review](REVIEW.md) covers the encoded mixes.
