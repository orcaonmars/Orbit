# Fleet and Task Continuity plan

Fleet lead rounds come first. Android should show the same lead conversation as the PC so users can see what finished, what comes next, and which decision is waiting without inspecting each worker.

## Where things stand

The [Desktop companion](DESKTOP-PREVIEW.md) already shows existing Fleet plans and tasks on a paired phone and supports the current task-question flow. Those screens are not a lead-run timeline. Do not present a disconnected PC as reporting zero tasks or assume a partly finished run can resume.

The Desktop repo has groundwork on main: [lead state #292](https://github.com/orcaonmars/orbit-desktop/pull/292), [one budget ledger #299](https://github.com/orcaonmars/orbit-desktop/pull/299), [fake checkpoint tests #301](https://github.com/orcaonmars/orbit-desktop/pull/301), [an unwired timeline #302](https://github.com/orcaonmars/orbit-desktop/pull/302), and [a redacted projection #304](https://github.com/orcaonmars/orbit-desktop/pull/304). None activates the lead, adds production restart, or ships phone support.

## Next rounds, in order

1. **Show lead status without adding authority.** After the PC supplies a checked read-only projection, add an off-by-default timeline in the existing Orbit Desktop screen. Show the last verified status when offline. Use typed decision summaries and a worker-details disclosure. Do not include raw project paths, keys, plan prompts, or tool output.
2. **Review the exact plan and answer questions.** Let the paired phone approve only a current plan whose scope and limits it can show in full. Accept a typed reply only for its current question. Do not let a chat message expand folder access, raise a budget or approve an edit. Edit approvals and final branch merge stay on the PC. If the PC is older, disconnected, or has changed the plan, say what needs reviewing rather than guessing.
3. **Verify the phone and PC together.** Use fake providers and demo data for planning, dispatch, a failed worker and re-plan, conflicting changes, final PC confirmation, stale replies, disconnect/reconnect, and budget/deadline pauses. Check the old PC path, screen readers, 200% text and Simplified Chinese using [DESIGN.md](DESIGN.md). Keep the setting off by default until the full flow passes. Do not infer physical pairing or device accessibility from a fixture.

**Task Continuity after the lead rounds:** resume from the last verified state, not from any older snapshot. Detect simultaneous phone/PC changes without losing the newer draft. Distinguish an unknown result from a failed one. Then add actionable status notifications and a short history without exposing internal task data.
