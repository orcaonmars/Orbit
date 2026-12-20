# Fleet and Task Continuity plan

Round 0 is a code and test baseline, not a feature release. Android baseline: `8888861c`; Desktop baseline: `7f9b3086`. The phone should say what the PC last confirmed, whether that information is live, and what needs the person's attention. Do not change styling, broaden what tasks can do, or turn lost work into an automatic retry.

## What works today

- **Fleet.** The paired phone shows tasks the PC shares, preserves plan order, and reports turns spent rather than guessing percent complete. It can start tasks and use the existing guidance, answer, and stop controls. A question answer is tied to the revision shown. Folder work and approvals retain the current PC checks. See [Fleet UI](../app/src/main/java/com/hydrogen/ai/desktop/DeskFleet.kt), [the controller](../app/src/main/java/com/hydrogen/ai/desktop/DeskController.kt), and [the pairing guide](DESKTOP-PREVIEW.md).
- **Continuity.** A foreground reconnect fetches a fresh roster and reopens a still-visible selected task. Missed events trigger another snapshot rather than being treated as authoritative. Work stays on the PC when the phone leaves the screen. The current selection is held in memory; pairing does not store a copy of task history. An optional background watcher sees the shared roster, not a second task archive. See [connection lifecycle](../app/src/main/java/com/hydrogen/ai/desktop/DesktopEntry.kt), [the controller](../app/src/main/java/com/hydrogen/ai/desktop/DeskController.kt), and [background alerts](../app/src/main/java/com/hydrogen/ai/desktop/DesktopAlerts.kt).

## Ranked work

| Rank | Small change | Done when |
| --- | --- | --- |
| 1 | **Say when the selected task is unavailable.** An ordinary reconnect silently drops a selected desktop project task if the fresh roster does not contain it, unlike a missing notification target. The task might still exist; absence is not proof it stopped. Preserve any delivery-uncertainty warning. | Select a fake task, disconnect, and reconnect to a roster without it. The app says the task is not in the latest shared list, renders no stale task controls, and sends nothing. A task still shared on reconnect opens from the new snapshot. Cover EN and zh-CN. |
| 2 · Round 1 candidate | **Translate the filled Fleet screen.** Some counts and successful answer or guidance receipts are English even when the app is set to Simplified Chinese. Keep the live announcements and existing behavior. | The filled view and receipts use the chosen language; 0, 1 and several rows read naturally. Fake work controls behave the same and visible text wraps at 320 dp and 200% type. |
| 3 | **Describe the shared roster, not the whole PC.** The PC bounds the returned list. Do not label its visible count as the count of all tasks on the desktop. Navigate pending work by the exact task identity, not its row position. | Empty and near-limit rosters show truthful labels without asking for or exposing unshared tasks. Reordering or an absent task cannot move focus to an unrelated control or submit anything. |
| 4 | **Separate current slowness from a past restart.** The phone can derive a restart label from an in-progress stall; the desktop distinguishes observed turn history. Start with conservative presentation and retain old-peer behavior. | Stalled, retrying, restarted, and offline fixtures do not make unsupported claims. Localize known labels and fallbacks, never rewrite remote task text, and verify actionable status at large type. |
| 5 | **Explore view-only continuity.** If there is a clear user benefit, test whether a pairing-bound opaque selection marker is enough to help re-open a shared task. Do not store task content or restore pending controls. Design any larger inspection-only history behind an off-by-default setting. | On a new connection or absent task the app explains the gap without reviving stale data. No auto-connect, replay, or duplicated work; old peers still work. |

## Patterns worth keeping

Treat the PC's last confirmed outcome and the phone's connection state as two facts. A decision should take the person to the exact task or step, or explain that it is no longer available. A reply whose delivery is uncertain remains uncertain until authoritative state arrives. Reading history or a handoff should not grant permissions or run anything.

## Evidence and next round

Existing controller tests cover present-task reconnection and disappearance of a notification target, but those paths are not evidence for a formerly selected task disappearing during an ordinary reconnect. Existing layout tests cover Fleet actions and empty/loading/error states at large type; the Simplified Chinese test checks the header, not populated counts and receipts. Two disposable Compose runs at 320 dp and 200% type confirmed that both languages currently show the same English overview count under their localized controls; the two success receipts were checked in source only. Add the missing fixtures before claiming the improvements.

Round 0 shipped no behavior changes. After each round, record the exact tests, what landed, what changed in the ranking, and what still needs a real device. Recheck current main and open work first. Add a focused regression and test UI changes through the real path with fake providers and demo data only. Independently review the exact head with green CI before merging. If main breaks, repair or revert it before starting another change.
