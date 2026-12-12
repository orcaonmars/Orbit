# Orbit brag video plan

## What it is
Orbit is an open-source AI chat app for Android. You bring your own model (an API key or your own server), and you can pair it with your Windows PC. Every PC request waits for your approval on the PC.

- **Who it's for:** people who want a clean AI chat app without an account, and who want their phone to reach their own PC safely.
- **What sets it apart:**
  - no account, no ads and no tracking;
  - chats stay on the phone;
  - any model;
  - the PC never acts without the owner's approval.
- **Most impressive claim, from the app's own copy:** "Every request needs your approval on the PC."
- **Share caption:** "Orbit 0.3.1 alpha: open-source AI chat for your phone and your PC, no account required."

## Angle and tone
The tone is polished: calm, plain and confident. The angle is "the app shows itself". The video is real screens from the owner's phone (Samsung, 3-button nav) and nothing else. Each caption is the app's own copy, word for word.

There are no metrics, no reviews and no invented claims. The copy rules hold: no em dashes, no exclamation marks, no ALL CAPS and sentence case.

## Identity
- **Colors (from OrbitPalette.kt, dark theme):**
  - bg #141312;
  - surface #1F1E1B;
  - line #34312C;
  - text #F1ECE4;
  - muted #B3AA9C;
  - accent (Sun) #F2B14C.
- **Type:** Segoe UI on the PC, standing in for the app's system sans. Bold for the title, regular for captions.
- **Phone frame:** the real screenshot with rounded corners and a 2px line-colored border. There's no fake device chrome and no drop shadow.
- **Logo mark:** the app's own mark, an open ring with an accent dot.

## Format
Vertical, 1080x1920, 30fps, 20.0 s. Music at 96 BPM, so one beat is 0.625 s. Cuts fall on beats 4, 12, 20 and 28 (2.5 s, 7.5 s, 12.5 s and 17.5 s).

Readable text stays between y 250 and 1536.

## Storyboard
| # | Time | Scene | Text |
|---|---|---|---|
| 1 | 0.0-2.5 | The ring draws itself and the accent dot lands. "Orbit" fades up under it. | Orbit / Open-source AI chat for your phone and your PC. |
| 2 | 2.5-7.5 | The phone screen rises in: the home screen with "Ask anything". It keeps a slow push-in. | Bring your own model. Connect a service, add an API key and pick a model. |
| 3 | 7.5-12.5 | Cut to the About screen with the three promises. The promise rows are highlighted one by one. | Your chats stay on this phone. No account, no ads and no tracking. |
| 4 | 12.5-17.5 | Cut to the Orbit PC Companion screen. It pushes in on the pairing card. | Pair your Windows PC. Every request needs your approval on the PC. |
| 5 | 17.5-20.0 | Outro: the ring and "Orbit", then "0.3.1 alpha for Android" and "Free software, Apache License 2.0". | (as written) |

Transitions dip through bg (old content out over 0.25 s, new content in over 0.35 s), so there's never a double exposure.

## Sound
96 BPM in A minor, synthesized in numpy:
- soft sine pad chords, changing every 8 beats;
- muted plucks on the beat;
- a low kick on beats 1 and 3;
- a soft filtered noise swell into each cut.

Everything sits on one beat grid from frame 0. The mix is gentle and peak-limited to -1 dBFS.

## Privacy
The screenshots come from the owner's phone. The drawer and chat list aren't shown. If any screen shows personal data, a server address or a key, it's cropped or replaced before use. The API key field is empty in every frame.

## Build notes
- Screens are cropped to drop the status bar (personal notification icons) and the nav bar. The Orbit PC Companion screen is cropped to the pairing card, below a raw connection error; that error is replaced with a plain message in the next build.
- Rendered by work/render.py (PIL frames piped to ffmpeg, numpy music). 600 frames, 20.0 s, audio peak -1 dBFS. Poster is the About scene at 11.6 s, baked in as frame 0.

## Version 2 (re-roll after owner feedback: flat look, weak music)
- Rendered in headless Chrome (work/v2/scene.html, captured over the DevTools protocol on 127.0.0.1 by work/v2/cap.mjs). Every frame is a pure function of t.
- 3D: a solid phone (front glass with the real screenshot, a 26-layer rounded edge, a back with the ring mark), perspective camera, glass glare tied to rotation, soft floor shadow, warm key light and fine grain. The phone flies in, spins 360 degrees through each cut (the screen swaps while the back faces the camera) and pushes in slowly in each scene.
- Logo: a 14-layer ring that draws itself while the accent dot spirals in on a 3D orbit and lands on a beat.
- Type: Segoe UI Variable, captions revealed line by line out of masks.
- Music (work/v2/music.py): 96 BPM A minor. FM electric piano (Am9, Fmaj9, Cmaj7, G6), offbeat sub bass, four-on-the-floor kick with sidechain, offbeat hats, clap on 2 and 4, a sixteenth-note arp with ping-pong delay, stereo reverb, STFT-shaped risers and spin whooshes, bells on the dot landings. Mixed to about -14 LUFS, peaks at -1 dBFS.
- The Orbit PC Companion screenshot has its raw red error line masked with the card colour (the next build replaces that text with a plain message).

## Version 3 (re-cut after owner feedback: too slow, repetitive, generic)
- 24.0 s at 120 BPM, cut on the beat. Rendered in headless Chrome (work/v3/scene.html with a.js, b.js and c.js), four loopback-only DevTools workers (work/v3/cap.mjs), JPEG frames, x264 CRF 17. Poster is t 8.8 (the streamed answer), baked in as frame 0.
- Eight scenes: the app's planet mark forms from a spark and the camera pushes into it; four kinetic words on the beat with the moon as the period; the real app recorded on the emulator (typing, thinking, the answer streaming) with dolly, punch-in, a cut, swing and whip moves; provider names flying through depth with a stop-time to black; "Account", "Ads", "Tracking" struck through by the moon; the About screen with its three promises highlighted; the PC approval; the outro.
- The chat answer in the phone footage comes from a local demo server on the PC (127.0.0.1), not a hosted model. The status bar uses demo mode (9:41).
- The PC approval card is a stylized drawing that uses the companion's real wording ("Your phone's AI asked for this. Approve only if you expect it."). It is not a screenshot of the PC dashboard.
- App fixes found while recording, shipped in the same build: the conversation no longer dims while a reply streams, and a trailing bare markdown mark (for example "##") is hidden until its line has words.
- Music (work/v3/music.py): 120 BPM A minor, FM electric piano, sidechained sub, four-on-the-floor, arp with ping-pong delay, impacts and whooshes on cuts, bells on the highlights, hard silence from 11.5 to 12.0 s. About -14 LUFS integrated, -1.7 dBFS true peak.

## Version 4 (owner feedback on v3: low visual quality, wonky camera, music not there yet, logo low res)
- 26.4 s at 100 BPM (one bar is 2.4 s, every cut lands on a downbeat). Rendered at 2x (2160 by 3840) in headless Chrome over a loopback DevTools socket (work/v4/cap.mjs), then downscaled with lanczos to 1080 by 1920 and encoded with x264 CRF 14.
- Camera: no shake, no roll and no whips. Every move is one continuous glide on a monotone spline through the keys, so it never stops and restarts at a keyframe. Cuts are short dips through black on the beat.
- The mark is a direct port of the new in-app planet (OrbitHero.kt) drawn on canvas at 2x: lanes sweep in, the light comes up across the body, the moon arrives, and the camera flies through the ring into the statements.
- Scenes: the mark; "Any model.", "Your keys.", "Your phone." on the beat; the real app recorded on the emulator (typing, thinking, the answer streaming) with the camera holding on the composer and then the reply; three real screens (models, providers, settings) in depth; the About screen; the in-app Orbit PC Companion screen; the end card.
- Phone: one solid device with a titanium edge, inset bezel, punch-hole camera, a glare that follows rotation and a warm pool of light under it.
- Music (work/v4/music.py): 100 BPM in D major. Felt piano, warm detuned pad, soft kick, finger snap and shaker, sub bass sidechained to the kick, bells on the reveals. A breath with no drums for the privacy scene, then a sus chord that resolves to Dmaj9 on the end card. Peaks at -1.5 dBFS.
- The chat answer comes from a local demo server on the PC (127.0.0.1), not a hosted model.

## Version 5 (owner brief: premium product reveal, original score, faster typing, fix the reply-end jump)
- Research: premium reveals lock tempo to the cut (110 to 125 BPM), stay restrained with a few precise hits, lead whooshes by 2 to 4 frames and vary them, take one beat of breath before the reveal, swell on the product and drop under the closing line, and keep one idea per shot with heightened UI sounds.
- App fix first: the reply action row now reserves its 48 dp while a reply is streaming and fades in when it finishes, so the text no longer jumps at the end (ChatScreen.kt MessageActions). Shot re-recorded after the fix.
- Film: 24.0 s at 120 BPM (one bar = 2 s, every shot change on a bar line). Scene in work/v4/s5.js, frames by cap5.mjs at 2160x3840, downscaled to 1080x1920.
  - 0 to 5.45 mark: the planet resolves, "Orbit" on the bar at 2.0, the camera pushes through the ring into three beat-timed statements.
  - 5.45 to 6.25 match cut: the film planet pulls back and locks onto the app's own home-screen planet, which hands over to the phone.
  - 6 to 13.5 ask: idea tap on 7.0, "Lisbon" typed in 0.4 s (7.5 to 7.9, was about 1.3 s), send on 8.5, the stream from 9.5 to the finish on 12.0. Recording time is remapped, not sped up uniformly, so every word stays readable.
  - 13.5 to 20.4 features: layered hand-overs instead of cuts (chat steps back, picker rises; lateral pan to privacy; tilt to the PC; drop into the end card), light sweeps across each screen and orbit-lane motion graphics.
  - 19.8 to 24 end: the ring draws on, light comes up, "Orbit", "Free and open source.", "0.3.1 alpha for Android".
- Score (work/v4/music5.py, original, synthesized locally): D major, felt piano, warm pad, soft kick, snap, shakers, bells. Breath dips to -31.6 dB in the beat before 6.0. UI sounds sit on the frames where the screen acts (tap 7.0, a tick per letter, send 8.5, a two-note chime when the reply completes). Four whooshes, each a different shape, leading their moves. Master -14.3 LUFS, -2.1 dBFS true peak.
- Review: contact sheet every 0.5 s, frame-diff scan, loudness, per-beat RMS and onset timing (all hits within 46 ms of their frames). Fixed a 40 px jump of the chat phone at 13.5 (a drift term not eased in). The remaining diff spike at 8.5 is the app's real home-to-conversation change on send, on the beat.

## Version 6 (owner brief: a premium, original product reveal; richer score and sound design; varied lighting and camera)
- Output: brag-output/brag.mp4 and brag.jpg, copies and sources in brag-output/v6/. V5 preserved untouched in brag-output/v5/.
- 22.0 s, 1080x1920, 30 fps, rendered at 2x. Audio -14.2 LUFS, -2.7 dBFS peak.
- Critique of v5 that drove it: black void in every shot, one camera height, flat type, orbiting name rings looked cluttered, an empty macro after send, a heavy grey planet at the payoff, the score was a loop with little build.
- Picture: five lit environments instead of black (dawn eclipse, warm cyclorama studio, graphite with light bars, a spotlight with a floor pool, a teal to amber dusk). Cold open on the planet's backlit limb with an anamorphic streak. Low-angle orbit for streaming, a picker drum of the 18 real provider names, a ring that closes around the phone into a lock, the real approval card from the PC companion floating beside the pairing screen, and a backlit eclipse for the end card.
- Score (music6.py, music6lib.py): a four-note felt piano motif opens, returns on high strings during streaming and lands in octaves on the payoff. A new bowed string ensemble (band-limited, per-player vibrato), a synth pulse with ping-pong delay, toms and a snap roll into the final build, a breath before the app and a suck-back before the payoff. Layered impacts (sub drop, body, crack, tail) at 2, 6 and 18 s, the last the loudest. UI sounds on their frames: tap, letter ticks, send, stream ticks, reply chime, picker detents, ring whirr, lock, card glide, the approve press and a confirm tone. Whooshes peak 2 to 4 frames ahead of their cuts.
- Fixed in review: the title slid down through the planet during the fly-in (exit moved to 3.25 s, push now 3.5 to 4.05 s); a one-frame lighting pop at 5.97 s in the match cut (the eclipse now stays under the studio until it has fully faded in).
- Known: the real pairing screen's "Not paired yet" line is partly visible beside the card; kept because it is the real screen.
