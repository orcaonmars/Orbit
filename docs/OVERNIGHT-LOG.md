# Overnight log

## 2026-12-20, 05:36–07:36 UTC

### Merged

- [#202](https://github.com/orcaonmars/Orbit/pull/202): An unsent follow-up survives an automatic reconnect only after a fresh snapshot from the same paired PC and task. Offline tests confirm an unacknowledged send is not replayed. Android verification passed on main.
- [#203](https://github.com/orcaonmars/Orbit/pull/203): Added offline streaming fixtures for 13 Settings presets, including split UTF-8, cancellation and rate-limit handling. The SDK 36 verification passed on main. The fixtures do not establish live model capabilities.
- [#209](https://github.com/orcaonmars/Orbit/pull/209): With desktop task watching enabled, Android shows a private notification when a shared task needs review. The notification contains no message preview or approval action and does not repeat on reconnect. Hosted SDK 36 PR verification passed.

### Verification

At 07:36 UTC, Android verification after #209 was still running. It [passed after the cutoff](https://github.com/orcaonmars/Orbit/actions/runs/50596707849). Physical Android-to-PC reconnects and real notification delivery on a phone were not tested.

### In progress

- Checking the shared task context before sending a draft was still in development. This work does not add automatic sending or change approvals.

Owner: No action needed this interval.

## 2026-12-20, 07:36–09:36 UTC

### Merged

- [#210](https://github.com/orcaonmars/Orbit/pull/210): Recorded the first overnight progress window.
- [#211](https://github.com/orcaonmars/Orbit/pull/211): Added a standalone comparison of task context. Missing or incomplete context stays unknown. A match does not authorize a send or prove delivery.
- [#213](https://github.com/orcaonmars/Orbit/pull/213): Documented how existing offline tests map to Android’s provider routes and what they cannot verify about live models.

### Verification

[Android verification on main](https://github.com/orcaonmars/Orbit/actions/runs/50605354264) passed.

- [#212](https://github.com/orcaonmars/Orbit/pull/212): The new long-chat fixture timed out waiting for the latest message before its first interaction. Existing 2,000-message and menu checks passed; the swipe, Jump to latest, draft and send assertions did not run. The PR remains unmerged and no real-device defect was confirmed.

### In progress

- [#214](https://github.com/orcaonmars/Orbit/pull/214): The proposed check matches a task read to the current view. Hosted PR verification passed; the push check was still running at the cutoff. The PR remained open and the check is not wired into sending or approvals.

Owner: No action needed this interval.

## 2026-12-20, 09:36–11:36 UTC

### Merged

- [#214](https://github.com/orcaonmars/Orbit/pull/214): Added a standalone check for matching a task read to its current foreground view, paired connection and task. It does not change sending or approvals. The first branch check was canceled after about 40 minutes; one same-commit retry passed.
- [#215](https://github.com/orcaonmars/Orbit/pull/215): Recorded the second overnight progress window without changing the first.
- [#216](https://github.com/orcaonmars/Orbit/pull/216): Added an offline Responses parser test for byte-by-byte input, split multibyte text, and completion. No provider calls or app code changes.
- [#217](https://github.com/orcaonmars/Orbit/pull/217): Updated the roadmap to prioritize a default-off Fleet lead and scoped phone review. The roadmap does not activate the lead or change approvals.

### Verification

[Android SDK 36 verification on main](https://github.com/orcaonmars/Orbit/actions/runs/50618245195) passed.

### In progress

- [#212](https://github.com/orcaonmars/Orbit/pull/212) remains on hold after the startup timeout recorded in the previous window. No retry ran in this window and no product defect was confirmed.

Owner: No action needed this interval.

## 2026-12-20, 11:36–13:36 UTC

### Merged

- [#218](https://github.com/orcaonmars/Orbit/pull/218): Recorded the third overnight progress window without changing earlier entries.
- [#219](https://github.com/orcaonmars/Orbit/pull/219): Updated the provider guide to describe what the offline Responses parser test covers. It does not verify live provider behavior.
- [#220](https://github.com/orcaonmars/Orbit/pull/220): Added an offline JVM test for clearing a review alert only after a fresh snapshot from the same pairing shows no pending steps. A repeated snapshot does not clear it again.
- [#221](https://github.com/orcaonmars/Orbit/pull/221): Clarified how to reopen a task after a disconnect or app restart. The guidance on not resending automatically is unchanged.

### Verification

[Android SDK 36 verification on main](https://github.com/orcaonmars/Orbit/actions/runs/50627509665) passed.

### In progress

- [#222](https://github.com/orcaonmars/Orbit/pull/222): The offline catalog test passed [PR verification](https://github.com/orcaonmars/Orbit/actions/runs/50628825308), but existing stream-recovery checks failed in the [push run](https://github.com/orcaonmars/Orbit/actions/runs/50628817948). The PR remains unmerged; no cause or product defect was confirmed.
- [#212](https://github.com/orcaonmars/Orbit/pull/212) remains on hold separately after the earlier startup timeout.

Owner: No action needed this interval.
