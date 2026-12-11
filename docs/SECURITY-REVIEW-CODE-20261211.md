# Code-side security review, 11 Dec 2026

Branch `orbit/cloud-security-20261211`, based on `0e9818a`. This is a source review with JVM tests. It does not
close any release hold by itself: holds that need an emulator, a phone or an independent reviewer stay open
until those checks are done and signed off.

## Changes

| Commit | Hold | What changed |
| --- | --- | --- |
| Refuse the released app's own FileProvider in shared streams | 6 Files | The share guard only refused `com.hydrogen.ai`. The released ID `io.github.orcaonmars.orbit` was accepted, so another app could make Orbit read its own camera and document cache into the composer. Both IDs and the running package are now refused. |
| Test that a saved key's scope names the host it is sent to | 2 Credentials | Key scope (`java.net.URI`) and request (`java.net.URL`) must agree on the host for every tricky address; hidden hosts get no key. No disagreement was found. |
| Keep logging calls out of production sources | 4 Logs | Source check: no `Log`, `println`, `print`, `printStackTrace` or `System.out/err` in `app/src/main`. None exist today. |
| Hide the sent key in every provider failure | 2 Credentials, 4 Logs | Failures are saved with the chat and offered by Copy details, but only had pattern redaction. The router now hides the exact key it sent, for all routes. |
| Cap how much one PDF may expand in total | 6 Files | Per-stream 8 MB cap existed, but no whole-file cap, so many tiny compressed streams could expand to gigabytes and object streams were kept in memory. Whole-file cap is now 48 MB; the rest is reported as partial. |
| Ignore signing keys and local secret files | 5 Release hygiene | `.gitignore` now covers keystores, key files and `.env`. |

## Reviewed with no change needed

- Keys: AES-GCM in Android Keystore, bound by AAD to route, origin and path; backup keys scoped the same way;
  no key is stored for plain-http non-loopback addresses; privacy delete removes the Keystore key and preferences.
- Network: cleartext only for loopback/emulator; every connection sets `instanceFollowRedirects = false`, so
  `x-api-key` and `x-goog-api-key` cannot follow a redirect to another host; keys travel in headers, not URLs.
- Manifest: backups and device transfer exclude every storage domain; FileProvider not exported and limited to
  `cache/camera` and `cache/documents`; only the launcher activity and Quick Settings tile are exported.
- Links in replies: only `https`, `http` and `mailto` become tappable.
- Imports: DOCX has entry and expansion limits and no XML parser (no external entities); shared `file://`
  streams are refused; backup import clears attachment paths.
- Delete all: removes pairing, keys, connections, chats and the known private folders without following links.
- No secrets in the tree (pattern scan of keys and private-key blocks).

## Open notes for the independent reviewer

- Wi-Fi pairing (hold 1): the client proof is an HMAC keyed from the pairing code. Someone who intercepts a pairing
  on the same Wi-Fi can test codes offline. With the current code format (6 digits plus 8 hex) that takes far longer
  than a pairing stays open, so the practical risk is low. A PAKE such as CPace would remove it, but needs a matching
  change in the Windows Companion.
- Dependencies (hold 5): versions are pinned and repositories are filtered by group, and the Gradle wrapper
  checksum is pinned. A vulnerability scan against a live advisory database and Gradle dependency verification
  metadata (`--write-verification-metadata sha256`) still need to be run where Google Maven is reachable.
- Chats saved before the key-hiding change keep their old error text. Delete all, or deleting those chats, removes it.
