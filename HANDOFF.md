# Handoff

Where Orbit for Android stands after the December 2026 integration work. Nothing here has been tagged or published as a release.

## Waiting on owner

- Publish the next release, then write here that it is live. README rewrites wait for that.
- Register for [Android developer verification](docs/DEVELOPER-VERIFICATION.md).
- Test on a real phone: TalkBack, Wi-Fi pairing with Orbit Desktop, and updating the signed 1.1.0 app.
- After profiles are merged: on a real phone, save a key in a second profile, switch back and forth, and check that each keeps its own.
- After tools are merged: on a real phone, add a public tool server that has a sign-in page, sign in, and check that the browser returns to Orbit.
- After pictures are merged: make one picture with an OpenAI key and one with a Google key (a few cents), and compare the shown price with the bill.
- After live voice is merged: on a real phone with an OpenAI key (a few cents), talk for a minute with the speaker and with headphones, interrupt an answer both ways, take a call, and compare the shown cost with the bill.
- After scheduled prompts are merged: on a real phone, save one a few minutes ahead, close Orbit, and check the notification and the new chat. Try it once more after a restart of the phone.
- After provider codes are merged: on two real phones, show a service as a QR code on one and scan it with the other.
- After chat sync is merged in both apps: on a real phone and PC, turn it on in both, choose one chat, write on each side, then write on both with Wi-Fi off.

## Tools

`mcp/ToolLoop.kt` runs the tools of one reply; `ChatViewModel.toolLoop` connects it to the chat. A tool is saved as used before it is started, and
nothing repeats one by itself: after a stopped attempt that used tools, **Try again** asks about each. Signatures that some OpenAI-format gateways add for reasoning models are not sent back.

## Chat sync

`desktop/ChatSyncRules.kt` decides what travels and how the PC's version joins a chat; `ChatSync.kt` decides when. A chat has the same id on both devices.
The rules are in the desktop repository's `docs/PROTOCOL.md`, and `chat-sync-v1.json` in the test resources is a copy of its fixture: change both or
neither. The phone never removes a message because of the PC. Sync runs only while Orbit is on screen.

## Chat screen files

`ChatScreen.kt` puts the screen together and keeps the composer and the reply actions, which source tests read there. Its parts are `ChatDrawer`,
`ChatScaffold`, `EmptyChat`, `MessageItem`, `AttachSheet`, `PromptDialogs`, `ChatPages` (Settings and its pages), `ProjectPages`, `ChatPickers`,
`SavedModels` and `voice/ChatVoice`. `ChatViewModel.kt` keeps the state, startup, saving and the calls other packages use; the rest is in
`ChatViewModel*.kt` by subject, as extensions. Keep every source file under 1,500 lines.

## Provider codes

`model/ProviderCode.kt` reads and writes `orbit-provider:v1:` codes; the format is in `docs/PROVIDERS.md`. `write` has no way to take a key: keep it so.
The camera and picture reading is the one from pairing (`DeskQr.kt`).

## Live voice

`model/LiveVoice.kt` holds the speech models, their prices (read on 2026-12-23) and every message of OpenAI's Realtime API that Orbit uses.
`voice/LiveSession.kt` runs one conversation without Android, so its tests need no phone. `LiveAudio.kt` is the microphone and speaker and has only been
compiled. `network/LiveLine.kt` is the connection. OkHttp stays at 5.4.0 until the app compiles against Android 37.

## Scheduled prompts

`schedule/ScheduledPrompts.kt` decides what is sent and when, with an injected clock. `PromptWorker.kt` is the only part that knows WorkManager.
The list notes a request on disk before it goes out, so a run that was cut off is reported and never sent twice. Answers wait in the same file
until `ChatScreen` hands them to `syncChats`, because only the open app writes the chats. Only the open profile's prompts run.

## Usage

`model/Usage.kt` adds up the saved chats with `ChatSpend`, the same rows as Chat info, and `UsageTest` holds the totals to that. Edited or regenerated
replies are shown apart. Chats are the only record, so a deleted chat takes its costs with it.

## Pictures

`model/Pictures.kt` holds the image models, their published prices and token counts (read on 2026-12-23): update them there. `PictureMaker.kt` sends
one request and never repeats it; `ChatViewModel.makePicture` only accepts the exact quote that was on screen. No real account has been used yet.

## Formulas and diagrams

Replies draw LaTeX with Orbit's own code (`ui/math`) and Mermaid in one hidden, offline WebView (`ui/diagram`). After a change to either, or to
`assets/diagram`, run `:app:diagramDeviceTest` on an emulator: CI has none. Chemistry (`\ce`), mind maps and WebView below 94 show the source.

## Profiles

`Profiles.kt` gives each profile its own files, cache, preferences and Keystore names, and `OrbitApp` picks the profile before any store reads.
Always ask a context for its storage. In a new activity or service, override `attachBaseContext` with `inOpenProfile()`; name Keystore keys with
`profileKeyAlias`. Switching ends the process, because stores and view models keep the old profile in memory. Databases are not covered yet.

## Names and old pictures

Debug builds use the ID `io.github.orcaonmars.orbit.debug`. An older debug install stays beside it with its own data; remove it by hand.
The code package keeps the app's first name, and `AboutOrbitTest` fails if that name shows up in text people read. The 1.1 and field-notes
screenshots are gone. After a change to a screen, run `python scripts/capture_screens.py` to draw the README, page, store and banner
pictures again. The [photo demo](#readme-photo-demo) has its own option.

## Android landing page and guides

The [project page](https://orcaonmars.github.io/Orbit/) is live. GitHub Pages builds it from `main`, `/docs`, and its address is the
website in the repository's **About** panel. The [desktop page](https://orcaonmars.github.io/orbit-desktop/) works the same way.
Each push to `main` publishes the page again, so check the demo, screenshots and release link there after a change.
No release, tag or separate web build is needed.

Run `python3 scripts/check-pages.py`. The page shows real app captures only: no video,
glow or gradients, and one Tide button (the APK download). Keep the font license. When the next APK ships, recheck photo links and pairing
before changing the site, both READMEs, [FAQ](docs/FAQ.md) or [pairing guide](docs/DESKTOP-PREVIEW.md).
See [provider setup](docs/PROVIDERS.md), [Ollama](docs/OLLAMA.md) and
[starter issues](docs/GOOD-FIRST-ISSUES.md).

## README photo demo

The [ten-second demo](docs/brand/photo-fares.gif) is the real chat screen reading 200 fictional train tickets.
Run `python scripts/capture_screens.py --demo` to draw it again; it needs ffmpeg. The reply is simulated and nothing
is sent, so this is not a speed test. The tickets are in `DemoFares.kt`; the steps and captions are in `DemoCaptures.kt`.
Keep the [still](docs/brand/photo-fares.png) available for reduced motion.

Keep the [English](README.md) and [Simplified Chinese](README.zh-CN.md) download links on
`releases/latest`. The 1.1.0 APK supports chat and photos. Check the published APK for photo
links and Fleet before changing the source-build instructions in either language.

## Reply usage

`ReportedUsageTest` checks final provider counts, cache reads and writes, and gateway
credits. Stream snapshots are not additive. An interrupted reply or malformed usage block
must never turn into a zero charge. Only the built-in chat endpoint that needs the usage
opt-in gets the extra stream option. No separate request is sent.

**More options > Chat spend** is a read-only snapshot. Finished requests on the visible
path count, and so do failed ones that went out in full to a hosted service that didn't
clearly refuse them (`RequestSteps.mayBeCharged`). A failed one has no amount, only an
unknown cost, and never makes the spending cap ask. Stopped replies, and those cut off
because Orbit closed, aren't recorded. Comparisons and photo reads are separate; reusing
local photo notes does not charge them again. Hidden versions and earlier interrupted attempts
are not a billing ledger. Credits stay separate from estimated USD; unknown is not zero.
Receipts never enter the next prompt, portable backup, imported chat or new branch.
Temporary receipts live only as long as their chat.

`ReplyPricing` uses provider counts and standard rates checked December 17, 2026:
[direct chat](https://developers.openai.com/api/docs/pricing/),
[Messages](https://platform.claude.com/docs/en/about-claude/pricing),
[Gemini](https://aistudio.google.com/docs/pricing) and
[gateway credits](https://openrouter.ai/docs/cookbook/administration/usage-accounting).
Exact service and model only. Net cache savings subtract write premiums. Missing write
lifetimes, unknown tiers or unsupported prices leave cost blank. Recheck Gemini 4 write
pricing before enabling estimates on or after January 12, 2027.

## Android feature parity

The [mobile comparison](docs/FEATURE-PARITY.md) records the reviewed source snapshot, official references and five ranked follow-ups. See [chat backup files](#chat-backup-files) for the first follow-up. Phone-only checks are separate from JVM and Compose results.

## Android screen polish

- Every empty chat shows the Orbit mark and a greeting based on local time. An ordinary one then lists the
  screenshot stack, three recent chats and the photo limit, which comes from `ImageLimits.batchCap` and
  `PhotoReadingPlan.perRequest`, the same numbers sending uses. The greeting
  changes at 05:00, 12:00, 18:00 and 23:00, and refreshes on return. Only an ordinary configured
  chat uses the profile name. Setup, temporary and project chats keep their own labels.
  Titles and empty states are Geist 600. So is the web page.
  Check actual TalkBack heading navigation and system contrast on a phone.

- Night and the launch window follow [Orbit Desktop’s Observatory palette](https://github.com/orcaonmars/orbit-desktop/blob/main/docs/DESIGN.md). Keep the phone’s type scale, Paper, pure black and saved accents. New installs start with Tide; an accent is saved only when someone changes it, so a phone that never saved one follows the default. Wallpaper colors must pass contrast on tinted rows too. `NightFieldContrastTest` checks the drawn edges of the form and both search inputs at 200% text size.
- The theme now supplies the outline icon family, Markdown colors and code type, Material and custom corner shapes, spacing and tap targets. One mark, the C and a flat dot, identifies Orbit everywhere and turns while it works. After changing the launcher icon, run `BrandMarkTest` with `ORBIT_WRITE_ICONS=1` to write the store icons again. Use the existing reduced-motion tokens.
- Run `:app:testDebugUnitTest` and `:app:lintDebug`. The debug JVM tests include Compose rendered on a simulated 320 dp window at 200% font scale, and check text layout, accessibility semantics and clicks. This is not an on-device screen-reader pass. Gradle stages the API 35 runtime before the debug tests; keep its image version aligned with Robolectric when upgrading.
- The Desktop panel now keeps long PC names, connection errors and navigation in the scrolling content. Fleet shows actual turn usage separately from status; the displayed count can exceed the limit after a follow-up. Pairing still requires fingerprint verification. Saved Companion file links now open from the same Orbit Desktop destination.
- Chat keeps the system text scale. At compact sizes the composer scrolls from its action row, saved prompts use one scrollable list, and the attachment choices stack. An unreadable assistant library is distinct from an empty one; the editor only reports success after the write finishes.
- New turns, the Send/Stop glyph, sheets and menus use Material 3 Expressive spatial spring values via public Compose springs. The pinned Material version keeps its motion scheme internal. `TurnMotionTest` covers 200% text, keyboard focus, reduced motion and one light tick per send or successful copy. Check actual haptic feel and the system vibration switch on a phone.
- Turning system animations back on does not fade an already-open chat or Settings page again. A new page still fades in. `PageArrivalTest` checks that the current keyboard action stays focused and usable at 200% text size.
- The voice panel keeps mute, end and the current action in reach as captions scroll. The middle button finishes a turn, interrupts playback or starts listening. On a phone, check TalkBack focus order at large text sizes and try reduced motion.
- First run offers Gemini, OpenRouter's free models, a PC model, then the rest. Google's terms (effective March 23, 2026), pricing, billing and key pages were read on December 23, 2026; no official page gives a setup time, so the row doesn't either. Check the wording again when those pages change.
  Orbit reads a copied key only when someone taps Paste key, and asks for the microphone only for dictation or voice chat. `FirstRunFlowTest` covers both, and that nothing is sent before setup.
- In short windows, Settings scrolls the title and search with the results so a row can still be tapped above the keyboard. First-run choices report their position, setup headings support screen-reader navigation, and saved providers and model selections expose one action each. In addition to `SetupAccessibilityTest`, check real keyboard resizing and TalkBack announcements on a phone.
- Settings sheets now use the shared form fields and confirmation dialogs. Model discovery keeps successful empty catalogs distinct from failures, and cancellations do not replace newer results. The compact-window JVM tests exercise settings search, long provider labels, model retries, document progress and the project drawer. They check the effective text scale even in separate dialog windows.
- Personal, memory, projects and diagnostics distinguish a missing file from an unreadable one. Retry reopens only the affected list or saves its latest edit; it never reloads an active conversation. Privacy counts wait for successful reads.
- The launcher widget has separate chat, photo and voice targets at its 180 × 50 dp minimum. The Orbit mark and spoken label take the place of text that would clip. The widget, long-press shortcuts and Quick Settings tile reuse the running app without clearing its task. Photo and voice only prepare a draft. If a launcher cached an older shortcut that no longer opens, remove it and add it again.

## Crash reports

`CrashReports` writes the error's type and code locations to one private file and offers it at the next start. It leaves out the
error message, which can quote a chat or a key. Orbit never sends it: GitHub or the mail app opens with the text filled in.

## New versions

`UpdateCheck` asks GitHub for the newest release number, only after a yes and at most once a day, failed tries included. It never downloads
or installs. A release tag must be plain numbers, such as `v1.2.0`, and not a pre-release, or nobody is told.

## Names for screen readers

Compose tests use `createNamedComposeRule()` instead of `createComposeRule()`. It fails when
a control has no text or label, at any state the test visits. Icons beside text stay unlabelled.
Text fields need a label that remains after typing; a placeholder isn't enough.
`EveryControlHasANameTest` opens the pages and sheets the other tests skip. Add new ones there.
`ReplyAnnouncer` says "Responding" once when a reply starts and "Response complete", "Response stopped" or "Response failed" when it ends.
While a reply is written, Stop is the first control TalkBack reaches in the message area. Copy under a reply says "Copied".
Check actual TalkBack speech on a phone.

## Organizing and sharing chats

- Search in the drawer covers saved and archived chats, project names, visible message text and attachment names. Selecting a passage opens Find in chat. A project can be opened directly or assigned from a result, including an archived one.
- The chat menu shares one chat or saves it as Markdown. Project export includes the chats visible in that project; Settings exports the saved history, including archived chats. Neither export includes temporary chats, unsent drafts, earlier versions, project instructions or attachment files.
- A large share uses a read-only document grant rather than putting the transcript into the share intent. Temporary chats never use this cache. The next chat screen startup removes cached shares over a day old.
- An answer's **More actions > Share as image** shows the picture before it goes anywhere (`AnswerPicture.kt`). Everything has to show in a still picture, so `LocalStillPicture` hides the buttons, wraps code, narrows tables and shrinks what is still too wide. It uses the same share folder, and temporary chats don't offer it. `AnswerPictureTest` draws one; its file grant check, like the one for chats, fails on Windows and passes on CI.
- Test with the debug JVM suite and lint. The compact-window tests exercise search navigation, accessible filing, the document picker and share grants. Check recipient app behavior on a phone separately.

## Project file priority

In a project, move files up or down to choose which text fits the 40,000-character limit.
Tap a file to see the included text and what stays on this phone. If no text fits, only the
file name is listed in the request. Moving a file changes its saved position, not its contents,
and sends nothing. Web-enabled turns still skip project files.

Check the order after reopening and use **Try again** if saving fails. On a phone, confirm
TalkBack announces file positions and keyboard focus follows a moved file at 200% text.

## Chat backup files

Settings → Back up chats checks the portable JSON before showing the file picker. The restore limit
is 20,000,000 UTF-8 bytes, including JSON escapes. A larger history stays on the phone; Markdown
is an alternative for reading, not a restorable backup. Chat text, versions and archived chats
are included, not temporary chats, drafts, attachment files, device paths or connection settings.

The picker holds only an in-memory snapshot. A changed history, lost process or cancelled picker
can’t trigger a fresh write. Orbit requires a new, empty destination and reopens the saved
file to verify every byte. Restore reads only a chosen document, skips existing chat IDs and
reports additions only after a successful history save. Check on a phone with local and cloud
document providers, including delayed reads, cancelling the picker, and rotating before picking
a destination.

## Imported chat text

Open **Settings → Data controls → Import chats**. Choose a ChatGPT export (zipped, or its
`conversations.json`), or a backup from RikkaHub, Kelivo, Chatbox or Cherry Studio. Review the count and tap
**Import** to save, or cancel without any copies. Nothing is sent during import. Continuing
a saved chat later can share its history with the selected provider. The open draft stays put.
If the history changes before confirmation, choose the file again to refresh the count.

`ChatHistoryImportTest` covers a real store reopen, repeated imports, interruptions, delayed
writes and draft isolation. `ChatHistoryPickerTest` covers the Settings action, cancelled or
invalid picks and the review dialog at 320 dp / 200% text. On a phone check TalkBack,
rotation in the system picker, and losing access to a delayed document.

The [data export](https://help.openai.com/en/articles/9106926) can contain one conversation JSON
file or several numbered files. The local reader uses the active path from `current_node` to the
root of `mapping`. Without a pointer it accepts only a single, unbroken path. Cycles, broken links,
ambiguous branches and chats without visible text are counted separately from duplicate chats.
Local IDs are hashes of the source IDs, with ordered text as the fallback for a missing chat ID.
A later copy does not overwrite earlier edits. This is a one-way import, not a sync.

`ChatHistoryFileTest` uses synthetic exports. Only visible user and assistant text, titles,
dates and archive status can come across. Attachment references, tool output, settings and
hidden instructions do not. Recognizable credentials and email addresses are masked, but
a transcript can still contain private information. The reader processes one chat at a time
and rejects oversized input, including files over 128 MB, more than 5,000 chats, more than
50,000 new messages or more than 10 million characters of retained message text.

### Backups from other apps

`AppBackups` opens the archive and `AppChats` reads each app's messages. Both only pick named fields, so settings, keys,
reasoning, tool results and system prompts are never kept. Only the shown version or branch of a reply comes across. A file is
listed by name under its message as missing, and the review counts files and tool steps before anything is saved.

| App | Read | Refused, with a message |
| --- | --- | --- |
| RikkaHub | `rikka_hub.db` with its log, new and old layout | |
| Kelivo | `database/kelivo.db`, older `chats.json` | encrypted `.kbackup` |
| Chatbox | JSON export, ZIP versions 2 and 3 | later versions |
| Cherry Studio | version 1 `data.json` and `.bak`, version 2 `cherrystudio.sqlite` | version 1 "direct" backups |

An archive is copied to `cache/chat_imports` while it is read and deleted right after. The layouts come from each project's public
source on December 23, 2026, and the fixtures in `AppBackupsTest` are written by hand. No backup made by the real apps has been tried yet.

## Online backup

`backup/` holds `SealedBackup` (the file format), `WebDavFolder` (requests) and `OnlineBackup` (the steps). Android's HTTP client
refuses WebDAV's own commands, so only `GET` and `PUT` are used: the folder must exist, and there are two fixed names,
`orbit-chats.orbitbackup` and `orbit-chats-earlier.orbitbackup`. Each write is read back. The latest file is copied aside first,
unless it is a broken upload. A file this phone didn't make is replaced only after a yes.

The format is `ORBITBK1`, rounds (4 bytes), salt (16), nonce (12), then the gzipped chat backup under AES-256-GCM with that
header as extra data. The key is PBKDF2-HMAC-SHA256 with 600,000 rounds. The phone keeps the key and the server sign-in encrypted
with Android Keystore, never the backup password. Tested against a server written for the tests, not yet against Nextcloud.

## Merged

| PR | What it did |
| --- | --- |
| #33 | Motion: calm shared motion tokens, stable Markdown while a reply streams, reduced-motion support, and a test that holds the composer border to the tokens. |
| #34 | Icon: the new Orbit mark on the launcher icon, splash screen, themed icon and Quick Settings tile. |
| #35 | Fleet budgets: a PC fleet task's time budget shows on the phone (for example "2 h left"). The field is optional, so older desktop builds still work. |
| #36 | Polish from a screen sweep: a shorter OpenRouter line in the provider list, and a folder icon for Orbit PC Companion so it no longer shares the Orbit Desktop icon. |

### From other sessions

#37 to #41 came from a parallel session on `codex/android-fixes` and were merged by it:

- #37: the USB connection closes when Companion pairing is cancelled.
- #38: a test waits for chat writes before checking stream recovery.
- #39: the Wi-Fi address shown in Companion setup is accepted.
- #40: stale PC status clears when checking a connection or pairing.
- #41: Privacy shows saved personalization and explains when it is sent.

#32 added 41 tests from a cloud session; it was re-run on current main before it was merged.

### Finishing the Codex QA and security work

An earlier Codex QA session stopped mid-investigation. Its findings were checked against main, and the ones still open were fixed:

| PR | What |
| --- | --- |
| #42 | A provider error that echoed the API key was shown and saved in the chat as is. Errors are now redacted with the keys used for that request, including after all backup keys fail or the request throws. The error log also redacts the model, server, service and source, so a key echoed as a model ID no longer survives in Copy report. |
| #43 | An image saved just as its chat was cancelled stayed on the phone with nothing pointing at it. The importer now deletes it if the result never arrives. |
| #44 | At font scale 2 on a small screen, the Delete everything dialog squeezed its DELETE field out of sight. The body now scrolls above pinned buttons, and the keyboard's Done closes it. |

Already fixed on main before this pass: backup and device-transfer exclusions, per-service key drafts, the DOCX expansion budget, pairing key cleanup, and marking a PDF partial when a compressed stream is damaged.

### Fleet turn limit

| PR | What |
| --- | --- |
| #46 | A PC fleet task shows the turn limit the owner set. When an approved step runs one turn past it, the phone shows the turns used over the set limit instead of raising the limit. Turn counts are read as Long, matching the other parsed task fields. |

### Guidance from the phone

| PR | What |
| --- | --- |
| #48 | A PC fleet task that is running, queued, waiting for a key or paused has **Add guidance**. The note goes to Orbit Desktop as `fleet.steer` (desktop #77), and the task reads it on its next turn. When the PC refuses, the phone says why in its own words; an older PC asks for an Orbit Desktop update. |
| #49 | New text tasks can run on LM Studio or Ollama on the PC, which need no API key (desktop #55). The hint under the form says so. |
| #50 | A PC fleet task waiting on a question shows it, with an answer field. The answer goes to Orbit Desktop as `fleet.answer` (desktop #79) and the task continues. A request from an agent program can be answered on the phone too ([how](#agent-requests)). |

### Leftover branches

| PR | What |
| --- | --- |
| #51 | Four finished branches from December 13: long-press and TalkBack Pin and Archive on drawer chats; one retry after the wait the server asks for (up to 20 s) when a provider is busy before any reply arrives; the desktop's continuity word (Watching, Restarted, Needs you, Paused, Done) on PC fleet and coding tasks; and a pairing code from a newer Orbit Desktop asks for an update instead of a rescan. Main's strict fleet status and task state parsing was kept. `orbit/burst-android-staging` only merged two of these. |

## Android chat quality

- See [the 2.0 chat audit](docs/AUDIT-2.0.md). Comparison retries use the selected question, not the newest turn. If the service changes, switch back before retrying. The latest partial answer and regenerated comparisons stay in Versions.
- Stopped replies have a separate local identity from their retries. The request id still supports safe retries on the server. Each network attempt ends after ten minutes without new output, and after an hour in any case, in addition to its shorter socket timeouts. A reply that keeps streaming is not cut off.
- Long photo messages use a scrollable preview row, not one bitmap per attachment. Check both ends of a 500-photo batch with `BatchPhotoLayoutTest`.
- Tap a photo in a message to see its whole frame, then **Go to…** to enter its number in that message. Numbers follow the original attachment order, even when names repeat. Previews load only from private copies and stay read-only. Check both edges of a wide receipt, Back and TalkBack focus on a phone.
- The draft stack shows the count and at most three private thumbnails. Tap to review the batch, or use **Show individual photos** for the original numbered strip and separate remove buttons. **Remove from draft** only unstages the displayed photo, never the source image.
- Before a multi-round read, the tray distinguishes original photos from grid images and shows the extra request count. For example, a ten-image limit fits ten grids of up to four photos each, so the 200-photo demo uses five reading rounds before the answer.
- During a multi-part read, the caption and ring stay next to **Stop** even when the transcript scrolls. The caption names the current range and the ring tracks completed parts. `LivePhotoReadingLayoutTest` checks a stalled 200-photo read at 200% type. On a phone, check spoken progress, insets with the keyboard open, and Stop and Retry.
- In a finished reply, tap **photo 37** to open the original numbered photo from that question. Comparisons share its order. A missing private copy still has a number; it never redirects to a file or site from the answer. Check inline link activation and focus when closing the viewer with TalkBack on a phone.
- Numbered grids are opaque. Each JPEG uses one sheet buffer; the canvas releases it immediately on success or Stop. Check both paths with `PhotoGridSurfaceTest`.
- Each photo part owns one set of temporary grids. Stop discards them, even at the file handoff. Retry can reuse up to 128 completed parts while this screen is alive; a lost connection no longer sends the remaining parts.
- File names, sizes and types are read off the main thread. Revoked access shows a recoverable message without provider details. The import handoff still owns cancellation cleanup.
- The chat owns picker, camera and inbound share copies. Rotation keeps the selection running; a new process restores completed draft copies only. Send waits until the selection finishes.
- Very narrow screenshots respect the same 1,568-pixel edge as other photos. JPEG quality falls only if the encoded copy exceeds 1,500,000 bytes.
- The composer, preflight and send now agree on one image budget. At a 192 MiB heap, at most eight encoded images go in a request. A smaller saved limit still wins.

### Follow-up questions

A finished answer offers two short questions picked on this phone. Tap one to fill an
empty message box, edit it, then press Send yourself. An older answer gets a reply
number, not a quote. Hide the questions in **Settings → Appearance**.

Temporary chats, comparison replies, unfinished answers, PC actions and screenshot
tables have no suggestions. The app makes no extra request. Check keyboard focus
and TalkBack at large text sizes; `FollowUpLayoutTest` exercises the 320 dp layout.

### Recent screenshots

Choose **+ → Recent screenshots**, then select screenshots in Android’s local picker.
Only selected images with a capture time after the most recent user message appear,
oldest first. A first chat uses the past 24 hours. Temporary chats use their own cutoff.
The picker can hide names and album details, so review the strip before **Add all**.
Use **Photos** directly if the picker omits capture dates or doesn’t recognize a name.

No gallery permission or background scan. The selection lives in memory across rotation,
not a process restart. **Add all** rechecks access and stages private draft copies only.
Send stays separate. Check picker album names, revoking access and actual TalkBack on a phone;
the JVM coverage uses a synthetic provider and a 320 dp window at 200% text.

### Screenshot result formats

The preset text is part of the editable question. Its table header determines the fields.
Only the question can select a format. A malformed row or an out-of-range photo number
rejects the entire structured result. Omitted photos are counted, not guessed. Receipt
totals and currencies marked as inferred become “Not visible”. CSV cells are quoted and
formula-like values are escaped. Timelines and draft notes use plain text.

`ScreenshotResultsTest` checks 200 synthetic receipts, uncertain values, source numbering,
size limits and exported text. The format layer itself neither sends photos nor writes files.

With photos attached, **Receipts**, **Chat timeline** and **Notes** prepare the editable
question without sending. Tap the selected option again to remove its instructions.
Press Send, then review the result and tap a photo number to check the source.
Interrupted, filtered or malformed tables stay plain text.
Temporary chats can review but not save. Save CSV or Save text uses the system picker
for a new, empty file and verifies the bytes before reporting success.

`ScreenshotRepliesTest` covers 200 photos, 320 dp at 200% text, keyboard navigation,
draft preservation, canceled and stale picks, and refusing a nonempty destination.
Check real storage providers, rotation during file selection and TalkBack on a phone.

## Delayed chat saves

- Deleting a chat changes the open editor only if that chat is still selected when storage
  finishes. Text and staged photos stay with the current saved or temporary chat. A failed
  delete leaves the original chat and files available.
- `ConversationWriteOrderingTest` delays a real history write while the user switches chats,
  edits a draft or deletes another chat. It checks both the visible editor and a fresh reopen.
- A new chat or branch opens before its save, never after a later selection. Chat edits and
  imports share the deletion lock. A delayed reply saves the live list, so it cannot restore
  a deleted chat. Stop and privacy reset cancel sends still waiting for that lock.

## Android performance

- [Performance budgets](docs/PERFORMANCE.md) cover draft restoration after loading saved history. The JVM fixture checks 100,000 saved rows and an unmatched draft. It does not measure phone launch time.
- Scrolling no longer evaluates the edit policy for every row. The real menu and a 2,000-message chat are exercised by the native Compose budget.
- Paired idle checks use virtual time, a local encrypted peer and a synthetic notification watch. CI requires the four budget cases to run; check physical battery use on a phone.

## Goal plans from the PC

A Fleet task started by **Plan a goal** on Orbit Desktop carries `plan: { id, number, total }`
(desktop #213). The phone keeps a plan's tasks together in plan order and labels each
"Task 2 of 3 in a goal plan". Pause, resume, guidance and answers work as for any task. Stop on a
running plan task reads **Stop plan**, because the PC stops the whole plan. A malformed `plan`
is ignored, and the task is still shown. Combining the results into a goal branch and pushing
stay on the PC. `DeskFleetPlanTest` covers parsing, order and the label.

## Provider relay

The decision rules are isolated from sending. A turn can propose a different connection only
after the normal busy retry policy finishes. It needs an exact, ordered selection of two to five
distinct services, and each proposal needs a fresh decision. A larger window must be declared,
not inferred from the service name. Waits use a monotonic clock and never shorten Retry-After.
Temporary chats, web searches, unencrypted LAN links and uncertain failures do not qualify.
`ProviderRelayPolicyTest` covers refusal, Stop, stale approvals, ordering and expiry. No new
destination is contacted by these rules.

`ProviderRelayCarryTest` checks the text for a proposed handoff. Light keeps four complete
turns and Balanced keeps ten, with a short on-device digest of older quotes. Full keeps all
complete turns. All three include the new question and chat instructions, not saved profile
details, memory, other versions or hidden reasoning. Earlier replies can still mention private
facts. A photo question requires matching notes from every part; no image is included. Token
counts are estimates, not a bill. A payload that needs further trimming fails the budget check.

A stream can start a tool without producing visible text. `ProviderRelayStreamTest` covers
incomplete tool arguments, hidden blocks, refusals and malformed frames. The no-repeat
decision survives error cleanup and the ordinary retry and photo-reading paths.
Long service waits stop the photo batch rather than restarting it before the wait expires.

`ProviderRelayDispatch` requires a new review per connection and rechecks the live plan
before each text request. Stop, a changed plan or an uncertain send cannot start another
attempt. An error without a closing event separator, or a generic 500, 502 or 504, cannot
trigger a handoff. A visibly interrupted answer gets at most one non-streaming continuation. The
controller is tested separately.

Settings > Backup services turns this on. It's off by default. Pick up to four saved HTTPS
connections in order, plus Light, Balanced or Full history. It only applies to ordinary chat
turns. When the chosen service is busy or out of quota, the chat asks "Continue with X?" and shows
the exact text before anything is sent. "Not now" or Stop sends nothing. The next service uses its
own saved key. A notice says which service answered, and the chosen model stays the same for the
next message. `ProviderRelayFlowTest` drives this through the view model.

## Network cancellation

Stop takes precedence over a late connection result. Metadata checks use keyless loopback HTTP and require actual socket closure before the read deadline.

## Voice turns

- Start voice chat from the composer's **+** menu and choose **Push to talk** or **Hands-free** before recording. Push to talk starts with the mic off. Hold and release to send, or use the middle button to start and finish without holding. A final transcript and the matching release or Finish are both required. A brief tap on the hold area, a cancelled gesture, mute or an interruption discards the recording. Playback never restarts a manual turn.
- On a phone, verify that the microphone indicator goes out on release, mute, a call, leaving the app and permission loss. Try a quick tap, sliding off the hold control, Bluetooth interruption, the keyboard and TalkBack at 200% text. Check that a hands-free reply still resumes listening and that a manual reply does not. JVM fixtures drive recognition and playback callbacks without a live microphone.
- Reply playback asks for short-lived audio focus, checks for an installed offline voice and times out if the engine never starts. An interruption or a backgrounded app stops speech without starting the mic. Resume uses the current word when the service reports it, or the current short passage otherwise. On a phone, interrupt with another audio app and try a call, then pause and resume a long reply.
- Voice chat sends a final recognition result only into the same empty composer. Even when you finish while the recognizer is busy, partial words stay in an editable dictation draft or are discarded in hands-free mode. Interrupting playback while muted leaves the microphone off.
- Switching chats or leaving the app cancels listening. A failed on-device session needs a new tap before using the phone's speech service. JVM tests drive the Android recognition callbacks and timers without a microphone.
- On a phone, check a denied permission and retry, a missing speech language, backgrounding while talking, and interrupting a reply with the mic muted.

## Desktop task alerts

On the phone, open Orbit Desktop → Fleet and tap **Watch for an hour**. This is an opt-in
foreground watch of the existing encrypted pairing. It checks for new Fleet questions, Fleet
completion and shared project completion every 20 seconds. Its visible notification has **Stop
watching**. Task alerts never show a name, answer, question or output on the lock screen.
Opening one rechecks the ID on the paired PC and shows its current review screen. It never sends
an answer, accepts a step or starts a task.

Allow Android notifications before starting. The watch retries a lost connection at most three
times in a row, then stops. It does not start on its own, and ends after an hour, when Orbit is
dismissed or force-stopped, or when permissions or pairing are lost. Reconnecting checks current
states; it cannot replay events missed while offline. If a task has disappeared, open Fleet or Projects
for the latest list. Requests to add always-on alerts without an active local watch would need
a separately consented delivery route.

The JVM suite checks duplicate snapshots, cancellation, permission denial, notification tap
receipts and the large-type controls. Test lock-screen behavior on a real phone separately.

## Saved PC file pairings

Settings and the drawer now have one Orbit Desktop entry. Existing Companion users can open
**PC files** from pairing or Projects. This opens their original, separately approved read-only
connection. New installs cannot create a second pairing; rejection of an existing file link offers
a fresh code during that session. Forgetting Desktop does not silently remove a separate file grant.

A replacement keeps the saved file link and address until the PC proves the new pairing and
the phone confirms the encrypted record on disk. A failed write or cancelled replacement restores
the previous settings. Only a confirmed switch discards the old PC’s approvals, task previews and
chat request buttons. No Desktop key or folder grant is reused. `PairingWritesTest` and
`ChatViewModelCompanionTest` cover false receipts, cancellation, removal and delayed replies.

File and chat approval requests recheck the latest PC status at tap time. If availability is
being checked or the PC reports files disabled or unpaired, old taps do nothing. A failed
replacement cannot turn access back on. Recovery needs a fresh tap and a new PC decision.

### Local model addresses

In Orbit Desktop → Projects, connect on your home network and open **Local model server**.
Only a live, authenticated LAN pairing can suggest the usual LM Studio and Ollama addresses.
The server is separate from the encrypted task connection. Review the address on the PC first:
selecting it just opens an unsaved draft. No server lookup, credential transfer or connection test
runs automatically. Wi-Fi chats use unencrypted HTTP without keys. Disconnecting or changing the
pairing invalidates pending taps on the suggestions. Check real PC reachability separately.

### Desktop file review protocol

Only an encrypted hello with `fileReview: true` supports a review. An eligible folder also needs
`browse: true` on a fresh, unambiguous entry in `folders.list`. Each listing or text preview
requires its own one-minute PC decision. The phone uses opaque references, never a typed path,
and accepts at most 50 entries or 16 KiB of plain text. `DeskFileReadsTest` covers the wire contract.

In Settings → Orbit Desktop, connect to the PC and open Projects → **Browse shared files**.
Select a folder, choose **Share once** on the PC and tap **Check request** on the phone.
Every subfolder and every preview requires another decision. Cancel or leave to discard it;
reconnection does not replay requests. Nothing enters chat or storage. Older PCs without the
capability still support tasks, and a saved Companion link is offered separately.

Owner check: on a real phone, try an empty share, a nested file and a denied preview; then
turn off folder sharing during a request. Confirm the previous file link still needs its own approval.
The local checks use an encrypted loopback peer and 320 dp, 200% Compose layouts only.

## Requests for other lanes

- Keep phone folder starts and any public-page request separate. Starting in a shared
  folder never grants web access or permission to apply an edit.

## Checked by hand

Checked on an Android 14 emulator: welcome, the provider list, the Orbit Desktop pairing screen, the drawer, Settings and About.

The Delete everything dialog (#44) was checked on an Android 15 emulator at 360x640 dp with font scale 2.0, typing DELETE with the keyboard open, and again at normal size.

The Orbit Desktop dialogs set a secure-window flag, so screenshots and screen recordings of it come out black. That's intended.

The repository has no Android Fleet or Orbit Desktop pairing screenshot. The README uses three cropped app screenshots instead. The older welcome screen links to Orbit PC Companion, not the Desktop pairing panel.

## Temporary chat privacy

A temporary chat starts with saved profile details off. Tap **Temporary chat, profile off**
and confirm **Use profile** to include them for this chat only. The model can receive the
profile on normal turns, comparisons and retries. Web search pauses it, including on photos
and comparisons while the search switch is on. Changing the saved profile clears the choice.

Turning it off stops adding profile details to new requests. Earlier replies are still part of
the conversation and could mention those details. Start a new temporary chat to clear that
context. Orbit does not save the chat or include it in backups. A provider may keep requests.

Check on a phone: at large text sizes, focus the banner with TalkBack, cancel, opt in, rotate,
then leave the chat. A new temporary chat should start off without changing saved chats.

## Private connection reports

Connection failures and health details hide known credential values, including short, encoded and
labelled forms. Tests use generated markers, and the path-cleanup fixture uses a generic task folder.

## What's left

- **Old error log entries.** Entries saved before #42 are re-checked for key-shaped text when they load. A key with no recognisable shape stays in an old entry until the log is cleared.
- **Release.** The version reads 1.2.0 and its notes are written, but no tag or store build has been made.

## Pairing and phone requests

An open phone panel retries a dropped desktop connection after 2, 6 and 18 seconds. It authenticates
the saved pairing again and fetches a fresh task or Fleet view. It never repeats a pairing offer or
action. An unanswered decision stays marked for verification. Leaving the panel, backgrounding the
app or revoking the phone ends automatic retries. `DeskControllerTest` checks this against a local
encrypted peer using the [desktop v1 protocol](https://github.com/orcaonmars/orbit-desktop/blob/main/docs/PROTOCOL.md).

While Fleet is visible it reads a snapshot after five idle seconds. An update does not block typing.
Drafts belong to the displayed Fleet question and its [revision](https://github.com/orcaonmars/orbit-desktop/blob/main/docs/PROTOCOL.md#answering-a-fleet-question).
The phone checks the question again before sending. [Desktop #146](https://github.com/orcaonmars/orbit-desktop/pull/146)
accepts just one answer per revision, even across multiple phones. Older PCs and incomplete previews show the question
without a reply field. Answer there instead. Reconnecting never resends an answer. Run the encrypted loopback tests in DeskControllerTest and DeskClientTest.

Start on a coding task sends the plan revision from the view on screen. If the plan changed on the PC since, the PC refuses and nothing starts; the next update shows the new plan. PCs that do not send a revision start the current plan, as before. See `DeskMessagesTest`.

<a id="agent-requests"></a>When a running agent program asks for permission, the phone shows the whole command or change and answers with
[`fleet.decide`](https://github.com/orcaonmars/orbit-desktop/blob/main/docs/PROTOCOL.md#answering-a-fleet-agent). Every command needs a
second yes. A request it can't show whole can only be declined there. Other Fleet approvals stay on the PC. See `FleetAskTest`.

Fleet → New task starts with text only. **Use a PC folder** shows only eligible folders.
Select one, check its full name and tap **Start task**. Nothing is preselected. If the list
is empty, update Orbit Desktop, enable Fleet access and share the folder again from Phone on
the PC. File changes stay on the PC. On a phone, check keyboard resizing,
TalkBack and disconnecting during a start; inspect the task list before starting again.

The [public page request](https://github.com/orcaonmars/orbit-desktop/blob/main/docs/PROTOCOL.md#proposing-a-public-page)
requires an explicit capability on the current encrypted connection. The phone proposes only
one direct HTTPS address, a named provider, model and goal. It never fetches the address,
decides a page review or retries a refused request as text. A missing receipt triggers a
task list check, not another start. See FleetPageTest and DeskControllerTest.

A [folder start](https://github.com/orcaonmars/orbit-desktop/blob/main/docs/PROTOCOL.md#starting-fleet-in-a-shared-folder)
uses a separate request. The phone checks the exact reviewed ID and unchanged
name against a fresh list of Fleet shares. A clipped, ambiguous or unpinned choice stays off
that list. The PC rechecks the grant and folder identity before starting. A missing receipt
leads to a fresh task list, not another start. See the encrypted cases in DeskControllerTest.

The answer editor keeps a draft while you scroll, but not across a different question, connection
or screen recreation. The send control names its task for screen readers. DesktopLayoutTest
checks both review and PC-only fallback at 200% text; confirm keyboard and TalkBack on a phone.

The mic beside a project prompt, follow-up, Fleet goal, question or guidance note only edits
the draft after review. Changing the connection, selected project or question discards speech
in progress. Sending and approving still need separate taps. Check the microphone service,
backgrounding and audio interruptions on a real phone.

A scanned offer is checked before connecting and at the handshake. Closing a session releases any
waiting request. New USB and Wi-Fi pairings require a version of Orbit PC Companion that supports
two-way pairing proofs. See [How Orbit protects your data](docs/SECURITY.md) for the review rules.

## Google developer verification

[The guide](docs/DEVELOPER-VERIFICATION.md) uses Google's pages as read on December 22, 2026. Read them again before each release, and
when the worldwide start in January 2027 has a date per country. There is no `adi-registration.properties` in the app; add it only
with the text the owner gets from the Android Developer Console. After registration, rewrite the first half of the guide.

## Building

The debug APK worker ran out of heap [reading](https://github.com/orcaonmars/Orbit/actions/runs/49739444082/job/153224373975) and [compressing](https://github.com/orcaonmars/Orbit/actions/runs/49739434245/job/153224340361) entries. CI gives the Gradle build JVM 4 GiB; local builds keep their 2 GiB default. Look for `[packageDebug]` in the job log for the effective heap and runner memory, plus exception types and source lines on failure. No raw stack traces or retries.

See [docs/BUILDING.md](docs/BUILDING.md). Unit tests: `./gradlew testDebugUnitTest`. CI runs the `verify` check on every pull request.

**Publish release** attests its files and has a dry run. Keep the certificate the same in the workflow, `SECURITY.md` and
`.github/release-notes-template.md`; `.github/scripts/test_release.py` compares them.

Each version needs its bullets in [docs/RELEASE-NOTES.md](docs/RELEASE-NOTES.md), in English and Simplified Chinese, or CI and the release stop.
[docs/INSTALL.md](docs/INSTALL.md) has the Obtainium link and filter; `check_discovery.py` compares them with the published file name.

The `reproducible-release` CI job builds the unsigned release APK twice and fails if any byte differs. Keep the exact JDK version the same in `android.yml`, `publish-release.yml` and [docs/BUILDING.md](docs/BUILDING.md#reproducible-release-builds). The APK leaves out Git details and packs native libraries exactly as published, because both depended on the machine that built it.

Release APKs leave out the encrypted library list that the Android plugin adds by default
(`dependenciesInfo` in `app/build.gradle.kts`). IzzyOnDroid and F-Droid refuse an APK that has it.
`.github/scripts/check_discovery.py` keeps the setting.
