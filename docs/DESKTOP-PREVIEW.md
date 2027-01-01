# Pair Orbit with Orbit Desktop

Use [Orbit Desktop](https://github.com/orcaonmars/orbit-desktop) on Windows and the [latest Orbit release](INSTALL.md) on your phone. **Orbit PC Companion** is the older, separate Python tool. The app no longer offers it to new users; an existing pairing with it still works and appears as **PC file sharing**.

## Pair a PC

1. In **Phone** on the PC, turn on **Let paired phones connect**. Keep Orbit Desktop open.
2. Use the same trusted local network, or connect both devices to your own Tailscale network. For Tailscale, open **Network and task access** and turn on **Also accept phones on my Tailscale network**. Don’t forward a port on your router.
3. Choose **Show pairing code** on the PC. On Android, open the sidebar profile menu and choose **Orbit Desktop**. Use **Photograph QR code** with a camera app you trust. Or choose **Copy as text** on the PC, transfer the code privately, paste it on the phone and tap **Review code**. The code works once and expires in five minutes. Keep it out of chats, screenshots and bug reports. Clear your clipboard if you pasted it.
4. Compare the PC fingerprint on both screens. Cancel if it differs. After a pasted code or a chosen image, also enter the last four characters from the PC. Select its local or Tailscale address and tap **Pair this phone**.
5. Check the phone fingerprint against the device list on your PC. Revoke any phone you don’t recognize.

If a code expires, choose **Show pairing code** again.

## Chat with the PC's models

1. On the PC, open **Phone** and turn on **Let paired phones chat with these models**. It is off by default and needs an Orbit
   Desktop version that has it.
2. Open Ollama, or open LM Studio and turn on its local server.
3. On Android, tap the model name at the top of a chat and choose a model under your PC’s name.

The chat travels over the encrypted pairing and Orbit keeps no copy on the PC. The model gets text only: no photos, files or tools. Older photos
in the same chat become a short note with their names. A new message with a photo is refused. Stopping
a reply or losing the connection also stops the model. If the model goes silent, the reply ends after two minutes, or after five if it hasn’t written
anything yet. The PC must be awake with Orbit open.

**Away from home**, connect both devices to your Tailscale network. The phone uses the address you chose when you paired, so
pair with the PC’s Tailscale address. That address also works at home while Tailscale is on.

**Local model server** on the Orbit Desktop screen is a different way: it suggests the PC’s home Wi-Fi address for a direct connection
that you [set up yourself](OLLAMA.md). The pairing does not protect plain HTTP requests to that address.

## Manage Fleet

On the PC, turn on **Phone → Network and task access → Allow fleet access**.
On Android, open **Fleet** to check progress or start a text task. Starting a task can use the PC’s provider balance. For text and shared-folder tasks, you can enter a US-dollar spending cap. The PC checks after each turn, so its last turn can run over. If your PC does not support the cap, the phone does not start an uncapped task. Tap **Add guidance** to leave a note for the next turn. When a task asks a question, use **Send answer** to let it continue. You can pause, resume or stop a task here. Review Fleet file changes on the PC.

### Start a Fleet goal

With an Orbit Desktop version that can take a goal from the phone, Fleet shows **New goal**. Write the goal, or hold
**Hold to talk** and speak. Your phone turns the speech into text. Letting go puts the words in the field, where you can
change them. The PC never gets the audio, and speech never sends anything.

Choose a project and a spending cap. The page shows the models you last chose for that project on the PC.
For a project without a choice of its own it says **Uses your PC’s default models**: the ones you last used for any goal
on that PC. An older Orbit Desktop doesn’t offer them, so start a project’s first goal on the PC there. If a finished run left copies whose changes never joined the result, the page lists them and
asks you before a new goal deletes them. **Draft a plan** sends the goal once. Making the plan can cost money, within the
cap. No worker starts until you approve the plan.

#### Fix a bug from a screenshot

Once your phone has connected to a PC that takes screenshots for Fleet, Android’s share sheet shows **Fix on my PC** for a
picture. It opens the goal page with the screenshot and a goal you can change. The page shows the picture and names the one
model that reads it. Your PC gets a smaller copy without the original’s hidden details, and only when you press
**Draft a plan**. Check that it shows nothing private first. The plan then shows what the model saw. Approve it, and review
and apply the finished changes as below.

If the connection drops while the goal is on its way, Orbit reads the current run after reconnecting and says whether the
goal arrived. It doesn’t send the goal again by itself. What you wrote stays until you close Orbit or remove the PC.

### Review a Fleet lead run

If a **Fleet lead** run on the PC works in exactly a folder you shared, Fleet shows it first. Read the goal, tasks,
folders, provider and cap, then choose **Approve and start** or **Decline**. Write what should change to ask for a new
plan instead. You can also stop a run, or continue one after the PC restarted. If part of a plan can’t be shown in full,
approve it on the PC. When the run uses several models, each task shows its model, the reason and a rough cost. Tap
**Change model** to choose another, also while the task is working. If a task fails twice and needs a stronger model that
could pass its share of the cap, choose it here or leave the task out. The card says so when that model doesn’t run on
your PC and its provider would receive the task’s files.
If a task pauses near its spending cap, tap **Continue** to allow the amount shown, choose another model or leave the task out.
If a request’s real cost never arrived, the card shows how much of the counted amount is held for it. That is a limit, not a bill.

To review finished work here, turn on **Allow approving candidates from my paired phone** on the PC. It is off by
default. Then open **Review changes** to read every change, tap a line to comment on it, or ask a task for a change.
**Approve and apply** puts the result on your project’s current branch on the PC without asking there. If the project has
checks, they must pass on the PC first. If the run also changed files those checks rely on, such as tests, the phone
lists them next to the pass, so read those changes yourself. If part of the change can’t be shown on the phone, approve it on the PC. Approving
sensitive edits and turning on Full autonomy always stay on the PC.
This needs an Orbit Desktop version with the Fleet lead.

## Answer a settings change

With an Orbit Desktop version that lets your phone answer its settings agent, a waiting change appears above your projects
and Fleet tasks. Choose **Review the change** to see each setting now and after, then **Approve** or **Decline**. A high-risk
change needs a second yes. If the phone can’t show a change in full, or it turns on Full autonomy, approve it on the PC.
That includes automatic switching between providers and the most it may cost per day. **Stays** marks a setting that doesn’t change but matters for the rest.
You can only ask for a change, or edit one, on the PC. Tap refresh on **Projects** to look for a new one.

## Work on a shared project

On the PC, open **Phone → Folders your phone can use → Add a folder**. Share only the project you want to work on.
On Android, choose that folder, describe the task and choose **Create plan**. The PC makes the model call with its own provider
settings, which can incur charges there. The phone sends only the task text you type. It does not send your chats,
memories, attachments or API settings. Chats travel only if you [sync them](#sync-chosen-chats).

Read the plan before you switch to Act. Choose **Review step** to see a proposed change or command. You can reject a
step and add a note. Flagged commands need a separate confirmation. Approve only changes you understand. Steps with
shortened previews, unexpected kinds or hidden control characters must be approved on the PC. Choose **Stop task** to
request cancellation.

Leaving the screen closes its connection. The PC keeps working. If the connection drops
while the task screen is open, Orbit can reopen the task after authenticating with the same paired PC and fetching a
fresh snapshot; after restarting the Android app, choose the task again from the current list or request a fresh view
with a still-valid alert. If a reply was lost, check the task before you repeat an action.
The app never resends a write or an approval on its own.

## Follow a running task

Choose **Follow on phone** on a running Fleet or project task. Orbit follows one task at a time for up to an
hour, even after you leave the screen. Tap the quiet notification to open that task. The timer starts when
you tap Follow. Fleet also shows its turn count. Task names, file names and commands stay out of the notification.
On Android 16 and later, Android decides whether to show it as a Live Update.

Choose **Stop following** in Orbit or in the notification to leave the task running on the PC. Following also
ends when the task stops running, the pairing changes or the phone loses contact after retries. To follow again,
tap **Follow on phone**.

## Get alerts for questions and results

Choose **Watch for an hour** in Fleet to get a notification when a Fleet plan is ready, a task needs you, or a task or run
finishes. Tap to open the current plan or task. You still decide whether to approve a step. The lock screen hides task names.
While someone types or moves the mouse on the PC, new notifications wait, because the PC shows them there. What still needs
you arrives about a minute after the last input. This needs a PC that can tell; Linux with Wayland can't.

## Sync chosen chats

1. On the PC, open **Phone** and turn on **Sync the chats I choose**.
2. On Android, open **Orbit Desktop** and turn on **Sync chosen chats with this PC**.
3. Open the menu next to a chat and choose **Sync with PC**, or tick the chat on the PC.

The chosen chats sync while Orbit is open on the phone and the PC is reachable. Choose a model the first time you write in a chat
that came from the PC.

A rename and a message edit can sync together. If both devices rename a chat differently, or syncing would replace your edits,
the chosen chat shows the PC version. Look for **Sync conflict · Phone copy** in the chat list to read your version.
This copy stays on the phone unless you choose to sync it. Rename it to clear the label. For different conversation branches,
the version arrows also let you switch paths.

**Stop syncing with PC** keeps both copies. Deleting a chat on one device never deletes it on the other.

## Remove the pairing

**Forget this PC** removes the saved key from this phone. To revoke access from the PC, use **Revoke** in its list of
paired phones. If the PC's address changes, revoke the old pairing and pair again.

## Implementation notes

- The [phone link](https://github.com/orcaonmars/orbit-desktop/blob/main/docs/PROTOCOL.md) uses Noise IK for authentication and ZXing to read QR codes. The link uses TCP, normally on
  port 18813. The phone checks the pinned PC key and its own device ID before it saves the pairing in Android
  Keystore-backed storage. Only one PC is saved at a time. The app stores no task history or pairing code with the key.
  **Delete all local data** also removes the pairing.
- The phone accepts the server's flat event format and the nested format in the protocol document. A gap in the event
  sequence triggers a fresh snapshot. Before a decision, the app checks a fresh copy of the step against the preview
  on screen. Protocol v1 has no atomic preview hash, so the PC must still reject obsolete steps.
- Unit tests cover the protocol with a test vector and a loopback responder:
  `bash gradlew :app:testDebugUnitTest --tests '*Desk*'`.
- A device test covers the real UI, a generated QR code, the TCP session, storage, approvals, stop, reconnect and
  erasure with a synthetic peer. It needs a disposable debug emulator and no real computer:

  ```sh
  ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest \
    -Porbit.testRunner=com.hydrogen.ai.DesktopInstrumentation
  # Install both APKs on the same disposable emulator, then run
  adb -s <disposable-emulator> shell am instrument -w -e disposableSynthetic true \
    com.hydrogen.ai.test/com.hydrogen.ai.DesktopInstrumentation
  ```

  The test passes when its output includes `ORBIT_DESKTOP_PASS` and it writes `files/desktop-receipt.json`. It runs
  no commands on a real computer.

Physical camera capture, a live Electron build, roaming between networks, Tailscale, and pairing with a physical phone
are not covered by these tests. Test them with a disposable project, and check the PC's approval and revocation
behavior. Never record pairing codes or task contents in a test log.
