# Orbit product direction

Dec 11, 2026 · Orcaonmars

## Positioning

**Orbit is the free, open-source AI app for Android that reads hundreds of photos in one message and runs a coding agent on your PC from your pocket, with any key, including free ones.**

Who it is for, in order: students and makers on a budget who use a free Gemini or OpenRouter key; developers who want to steer a PC agent from their phone without paying for a second subscription; and power users who already juggle several providers.

Why this and not a better chat window: as a plain multi-provider chat app, Orbit is redundant with Chatbox and RikkaHub. Three things no rival combines are the wedge: bulk photos that use each provider's real limit (600 to 3,600 images per request, not the 8 to 20 that consumer apps allow), a phone-first remote for a PC agent that is open source and needs no Orbit account, and polish (guided setup for 17 providers, free-key support, worksheet photo to filled-in PDF).

This spec decides the direction. Each decision carries its reason, and open questions are marked at the end.

## Must-have features

Build bulk photos first: it is the highest impact for the least work, and most of it fits in 1.0. Orbit Desk is the biggest differentiator but the largest build, so it leads 1.1.

| Rank | Feature | Why it makes Orbit a necessity | Impact | Effort | Ships |
| --- | --- | --- | --- | --- | --- |
| 1 | Bulk photos | Send a whole album, a stack of receipts or 60 lecture slides in one message. Consumer apps stop at about 10 to 20; the APIs take 600 to 3,600. | Very high | Small to medium | Caps and downscaling in 1.0; Files API and batch mode in 1.1 |
| 2 | Orbit Desk remote | Start, watch and approve a coding agent on your PC from the phone, on or off your Wi-Fi. Open source, no Orbit account, your own keys. | Very high | Large | 1.1 |
| 3 | Web search and page reading | Answers about today, with sources. Rivals have it; its absence is the top reason to pick them over Orbit. | High | Medium | 1.1 |
| 4 | Study and work outputs | Turn photos and chats into a filled PDF, a Word file, a CSV or flashcards. Builds on the worksheet-to-PDF feature that already exists. | Medium to high | Small to medium | 1.1 |
| 5 | Tools (MCP) on the phone | Connect remote MCP servers for calendars, notes or home automation, and reach PC tools through Desk. | Medium | Medium | 1.2 |

### 1. Bulk photos, decided

Orbit doesn't break any provider limit. It uses each API's real limit, which is far above what consumer apps allow, and splits work that is bigger than one request.

| Provider | Documented images per request | Request size | What Orbit does |
| --- | --- | --- | --- |
| Anthropic (Claude) | 600, or 100 on models with a 200k context; above 20 images each must be at most 3,000 px a side | 128 MB | Raise the cap from 20 to the documented one; keep the 1,568 px downscale; upload through the Files API so history stays small ([source](https://platform.claude.com/docs/en/build-with-claude/vision)) |
| OpenAI | 1,500 | 512 MB | Raise the cap; downscale as now ([source](https://developers.openai.com/docs/guides/images-vision)) |
| Google Gemini | 3,600 | 20 MB inline | Raise the cap; switch to the File API (48-hour retention) once a message passes 15 MB ([source](https://fast.io/resources/gemini-image-upload-limit.md)) |
| Mistral, Groq, unknown | 8, 5, unknown | Varies | Keep today's numbered grids, which already pack extra photos into tiles |

- **Batch mode:** when photos exceed what fits in one model's context, Orbit splits them into passes, runs each, and merges the results into one table, CSV, notes file or PDF. It shows progress, survives the app being closed, and resumes. It respects rate limits and rotates backup keys the way chat retries do today.
- **Where it lives in the code:** `ImageLimits.providerCap` caps the big three at `LARGE = 20`. The image-batching work already under way on `orbit/cloud-image-batching` implements this section; these numbers are its targets.
- **Cost note:** images cost tokens. A free Gemini key covers a lot, but the UI shows an estimate before a batch over 50 photos.

### 2. Orbit Desk remote

See the PC companion design below.

### 3. Web search and page reading, decided

- Free first: use Gemini's built-in Google Search grounding where the model offers it (Orbit already parses grounding sources).
- Otherwise the owner adds a search key: Tavily, Exa or Brave, or a self-hosted SearXNG address. No search key is ever bundled.
- A page reader fetches a link on the phone, strips it to readable text and sends that with the message. Sources show as tappable chips under the reply.

### 4. Study and work outputs

One "Make a file" action on any reply: PDF (exists), Word, CSV, Markdown, and flashcards exported as a CSV that Anki imports. Batch mode feeds it, so "these 40 slides into flashcards" is one message.

### 5. Tools (MCP) on the phone

A client for remote MCP servers over streamable HTTP, with a per-server approval policy that matches Desk's. Local stdio servers stay on the PC, reached through Desk.

## PC companion design (Orbit Desk)

Orbit Desk is the existing [orbit-desktop](https://github.com/orcaonmars/orbit-desktop) app grown into a cross-platform agent host, with the phone bridge built into it. The phone starts tasks, streams the work, and approves each diff and command, on Wi-Fi or away from it.

```mermaid
flowchart LR
  P["Orbit on Android<br/>start tasks, stream, approve diffs and commands"] --> W["Same Wi-Fi<br/>direct, port 18812"]
  P --> T["Tailscale or ZeroTier<br/>direct, private address"]
  P --> R["Relay, from 1.2<br/>forwards sealed frames"]
  W --> B
  T --> B
  R --> B
  subgraph PC["Orbit Desk on the PC"]
    B["Bridge (new)<br/>pairing, Noise channel, journal"] --> A["Agent loop (exists)<br/>Plan and Act, checkpoints"]
    A --> TL["Tools<br/>files, shell, processes, git, MCP, browser"]
    K["Keys in safeStorage"]
  end
  K --> M["Model providers<br/>your own keys"]
```

Only the bridge is new code. The agent loop and the file tools already exist in orbit-desktop.

### What exists today

| Part | Where | State |
| --- | --- | --- |
| Orbit Desktop 0.2.3 | Public repo, Electron 45, TypeScript, React | Already a Cline-style agent: Plan (read tools only) and Act, a diff for every write, every command shown before it runs, checkpoints, context compaction near 80%, ORBIT.md or AGENTS.md project notes, slash commands, @-mentions. Windows only (PowerShell commands, .NET launcher). |
| Python companion | companion.py, security.py, owner\_control.py on the PC, no remote | Pairing, encryption, PC-side approvals, path allowlist. Serves the phone. |
| Android side | `app/.../companion/` | Pairing v2 (X25519, HKDF-SHA256, AES-256-GCM, HMAC proofs that bind both public keys), polling HTTP on port 18812, private-IP and Tailscale ranges allowed, two read-only actions (list a folder, preview a file), and AI-proposed "Ask your PC" cards that the PC owner still approves on the PC. |

### Stack, decided

Keep Electron and TypeScript, and fold the Python companion into it.

- **Why reuse orbit-desktop:** it already has the agent loop Cline is known for, about 5,900 lines with tests. Cline is TypeScript too, so its patterns port directly. A rewrite in Tauri or Python would spend months to reach where this app is now.
- **Why retire the Python companion:** two runtimes mean two installers, two update paths and two places for keys. Node's built-in crypto has X25519, HKDF and AES-GCM, so pairing v2 ports in a day and stays wire-compatible with phones already in the field. The phone bridge also has to live in the process that runs the agent to stream it.
- **Port plan:** move pairing v2, approvals and the path allowlist into a `bridge/` module in the main process. Keep v2 requests working through 1.1 so older phones still pair, then delete the Python code.
- **Cross-platform:** a shell layer that uses PowerShell on Windows and the login shell (zsh or bash) on macOS and Linux, with the risk labeler taught both. Builds: the existing Windows installer, a macOS dmg and a Linux AppImage.
- **Headless mode:** `orbit-desk serve` runs the same agent and bridge without a window, for an always-on mini PC, a Linux box or WSL.

### Pairing, decided

1. The PC shows a QR code holding the PC's id and static public key, a one-time pairing id and code (valid 5 minutes), its LAN addresses and port, and the relay address if one is set.
2. The phone scans it (ZXing, so no Google Play services dependency) or types the code, as today.
3. Both sides run the existing v2 proofs, then save each other's long-term X25519 key: the phone wraps its key with Android Keystore, the PC with Electron safeStorage.
4. The PC owner picks the phone's trust level on the PC: **Read only** (today's Ask your PC) or **Agent** (start tasks and approve on the phone). Agent is the default; every change still needs an approval.

### Transport, decided

One encrypted channel, three ways to reach the PC. The phone tries them in this order:

1. **Same Wi-Fi:** a WebSocket straight to the PC on port 18812, under today's private-address rules.
2. **Tailscale or ZeroTier:** the same direct connection to a 100.64/10 address, which Orbit already allows. Free for personal use and no Orbit server.
3. **Relay:** both sides dial out to a small relay that forwards sealed frames by mailbox id. The PC opens no ports, the same model Claude Code Remote Control and Codex use. The relay sees only ciphertext, sizes and timing. It is open source in the repo and runs on any small host with one command.

Channel security: each connection runs a Noise IK handshake from the two saved keys plus fresh ephemeral keys, so a stolen key can't decrypt past sessions. Every frame is sealed with a counter, so replays fail. This replaces today's per-request envelope with its timestamp and nonce. Use a maintained Noise library on both sides, not new hand-written crypto.

### Session protocol, decided

The phone sends commands; the PC sends numbered events.

- **Phone to PC:** start a task (folder, prompt, Plan or Act, model), send a message, answer an approval (approve, reject, reject with a note, or edit the command first), stop, switch mode, restore a checkpoint, list folders, read a file.
- **PC to phone:** text and reasoning as they stream, a proposed tool call with its diff or command and risk label, the tool result, the checklist, context usage, task state, approval asked and approval answered, and finished.
- **Resume:** every event has a sequence number. After a drop, the phone sends the last number it saw and the PC replays the rest from its journal, so a tunnel or a sleeping phone never loses the task. Dropped connections are the most common complaint about phone remotes.
- **Diffs:** the PC computes unified hunks (it already uses the `diff` package). The phone shows them per file, collapsed by default, with syntax colour, changed words highlighted and a full-file view. Very large diffs arrive a page at a time.

### Tools, decided

| Tool | Status | Notes |
| --- | --- | --- |
| List, read, search files | Exists | Auto-approved inside the task folder |
| Write, edit file | Exists | Diff and approval; add a multi-file patch tool |
| Run command | Exists | Cross-platform shell, risk labels, 10-minute stop, admin rights blocked |
| Long-running processes | New | Start, read output, send input, stop, for dev servers and watchers |
| Git | New | Status and diff free; commit on approval; push always asks |
| MCP client | New | Local (stdio) and remote (streamable HTTP) servers, approval policy per server |
| Browser | New, through MCP | Use the Playwright MCP server instead of building a browser tool |
| Desktop Commander | Optional MCP server | Not built in: its own docs say it is not a sandbox and its folder limits don't cover terminal commands ([source](https://unpkg.com/@wonderwhy-er/desktop-commander@0.3.5/README.md)). Orbit's approval gate sits in front of every call. |

### Approvals on the phone, decided

- Every write is a diff card and every command is shown exactly as it will run. Buttons: Approve, Reject, Reject with note, and Edit for commands.
- **Auto-approve levels**, narrower than Cline's: reads inside the task folder (on by default), edits inside the task folder (off; checkpoints make undo safe), commands from a safe list such as tests and builds (off), each MCP server (off). There is no YOLO mode.
- **Never automatic:** commands outside the task folder, anything labelled Risky, a git push, network installs. Risky ones ask twice, the second time behind the phone's fingerprint or face unlock.
- **Why relax the desktop's no-auto-approve rule:** approval fatigue is the top complaint about Cline, and on a phone every tap costs more. Reads and in-folder edits are recoverable; commands are not, so they stay gated.
- Either the PC or the phone can answer, and the first answer wins. The PC tray icon shows when a phone is connected and a task is running, with a stop button and a revoke button.

### Keys, decided

- Model calls run on the PC, so the task keeps going when the phone sleeps or loses signal.
- The PC uses its own saved connections. On the phone, "Use this key on my PC" sends one key once, after a fingerprint check, over the encrypted channel, into the PC's safeStorage. Keys are never sent with each request. The phone lists which connections the PC has, by name only.
- Plan and Act can use different models, as in Cline: a strong reasoning model to plan and a cheaper one to act.

### Notifications, decided

- While a task runs, the phone holds the channel in a foreground service, as `ReplyKeepAliveService` does for replies, and shows local notifications for approvals and when the task finishes.
- When Orbit is closed, optional UnifiedPush (for example ntfy) wakes it. That needs no Google account or Firebase project, which suits a GitHub-only app.

## Phased plan

1.0 ships the Android app with bulk photos and without PC pairing. Orbit Desk arrives with 1.1, when both halves are public and can be paired by anyone.

### 1.0: the Android release (now)

- Raise image caps to the documented numbers for Claude, OpenAI and Gemini; keep grids for small-cap providers.
- Hide the pairing and Ask your PC entry points behind an off-by-default flag. The PC side isn't public yet, so nobody else could use them, and an unusable feature costs trust in a first release.
- Lead the README with the pitch: free AI on Android with a free Gemini or OpenRouter key, hundreds of photos in one message. Add screenshots and a 20-second clip.
- In-app update notice that checks GitHub Releases, since there is no Play Store to update it.
- Finish the six security holds already in progress, then sign and publish (both stay the owner's steps).

### 1.1: Orbit Desk and search

- Desk: the `bridge/` port of pairing v2 into orbit-desktop, QR pairing, the Noise channel, Wi-Fi and Tailscale routes, streaming with resume, diff and command cards, auto-approve levels, keys sent once, local notifications.
- Desk on macOS and Linux, plus `orbit-desk serve`.
- Phone: Files API uploads for Claude and Gemini, batch mode with progress and resume, web search and page reading, the "Make a file" action.
- Gate before release: a security review of pairing and the channel, and a test from a phone on mobile data over Tailscale.

### 1.2: anywhere, and tools

- The open-source relay, self-hosted, so Desk works without Tailscale.
- MCP: a client on the phone for remote servers, and stdio plus HTTP servers on Desk, with the Playwright browser server in a curated list.
- Long-running process and git tools on Desk; UnifiedPush wake-ups.
- Drive other agents through Desk over the Agent Client Protocol, which Claude Code, Codex, Gemini CLI and OpenCode speak, so one phone app can steer any of them.

### 1.3 and later

- A hosted relay if the owner decides to run one (cost and account are open questions).
- Voice-first tasks ("run the tests and tell me what failed"), tablet layouts for Desk, more languages.

## Android improvement list

Found by reading the 1.0 candidate (`orbit/cloud-security-20261211`). The top of each group matters most.

### Features

- [ ] Search across all chats, with an on-device index (today search works inside one conversation only).
- [ ] Update notice from GitHub Releases, plus Obtainium and F-Droid listings, since there is no Play Store.
- [ ] "Get a free key" walkthroughs for Gemini and OpenRouter that open the right page and test the key when pasted.
- [ ] Per-chat usage and cost estimate, and a warning before a large photo batch.
- [ ] App lock with fingerprint or face, and a no-screenshots option for temporary chats.
- [ ] Pin chats and group them in folders beside Projects.
- [ ] A quick-settings tile and widget action that opens the camera straight into a new message.

### UX and design

- [ ] Optional Material You colours taken from the wallpaper (not present today).
- [ ] A short first-run tour: pick a provider, paste a key, send a photo.
- [ ] Branch view for edited and retried messages, so the arrows have a map.
- [ ] Clear empty states and errors that offer one next step, matching the plain wording already used.

### Performance

- [ ] A Baseline Profile with profileinstaller for faster cold start and scrolling (none today; R8 is already on).
- [ ] Split `ChatViewModel` (3,522 lines) and `ChatScreen` (4,872 lines) by feature: composer, message list, attachments, PC. Smaller state reduces recomposition and makes changes safer.
- [ ] Decode and downscale photos off the main thread, a page at a time, for 500-photo batches.

### Security

- [ ] Replace the hand-written BigInteger X25519 in `CompanionCrypto` with the platform's X25519 on Android 13 and up and a vetted library below that. BigInteger maths isn't constant-time.
- [ ] Move the companion channel to Noise IK (see the transport section).

### Accessibility

- [ ] TalkBack labels on every icon button, and a test pass with TalkBack and Switch Access.
- [ ] Check layouts at 200% font size and with reduced motion.
- [ ] Keep touch targets at 48 dp or more, including reply actions.

### Languages

- [ ] Move all text to string resources (the app ships English only) and add Simplified Chinese, Korean and Spanish first.

## Research: rivals and what users think

| Product | How it works | What users like | What users complain about | What Orbit takes |
| --- | --- | --- | --- | --- |
| [Cline](https://docs.cline.bot/core-workflows/plan-and-act.md) | Open-source agent in VS Code, JetBrains, a CLI and an SDK. Plan is read-only; Act edits and runs commands; separate models per mode. | Plan before act catches bad approaches cheaply; every step is visible; [checkpoints](https://docs.cline.bot/core-workflows/checkpoints.md) in a shadow git repo with three kinds of restore; bring your own key. | [Token cost](https://dev.to/pickuma/cline-review-the-open-source-autonomous-coding-agent-for-vs-code-in-2026-5h29) with no monthly ceiling; approval fatigue until users learn to [auto-approve](https://docs.cline.bot/features/auto-approve.md); YOLO mode is labelled dangerous. | Plan and Act with models per mode, checkpoints, granular auto-approve without YOLO |
| [Codex from anywhere](https://openai.com/index/work-with-codex-from-anywhere/) | ChatGPT mobile app (preview, May 2026) connects to Codex running on a Mac or a remote host through a relay; files and keys stay on the host. | Live state on the phone: threads, approvals, diffs, terminal output, screenshots. | macOS host only at launch, Windows "coming soon"; needs a ChatGPT account. | Live diffs and approvals on the phone; Windows first |
| [Claude Code Remote Control](https://code.claude.com/docs/en/remote-control) | The local session dials out over HTTPS to Anthropic's API, which routes messages to claude.ai or the Claude app; no inbound ports; QR to connect. | Full local environment remotely; terminal and phone in sync; push for permission prompts. | Needs a paid Claude plan; sessions can drop when the PC sleeps or the network changes. | Outbound-only connections, QR pairing, push only when action is needed |
| [Happy](https://github.com/slopus/happy) | Open-source (MIT, about 24.7k stars) phone app plus CLI wrapper for Claude Code and Codex, with an encrypted relay and push server. | Works with existing subscriptions; open source; encrypted sync; multiplayer sessions. | Encryption scheme and pairing are not documented on the main page; many open issues (689). | Relay that sees only ciphertext; drive other agents later through ACP |
| [Desktop Commander](https://unpkg.com/@wonderwhy-er/desktop-commander@0.3.5/README.md) | MCP server for terminal, processes, file edits and search; remote mode for ChatGPT and Claude web. | Long-running processes, edit blocks with diffs, big-file and spreadsheet support. | Not a sandbox: folder limits don't cover terminal commands and can be bypassed; tool arguments logged unredacted. | Its process tools as an idea; itself only as an optional MCP server behind Orbit's approvals |
| [RikkaHub](https://www.promptquorum.com/power-local-llm/rikkahub-review) | Open-source Android chat client (AGPL-3.0, about 7.4k stars per that review). | MCP, web search with your own key (Exa, Tavily, Brave and others), a built-in Linux workspace, branching. | Manual setup of format, base URL and model; rejects feature pull requests. | Search and MCP parity, with Orbit's guided setup as the difference |
| Chatbox | Cross-platform multi-provider chat client (about 42k GitHub stars, from earlier research in this project). | Broad platform reach. | Not checked in this pass. | Nothing new; Orbit competes on Android polish and bulk photos |

As of December 11, 2026. Star counts and features change often.

## Decided and open

### Decided

1. Positioning: free AI on Android with any key, bulk photos, and a PC agent you drive from the phone.
2. Bulk photos use each provider's documented limit, the Files API and batch mode; grids stay for small-cap providers.
3. Orbit Desk is orbit-desktop (Electron and TypeScript) made cross-platform; the Python companion is ported into it and retired.
4. Pairing by QR with saved X25519 keys; a Noise IK channel; Wi-Fi, Tailscale, then a self-hosted relay.
5. Approvals: every diff and command shown; auto-approve only reads and in-folder edits; no YOLO mode; risky commands need a second tap and biometrics.
6. Model calls and keys live on the PC; the phone can send a key once.
7. 1.0 hides pairing; Desk ships with 1.1.

### Open

- [ ] Who runs a hosted relay, and on whose account, if anyone. Self-hosting covers 1.1 and 1.2.
- [ ] Firebase push versus UnifiedPush only.
- [ ] Which Noise library on Android and in Node.
- [ ] Code signing for Windows and macOS builds (costs money; unsigned builds warn on install).
- [ ] Product name for the PC side: Orbit Desk, or keep "Orbit" for both.
- [ ] Whether the Python companion has anything worth keeping beyond pairing, approvals and the allowlist; check before deleting it.
- [ ] Whether to publish the companion's protocol as a document so others can build PC sides.
