# Field Notes · Orbit for Android

[Portrait](../orbit-vertical.mp4?raw=true) · [Landscape](../orbit-wide.mp4?raw=true) · [Shot list](../SHOTS.md) · [Transcript](../TRANSCRIPT.md)

The film follows a fictional Yosemite photo book through the Android app. Both 35-second compositions use real app captures with staged chat history. The edit animates the camera, taps, prompt, answer reveals and transitions. The book cover is an editorial illustration. Response times, answers and supported features vary by service.

## Reproduce the edit

Use Node 24, npm and FFmpeg with FFprobe on PATH. Run these commands in this directory. The production images, fonts and stereo master are included. The browser may download on the first render.

```sh
npm ci
npm run lint
npm run proof
npm run banner
npm run social
npm run portrait
npm run wide
npm run verify -- --sheets
```

- `npm run dev` opens Studio. Composition and camera timing live in [Composition.tsx](src/Composition.tsx). Portrait and Wide each contain 2,100 frames at 60 fps. The GitHub banner is a separate 1920 × 900 still. The [social preview](../../../social-preview.png) uses a 1280 × 640 crop.
- `proof` renders 30 sample frames per layout under the ignored `out/` directory. The optional `--sheets` on verification samples the actual MP4s into [portrait](../proof/vertical.jpg) and [wide](../proof/wide.jpg) contact sheets.
- `verify` checks the recorded inputs, the exercise images, stream dimensions, cadence, color, duration, fast start and audio. It decodes both complete exports and compares their decoded audio hashes.
- `npm run art` regenerates the brushed copper background. The launcher generator is separate in `art.mjs`.

## Android capture

[LaunchFilmInstrumentation](../../../../app/src/androidTest/java/com/hydrogen/ai/LaunchFilmInstrumentation.kt) is test-only. It seeds fictional local conversations, saved connections, drafts and a project in a debug app. It writes fixture data to the app's own stores. Use a fresh, disposable offline emulator and synthetic placeholders only. The capture checks emulator hardware, debug mode, a sandbox marker and an explicit argument.

The captured states are included, so normal rendering needs no emulator, service account or key. To prepare replacement stills, put 1440 × 3024 emulator screenshots under `out/screens/` with the names in [stills.mjs](stills.mjs). Put the six source JPEGs in `out/` using the original NPS filenames. Run `npm run demo` to trim the system bars and prepare the photos. Recheck the coordinates for the word mask, taps and reply menu after any recapture.

## Credits

**Piano.** J. S. Bach, Prelude No. 1 in C major, BWV 846, from *The Well-Tempered Clavier*, Book I. Performed by Kimiko Ishizaka, 2015. [Original recording on Wikimedia Commons](https://commons.wikimedia.org/wiki/File:Kimiko_Ishizaka_-_Bach_-_Well-Tempered_Clavier,_Book_1_-_01_Prelude_No._1_in_C_major,_BWV_846.ogg) · [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/). The continuous excerpt runs from 119.70 to 154.70 seconds. The edit preserves the performance timing and closing decay. To recreate the mix, download the full Ogg and run `npm run music -- out/piano.ogg`. The script checks SHA-256 `abce13d492fbc909db3a00b27c66774220441bb31903f93cf2aef2d4084d93d2` before applying fades, gain and limiting.

**Photography.** Original U.S. Government works from the National Park Service, Yosemite National Park, [Waterfalls](https://www.nps.gov/yose/planyourvisit/waterfalls.htm). Images are resized and cropped for the app and cover. No endorsement is implied. See the [NPS content guidelines](https://www.nps.gov/aboutus/disclaimer.htm).

| Frame | Photographer | Original |
| --- | --- | --- |
| 1 | NPS / Cindy Jacoby | [Ribbon Fall](https://www.nps.gov/yose/planyourvisit/images/ribbonfall-elcap-clouds-cjacoby-sq.jpg) |
| 2 | NPS / Cindy Jacoby | [Vernal Fall](https://www.nps.gov/yose/planyourvisit/images/vernal-fall-cjacoby-sq.jpg) |
| 3 | NPS / Christine Fey | [Horsetail Fall](https://www.nps.gov/yose/planyourvisit/images/DSC08579-horsetail-fall-cfey-2021-sq.jpg) |
| 4 | NPS / Cindy Jacoby | [Sentinel Falls](https://www.nps.gov/yose/planyourvisit/images/sentinel-rock-and-falls-cjacoby-sq.jpg) |
| 5 | NPS / Cindy Jacoby | [Yosemite Falls](https://www.nps.gov/yose/planyourvisit/images/yosemite-falls-cjacoby-sq.jpg) |
| 6 | NPS / Cindy Jacoby | [Bridalveil Fall](https://www.nps.gov/yose/planyourvisit/images/bridalveil-fall-cjacoby-sq.jpg) |

**Type.** [Geist](licenses/geist-OFL.txt), [Geist Mono](licenses/geistmono-OFL.txt) and [Instrument Serif](licenses/instrumentserif-OFL.txt) use the SIL Open Font License 1.1. Retain the notices when redistributing the fonts.

The [eclipse exercise](../../../ECLIPSE.md) and earlier Totality assets are separate. Field Notes uses only `prelude.wav` for sound. The old recording has conflicting performer metadata and is excluded from these masters. See the [previous source notes](https://github.com/orcaonmars/Orbit/blob/b7a9663/docs/launch/ad/film/README.md) before considering reuse.
