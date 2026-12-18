# Bug hunt, December 2026

A full pass over Orbit for Android: every main flow run end to end on a fresh emulator (API 35, wiped), with a
mock OpenAI-compatible server that can fail on demand and a live Orbit Desktop bridge on the same PC. Demo data
only. The matching desktop log is in the orbit-desktop repository at `docs/BUGHUNT.md`.

## Bugs

| # | Bug | Severity | Fix |
|---|-----|----------|-----|
| 1 | With no network at all, a failed send blamed the server ("Nothing answered at ...") instead of saying the phone is offline. | Medium | #169 |
| 2 | A server that answers with a web page (captive portal, proxy login, wrong address) was reported as an empty reply. | Low | #169 |
| 3 | A photo batch kept going through every photo while the phone was offline, one failed request at a time. | Low | #169 |
| 4 | When the PC no longer accepts the saved pairing (Orbit Desktop reinstalled or reset), the phone said it couldn't reach the PC, told you to check Wi-Fi, and retried five times. Each retry counts as a failed try on the PC, which pauses the phone for 10 minutes after ten. | Medium | #169 |

Regression tests: `BugHuntNetworkWordingTest` (1, 2), `PhotoBatchReaderTest.offlineServiceDoesNotRunThroughHundredsOfPhotos` (3),
`DeskWireTest.aPcThatHangsUpDuringTheHandshakeTurnsThePhoneAwayInsteadOfLookingOffline` (4).

## Code-review issues

Issues filed from a code review, each checked against the code, fixed with a regression test and closed by the pull request.

| Issue | Bug | Severity | Regression test |
|-------|-----|----------|-----------------|
| #166 | Cancelling a photo import while the source stalled mid-read kept the stream and the partial copy open until the read returned. | Medium | `AttachmentCancellationTest.cancellingDuringABlockedReadClosesTheSourceAndKeepsOtherAttachments` |
| #167 | A failed send in a temporary chat said "Your message is saved", but temporary chats are never saved. | Low | `TemporaryFailureWordingTest` |
| #165 | An imported desktop chat showed its last update (or the import time) as the day it started. | Low | `ChatHistoryFileDesktopTest.aKnownLastUpdateIsLastActivityAndTheStartStaysUnknown` |
| #168 | The dialog's callback tests read its source text instead of pressing its buttons. | Low (test gap) | `OrbitDialogBehaviorTest` |

## Noted, not changed

| Item | Severity | Why it stays |
|------|----------|--------------|
| In setup, a rejected key says "Check it in Models and providers" while you are already there. | Low | Wording only; the field is right below the message. |
| Twelve photos to an unknown local server show "may be too large for this model" before sending. | Low | Intended: local and unknown servers get a cautious 24k character budget. The send still works. |
| In landscape on a phone with large text, the drawer shows about one chat row at a time between the search box and the profile footer. | Low | Everything scrolls and stays reachable. A layout change belongs in a design pass. |

## Checked and fine

Provider errors, against the mock server:

- Bad key and expired key: plain message, in setup and in a chat.
- Rate limit (429): automatic retry with a countdown.
- Provider down (503), server off (connection refused), a server that never answers (timeout after about a minute).
- A stream that drops partway: "Connection ended early", partial reply kept.
- Stop mid-stream: partial reply kept with Try again.

Photos and chats:

- 60 photos: read in batches, 3 requests. An 8000 x 6000 image (4.4 MB) is shrunk to a 123 KB request.
- A 40-turn chat scrolls smoothly at about 124 MB.
- Rotation mid-stream keeps streaming and keeps the text.
- Process death (`am kill` in the background) restores the open chat and the unsent draft.

Import and share codes:

- Cut-off, HTML, random-byte and deeply nested "conversations.json" files each get a clear message.
- Damaged, empty and newer share codes are covered by `ChatHistoryFileDesktopTest`.
- Persona codes never throw: `PersonaShareCodec` checks every field and limit.

Pairing with Orbit Desktop, live against the real bridge code on the PC:

- Bad text, an expired code, a newer-version code and a wrong last fingerprint group are each refused with a clear message.
- A well-formed code for a PC that is off ends with "Can't reach your PC".
- Pairing works, and a task can be started.
- When the PC drops mid-task, the phone shows Reconnecting at once, so no approval can be sent into a dead connection. It reconnects on its own when the PC is back within the retry window. After a long outage it waits for Connect to PC, then restores the task.
- An approval made after reconnecting reached the PC exactly once.
- PC files: folder list and text preview each wait for approval on the PC. `.env` is never listed. A PC that drops during a pending request is handled.

Layouts:

- 360 dp wide, landscape, a 1600 x 2560 tablet, text at 1.3x and 2.0x, light and dark. At 2.0x the empty chat scrolls to reach recent chats.

Security, by reading the code:

- No `Log` calls, and `allowBackup` is false.
- Cleartext traffic only to localhost, 127.0.0.1 and 10.0.2.2. A LAN server is reached over a raw socket that never sends a key.
- Pairing codes are single use, expire within five minutes, and pin the PC key. The phone checks the last fingerprint group. The Orbit Desktop screen blocks screenshots.

Flaky test:

- `AnthropicMetadataCancellationTest`: 25 of 25 runs passed after the server-close fix. No failure on main in CI since.

## Needs the owner's real phone

- Pairing with a real PC over home Wi-Fi and over Tailscale, including the PC going to sleep and waking.
- A real LAN model server (Ollama or LM Studio on another machine).
- Sharing photos from the Photos app through the system share sheet.
- The system photo picker's real limits with a few hundred photos.
- Losing mobile data on the move (the emulator only toggled Wi-Fi and data).
