# Orbit Android 1.1 worklog

## Starting point · 2026-12-11

Branch `codex/orbit-1.1`, worktree `orbit-1.1/Orbit`, started at
`62611ecc825384b1190d8e7036edded6b8b0d17e`. Fetched `origin/main`, the dereferenced
`v1.0.0` tag and both clean release checkouts agreed. The 1.0 results in
[PC-WORKLOG](PC-WORKLOG.md) are historical.

No earlier 1.1 or launch-site branch surfaced in local or remote refs, reflogs,
unreachable commits, Pages workflows or site paths across the linked checkouts.
The two uncommitted README changes were older alpha documentation. Existing
worker changes are untouched. Revisit site recovery if a path or commit turns up.

First task is opt-in, model-directed search. Direct Gemini already has a saved
switch and grounding footer. Extend the existing Responses transport with hosted
OpenAI search, isolate consent and citations, and keep photo reading free of search.
Then check the desktop lane's published `feat/phone-pairing` protocol before
planning Android interoperability.

## Hosted search · 2026-12-11

Same branch and worktree, implementation `89c640568eadbe663a06ee468295df9f6717ce0f`.
`WebSearch` scopes opt-in to direct Gemini or supported OpenAI Responses models.
`ResponseCitations`, `WebSearchResult` and `WebSearchControls` retain validated links
outside the replayed answer. ChatViewModel excludes personal and project context
from search, separates retries and suppresses PC proposals. Search pauses for
images and comparisons. README and BUILDING describe the controls and test runner.

JDK 21.0.13, offline debug assembly, 2,759 of 2,761 JVM cases passed, two optional
Python companion interop cases skipped. Lint passed with 23 warnings. API 35
disposable emulator passed WebSearchInstrumentation and both 40-photo scenarios
(cancel and retry, eight inputs per request). Synthetic data only. Hosted search
with a real account, spoken TalkBack and real-device pairing are unverified.

Local development only at the maintainer's request after GitHub email privacy
rejected the initial push. No remote branch or PR. Next, verify the desktop
phone-link v1 contract at `orcaonmars/orbit-desktop` revision `71c1dd5`, separately
from the existing Python Companion.
