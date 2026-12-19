# Sound for Photo 37

**Campaign publisher** Orcaonmars

Listen for the way a run changes hands, the space before the next entrance and the weight on the final chord. The pianist sets three different speeds for the rush of pictures, the tap and the arrival. We auditioned a string quartet, a Bach prelude and two Goldberg variations. Variation 5 gave us the clearest change of register and an ending long enough to hold the address.

## Credits and rights

The three recordings below carry [CC0 1.0 Universal](https://creativecommons.org/publicdomain/zero/1.0/). Its [legal text](https://creativecommons.org/publicdomain/zero/1.0/legalcode) covers the public domain dedication and fallback license. The releases allow the edits, synchronization, commercial use and redistribution here. Credits document the sources. No endorsement is implied.

- **Johann Sebastian Bach, Goldberg Variations, BWV 988, Variation 5. Kimiko Ishizaka, piano.** The composition is in the public domain. The 2012 performance comes from the [Open Goldberg Variations](https://opengoldbergvariations.org/). See [the pianist's album](https://kimikoishizaka.bandcamp.com/album/j-s-bach-open-goldberg-variations-bwv-988-piano) and the [individual file and CC0 declaration](https://commons.wikimedia.org/wiki/File:Kimiko_Ishizaka_-_06_-_Variatio_5_a_1_ovvero_2_Clav.ogg). The [bundled recording](film/audio/variation-5.ogg) retains the Vorbis audio packets. We replaced the metadata and checked the decoded samples against the download. No time stretching or pitch change.
- **[Rivesaltes TGV passing by in the rain](https://freesound.org/people/Sadiquecat/sounds/795484/) by Sadiquecat on Freesound, CC0.** The [wide excerpt](film/audio/rivesaltes.flac) uses 8.80–17.55 s of the [public stereo preview](https://cdn.freesound.org/previews/795/795484_5287430-hq.mp3). The train approaches while the original ticket is still on screen.
- **[Train Passing By Medium Fast Speed L to R Night Amb](https://freesound.org/people/temponatura/sounds/564051/) by temponatura on Freesound, CC0.** The [portrait excerpt](film/audio/night.flac) uses 9.60–13.55 s of the [public stereo preview](https://cdn.freesound.org/previews/564/564051_9066668-hq.mp3). Its shorter approach fits the vertical film. Both rail excerpts were decoded and saved as stereo 48 kHz, 16-bit FLAC for the edit.

The original [edit](film/scripts/score.mjs) and [audio code](film/scripts/instruments.mjs) use the repository's [MIT license](../../LICENSE). The piano and field recordings keep their own CC0 status. Paper, touch and the perforation are original effects made with seeded noise and short resonances. The mix contains no voice, device audio, sample packs or sound from the reference films.

## Cue sheet

Times in seconds. Source time starts at the beginning of the supplied piano file. Each film ends with a different length of natural decay. The README loop is silent.

| Film | Piano source | Film time | Picture |
| --- | --- | --- | --- |
| Photo 37 | 68.70–80.10 | 0–11.40 | Two banks of photos gather at 2.70. Cut close to the finished question at 4.80. The train crosses five windows at 5.70. The answer lands at 8.20. |
| Photo 37 | 86.49–93.88 | 16.61–24 | The piano comes back over the passing train. Cut to the engine at 18.45 and back out at 20.10. The final chord lands at 21.20. |
| Portrait | 0.27–8.66 | 0–8.39 | Start with the opening phrase. Gather at 1.85, send at 4.15, cut from five windows to three prints at 6.15. |
| Portrait | 87.40–93.23 | 9.17–15 | Return during the source check. The final chord arrives at 12.85. |
| 14:00 | 81.04–86.29 | 0–5.25 | The perforation crosses at 0.60. Punch at 0.75. Show the phone at 1.50 and Windows at 5.00. |
| 14:00 | 88.01–93.58 | 5.43–11 | The note comes into view on the PC. The last chord sounds at 8.50. |

The touch lands at 11.42 in wide and 8.42 in portrait. The viewer opens at 11.80 and 8.80 respectively. The field recordings enter at 13.43 and 9.86. Each tap gets one short contact. No added chime on the result or logo.

## Reproduction

Run `npm run assets` in [film](film/) for the local 48 kHz stereo WAVs. The picture render uses the same mixes. [Encoding](film/scripts/exports.mjs) writes AAC at 192 kb/s. [Review](film/scripts/review.mjs) checks the decoded tracks for duration, channel count, integrated loudness and true peak. See the [review record](REVIEW.md) for measured results.
