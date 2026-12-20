# Pre-launch bug hunt

## Data safety

- [#187](https://github.com/orcaonmars/Orbit/issues/187): when restoring a newer chat-history file whose conversations are no longer a list, an ordinary save could replace it with empty history. The recovery decoder now reads the schema version before assuming a list shape. This protects a newer format; it does not claim a released app writes that format.
- Evidence: a file-store regression failed on the previous build. It uses a disposable v2 fixture, tries an ordinary save before and after loading, and checks that the primary stays byte-for-byte unchanged.
- Existing coverage: `ConversationForwardSchemaTest` also checks readable subsets and an unsuccessful explicit reset; `ConversationStoreTest` checks failed snapshot replacement.

## Keyboard accessibility

- [#189](https://github.com/orcaonmars/Orbit/issues/189): pressing Enter on Open conversations, then Tab, reached the model selector and message field behind the visible drawer. The fix directs keyboard focus into the compact drawer and excludes the covered chat until it closes. A Compose test failed before the change, then verified forward and reverse traversal across several drawer controls. The test also closes the drawer with Back and tabs again without manually refocusing: focus returns to Open conversations instead of walking invisible drawer items. This is separate from #182, where the *closed* drawer attracted focus.

## Checks completed

| Area | What was exercised |
|---|---|
| History, drafts and settings | Real file stores with replacement failures, interrupted startup, corrupt files and newer schemas. Fresh view models and file stores reopened ordinary drafts. In Robolectric, a fresh Activity and view model loaded a seeded disk history; an interrupted reply kept its visible prefix. Saved connection settings were also reopened. These are not OS process-kill or Android saved-state recreation tests. The 0.1 upgrade fixture and fresh-storage startup cases passed. |
| Photos and backups | Cancelling a 51-photo pick kept the first chat and the replacement draft intact; simulated storage/copy failures did not replace the previous good file. Backup checks covered export/readback, picking a document, idempotent restoration, temporary chats and stripped local paths. Android system backup is disabled: the explicit backup restores chat text and versions, not original files, drafts, settings or credentials. |
| Privacy and pairing | Reviewed Android Keystore use, exclusion of private app data from system backup, and current-code/expiry handling. In-memory tests covered valid, expired and malformed offers, share-code imports, and redaction of synthetic markers from routed errors. No real credential, phone pairing or replay attempt was used. |
| Provider failures | The new in-memory matrix enumerates all 13 Settings presets and runs the production router/classifiers with scripted transports. Each was checked for denied requests, a busy server and timeouts. A rate limit before visible output could retry; after the first visible text, a dropped connection did not resend the turn. Separate in-memory tests exercised Stop during retry, a silent stream, truncated replies, message-event parsing and failed Google model discovery. These tests cover dispatch and policy, not the availability of live services or a real Wi-Fi handover. |
| Input and accessibility | 2,000 conversation histories with versions round-tripped. Tested large image batches and sizing, odd text/Unicode boundaries, empty chat layouts, rotation, Chinese settings at large type, contrast and setup semantics. The compact drawer was exercised with Enter, Tab, Shift+Tab and Back (see #189). |

## Checks that still need a device

TalkBack speech, OS high-contrast behavior, native photo handling on a physical chipset, focus announcements with a physical keyboard, an actual Wi-Fi-to-cellular transition, OS-level storage pressure, and a signed APK upgrade with existing user data. A synthetic restart or an accessibility semantics assertion is not a substitute for these checks.

Audit follow-ups that still need a device check:

- Answer links: tap a link in a reply and confirm a dialog names the real host and full address before the browser opens, and that Cancel opens nothing. Long-press still selects text.
- Backup keys: in Settings, add a backup key and confirm the Use backup keys switch starts off, survives an app restart once turned on, and that a rate-limited main key fails without trying the backup.
- Photo cost prompt: send 50 or more photos to a priced model and confirm the "Read these photos?" dialog shows the request count and estimate, that Not now keeps the draft, and that Send goes through once. Set a cap in Chat info and confirm the next send past it asks first.
- Gallery share: share 200 photos from the gallery and confirm all of them land in the draft without slowdowns or running out of memory, and that a share past 500 says how many were skipped.

- Target SDK 36: on an Android 16 phone, check edge-to-edge insets on every screen (chat, settings, sheets, dialogs), predictive back from sheets and the drawer, and large-screen orientation, since Android 16 ignores orientation and resize limits on tablets.
