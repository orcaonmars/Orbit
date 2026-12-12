# Launch video (in progress)

- Plan: brag-plan-v3.md, copied from the earlier /brag run (v3 plan). Text only.
- The v3 video itself (brag-v3.mp4, about 14.6 MB) is not committed. It was built from real screens of the owner's phone, so it is not used as a public asset.
- Tools: Node 24 and FFmpeg are present; 
px hyperframes runs (0.10.39).
- Blocked: the new demo-data screenshots need the debug build on the phone, and that install would replace the existing com.hydrogen.ai app. See docs/PC-WORKLOG.md.
- Next: once demo screenshots exist, build the composition from the plan, run 
px hyperframes check, and render a small MP4 for review.

## Launch video (demo screenshots only)
- `orbit-launch.mp4`: 20 s, 1080x1920, 30 fps, no audio. Built with ffmpeg from demo-data screenshots only (`docs/screenshots/1.1/03-providers.png`, `docs/screenshots/1.1-phone/drawer.png`, `docs/screenshots/1.1-phone/chat-receipts.png`), with the v3 storyboard timing and captions.
- Differences from the v3 plan: no real phone footage, no About or Orbit PC Companion screens (not captured as demo-only), no music, no motion beyond fades. The outro says MIT, matching `LICENSE`.
