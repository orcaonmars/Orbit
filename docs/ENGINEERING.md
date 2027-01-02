# What happened after Send?

Suppose someone sends a note from Pagoda on Android: “Check for duplicate refunds.” Wi-Fi drops before the phone receives a reply. Did Pagoda Desktop get the note?

The phone cannot tell. That uncertainty shaped four decisions in Pagoda.

## Phone steering: leave an uncertain action alone

The phone and PC pair directly over an [encrypted connection](https://github.com/orcaonmars/orbit-desktop/blob/main/docs/PROTOCOL.md). The Android client keeps one request outstanding and matches the reply to its number. After a disconnect it never repeats that request automatically. Instead it asks the person to check the PC. Reconnecting reloads the task list and, for an open coding task, a fresh snapshot. That extra check matters: a silent retry on a start request could launch the same job twice.

## Fleet: preserve both numbers

How can a task run six turns with a five-turn limit? Someone authorized a follow-up. Rejecting that row would hide valid work; raising the displayed limit would rewrite the decision. Pagoda shows **6 turns · limit 5**. The JVM test `DeskFleetTest` checks that case alongside malformed counts and duplicate task IDs.

## Drive: keep control on the PC

Sending a suggestion does not grant control of a Windows app. A Fleet question and a request to review an edit have separate paths. Drive also has its own [local checks](https://github.com/orcaonmars/orbit-desktop/blob/main/test/drive-modes.test.ts). In a dry run, the desktop can preview a proposed click without sending input. Disabling Drive while a reply is in flight invalidates the late result.

## Streaming: keep what arrived

Preserving order matters even before a reply starts. At 32 photos per round, Pagoda reads 40 photos in two equal groups of 20. The final request combines numbered notes with an overview. During a streamed reply, a timeout preserves accepted text and marks the interruption. An unfinished trailing event stays out. `PhotoReadingPlanTest` checks coverage and order; `SseStreamRecoveryTest` splits text into single bytes and cancels a blocked read.

The practical distinction is direction. Preserve what someone has already received. Don’t silently repeat what they tried to send.
