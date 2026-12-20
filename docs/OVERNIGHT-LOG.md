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
