# Field Notes · Delivery

Orbit for Android · 12 December 2026 · Branch `codex/launch-ad-totality`

The edit follows a reader making a Yosemite photo book. It uses real Android layouts, fictional conversations and a solo piano performance. The illustrative cover uses the third attachment and the title from the second reply. The eclipse set is a separate [product exercise](../../ECLIPSE.md).

[Production notes and credits](film/README.md) · [Transcript](TRANSCRIPT.md) · [Shot list](SHOTS.md) · [Banner](../../brand/orbit-banner.jpg) · [Social preview](../../social-preview.png)

| Master | Bytes | SHA-256 | Review |
| --- | ---: | --- | --- |
| [Portrait 1080 × 1920](orbit-vertical.mp4?raw=true) | 18,156,505 | `a65c13d762c0e01b13531bb20da53a441dc31b41a7e994d1200c684c7984fa19` | [Frames](proof/vertical.jpg) |
| [Landscape 1920 × 1080](orbit-wide.mp4?raw=true) | 21,376,997 | `fe2d663baa5a3ab16dfb17fc7b719c5b3a4865eb2fee749dc436f66d006772c1` | [Frames](proof/wide.jpg) |

## Verification

- 35.000 seconds each, 2,100 frames at 60 fps. Both MP4s use H.264 video, BT.709, fast start and 48 kHz stereo AAC. Both streams start at zero. The AAC track includes 8 ms of encoding padding.
- Both masters passed full video and audio decoding. The decoded audio matches across cuts. PCM SHA-256 is `31f6a1eb73c63ad080bb3ad635a68c255c59c5d772b8c3f5ccb7e25317e3ba9d`.
- The film passed lint and type checks. The verification script checked the source captures, photography, soundtrack, banner, social preview and the separate 200-image exercise.
- The saved Android build report shows 165 passing targeted tests with no failures or skips. Debug lint reported zero errors, 36 warnings and three hints. The film changes do not modify production web search or release artifacts.

## Release boundary

The 1.1.0 APK supports web search and has the earlier icon. The new branding and local sample belong to this branch. The preview file is ready for GitHub settings. No settings were applied. No merge, tag or release is part of this delivery.
