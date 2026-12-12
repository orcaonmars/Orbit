# Orbit / Totality

A 31-second scripted demonstration for Android. [Portrait](../orbit-vertical.mp4?raw=true) and [wide](../orbit-wide.mp4?raw=true) share a soundtrack and use separate layouts. The [descriptive transcript](../TRANSCRIPT.md) covers both edits.

The screen graphics illustrate the chat flow. The example uses an eight-image limit, two-by-two grids and seven reading requests followed by one answer request. Limits, cost, time and results vary. The first title counts toward the four-answer limit. Each subsequent answer requires choosing another model. See the [exercise](../../../ECLIPSE.md) to try the images with a compatible model.

## Rebuild

Use Node 24 and the locked dependencies in this directory. Install FFmpeg and FFprobe on PATH for audio regeneration and delivery checks. Remotion downloads its headless browser on first use. The checked-in assets under `public/` are sufficient for both renders.

```sh
npm ci
npm run lint
npm run proof
npm run poster
npm run portrait
npm run wide
npm run verify -- --sheets
```

- `npm run dev` opens Studio. The two video compositions have 1,860 frames each at 60 fps. The poster is a separate 1920×900 still.
- `proof` produces 30 preview PNGs per edit and two contact sheets in ignored `out/`. These previews are independent of the encoded files.
- `portrait` and `wide` use PNG intermediates and BT.709 output. They replace the MP4s in the parent directory. `poster` updates the project page image.
- `verify` checks the 200 JPEGs, the nine referenced thumbnails, the soundtrack, poster, stream properties, fast start, full decodes and identical decoded audio. Add `--sheets` to update the [portrait](../proof/vertical.jpg) and [wide](../proof/wide.jpg) review sheets from the MP4s.
- `npm run demo` regenerates the numbered exercise, contact sheet, Sun texture and thumbnails. The 199 partial phases are illustrations. Image 147 uses the credited photograph. ZIP timestamps can change on rebuild.
- `npm run art` also writes the repository brand assets and Android launcher resources. Skip it for a film-only render.

## Recordings and rights

Rebuild the mix with `npm run music -- out/presto.ogg out/shutter.mp3` after downloading the exact two recordings below. Keep the credits and sources with the edit.

- Antonio Vivaldi, *Summer*, RV 315, III. Presto. [Commons source page](https://commons.wikimedia.org/wiki/File:The_Modena_Chamber_Orchestra_-_Vivaldi%27s_Summer,_RV_315_-_III._Presto.ogg) lists Public Domain Mark 1.0. [Original Ogg](https://upload.wikimedia.org/wikipedia/commons/1/17/The_Modena_Chamber_Orchestra_-_Vivaldi%27s_Summer%2C_RV_315_-_III._Presto.ogg) SHA-256 `f1d3694252229da0316158c174e1dd17ebc0b5927c0ec594ef3ba37bb073fcee`. The excerpt runs from 145.55 to 175.90 seconds, delayed by 650 ms, with gain and fades.
- **Open credit issue.** The Commons title and Ogg title name The Modena Chamber Orchestra. The Ogg artist field names Orpheus Chamber Orchestra. Confirm the performer and the recording’s rights before campaign use. The public domain mark alone does not resolve this discrepancy.
- [Camera Shutter by aGreenGuy](https://freesound.org/people/aGreenGuy/sounds/723156/), CC0. Use the [high-quality MP3 preview](https://cdn.freesound.org/previews/723/723156_15538768-hq.mp3), SHA-256 `e36969e4185704008df11ef203237202fb2fac2c54d163c0fa6a8cfe5b37ecc2`. Four trimmed shutter cues enter at 35, 1,170, 1,640 and 9,590 ms. The final stereo mix is limited and padded to 1,488,000 sample frames at 48 kHz.

## Image and type credits

- [Stephen Rahn, Total Solar Eclipse 8-21-17](https://commons.wikimedia.org/wiki/File:Total_Solar_Eclipse_-_8-21-17_%2836765846146%29.jpg), CC0. The original 4000×4000 photograph is `public/corona.jpg`, SHA-256 `6edac9be6f2f4b1c832d5554ec36289c1e19de9d20351755cf93a43225c90a35`. The composition crops it. The exercise resizes and numbers it.
- [Geist](licenses/geist-OFL.txt), [Geist Mono](licenses/geistmono-OFL.txt) and [Instrument Serif](licenses/instrumentserif-OFL.txt) use the SIL Open Font License 1.1. Retain these notices when redistributing the font files.
- The two 1600×2400 transparent phone stills and 120-frame 640×960 turn are Orbit Blender assets delivered from the earlier 3D work. The [shot brief](../SHOTS.md) describes the lighting and materials. Both edits use the supplied turn between the high-resolution stills.
