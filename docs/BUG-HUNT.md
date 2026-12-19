# Pre-launch bug hunt

## Data safety

- [#187](https://github.com/orcaonmars/Orbit/issues/187): when restoring a newer chat-history file whose conversations are no longer a list, an ordinary save could replace it with empty history. The recovery decoder now reads the schema version before assuming a list shape. This protects a newer format; it does not claim a released app writes that format.
- Evidence: a file-store regression failed on the previous build. It uses a disposable v2 fixture, tries an ordinary save before and after loading, and checks that the primary stays byte-for-byte unchanged.
- Existing coverage: `ConversationForwardSchemaTest` also checks readable subsets and an unsuccessful explicit reset; `ConversationStoreTest` checks failed snapshot replacement. [The earlier device pass](BUGHUNT.md) covers other rotation, restart, photo and network cases.

## Keyboard accessibility

- [#189](https://github.com/orcaonmars/Orbit/issues/189): pressing Enter on Open conversations, then Tab, reached the model selector and message field behind the visible drawer. The fix directs keyboard focus into the compact drawer and excludes the covered chat until it closes. A Compose test failed before the change, then verified forward and reverse traversal across several drawer controls. The test also closes the drawer with Back and tabs again without manually refocusing: focus returns to Open conversations instead of walking invisible drawer items. This is separate from #182, where the *closed* drawer attracted focus.

## Still open

Draft and attachment recovery, update and backup behavior, credentials and pairing, provider failures, unusual input, and TalkBack/keyboard checks. No physical device was used for the checks above.
