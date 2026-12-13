# Orbit: product vision and launch direction

Owner intent consolidated from the accessible Nov 22-Dec 12, 2026 Orbit chats, handoffs, project briefs, and the exact Dec 12 Codex thread 01a26c25-4834-72b1-85e5-eba5e34dc7a1. This is a synthesis, not a claim to have recovered every historical conversation.

## Destination
Build a free, open-source Android and Windows AI workspace that can compete with ChatGPT and Claude for everyday use and with Codex/Cline for actual computer and coding work. Make it worth choosing independently of any one model vendor. The long-term aspiration is mass adoption: the current launch brief explicitly targets five million downloads and 100,000 GitHub stars; an earlier broader vision mentioned 100 million downloads and one million stars. Treat these as ambitions, not projections or claims.

## Product principles
- Android: Kotlin/Jetpack Compose, APK via GitHub Releases; no mandatory Orbit account, paid Orbit service, ads, or tracking. BYOK and compatible hosted, local, and custom servers. Provider charges may apply; model capability and cost estimates must be honest.
- Protect the differentiator: attach hundreds of photos in a single chat message; predictable batching, progress, cancellation, retry, and transparent request costs. Make large collections useful rather than merely accepted.
- One chat can compare up to four answers from selected models, branch, attach files, organize projects, export and search; prioritize making existing flows genuinely excellent. Voice, memory, artifacts, web search, and tools should be implemented and advertised only as supported by actual evidence.
- Original premium UI: intuitive like ChatGPT, calm and refined like Claude, capable like Cline. Graphite Night, warm ivory Paper, restrained copper/amber accents, readable type, responsive interaction, accessibility, keyboard support where relevant. Avoid generic AI dashboards, noisy gradients, inconsistent components and decorative filler.
- Desktop: Electron/React/TypeScript companion with Plan/Act, diffs, tool visibility, checkpoints, recovery and explicit approvals. Pair the phone to the owner's PC with a versioned authenticated encrypted protocol, expiry, revocation and owner-controlled approvals; never imply remote computer work is shipped merely because a protocol or mock exists.
- Privacy: local-first storage and data minimization; disclose what the chosen provider receives. Temporary chat and backup handling must be accurately described. No invented endpoints or self-approved actions.
- Engineering: do not redo shipped 1.0 work; use current Git evidence, real device/provider tests, stable release gates and review. Keep agents on isolated worktrees; no destructive overwrites or credential copying. Do not merge, tag or publish as part of the launch experiment.

## Growth and positioning

Show a task people can repeat on their own phone. Give newcomers the download, setup requirements and a realistic example together. Keep the 200-photo set as a separate exercise for people evaluating larger workloads. Measure downloads and repeat use separately from stars.

## Creative direction

[Field Notes](launch/ad/TRANSCRIPT.md) follows an everyday project through real Android screens. A photographer chooses a model, drafts an outline, checks a source, picks a cover and compares titles. The title from the second reply appears on the finished cover. The phone stays out of the final brand card. A recorded piano performance carries both 35-second edits.

Use fictional data. Distinguish scripted interaction from live results, the sample from ordinary service requests, and features in the current APK from changes unique to this branch. Keep the [source credits](launch/ad/film/README.md#credits) with the edit.
