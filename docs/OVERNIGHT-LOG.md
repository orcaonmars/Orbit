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
