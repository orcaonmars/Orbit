# How Pagoda protects your data

Pagoda encrypts saved provider credentials and desktop pairing records with keys held by Android Keystore.
Each profile has its own keys there. Profiles keep data apart; they are not a lock, and anyone who can open Pagoda can open each of them.
Connection diagnostics hide known credential values before they reach the error log.

## Pairing with Pagoda Desktop

Check the fingerprint on the PC before confirming the phone. The code is short-lived and bound to the
desktop identity and the addresses it advertised. Pagoda uses an authenticated, encrypted Noise session.
A disconnected session does not replay a request.

Only tasks in folders shared by the desktop are available for task review. On the phone, a command
or file change needs a complete, unchanged preview. Risky commands require a second confirmation.
Fleet guidance and replies do not approve actions. When an agent program on the PC asks for permission,
the phone can approve only a request it shows in full, and only that one. Every command needs a second yes. You can revoke a phone from the PC.

A Fleet goal started on the phone names the project, models and cap that were on screen. The PC refuses it when any of
them changed. Deleting the copies of a finished run needs its own yes for that exact list. The new plan waits for approval,
and Pagoda never sends a goal twice on its own. Speech for a goal becomes text through the phone’s own recognizer; the
audio doesn’t go to the PC.

Files, photos and words that another app shares with Pagoda, and text you select and send to **Ask Pagoda**, only go into the
message box. Nothing is sent until you press Send, and Pagoda never opens its own private files for another app.

**Fix on my PC** in Android’s share sheet takes one picture and opens the goal page with it. Pagoda draws the picture again in
a smaller size, which leaves out hidden details such as the location, and keeps it in memory only. The page shows the picture
and names the one model that reads it. Nothing is sent until you press **Draft a plan**. What the model saw is part of the
plan, so the phone can approve only a plan that shows all of it. The entry appears only after a paired PC said it takes screenshots.

When the PC allows it, the phone can answer a change that its settings agent proposed there. It can’t start or edit one.
An answer names the exact change that was on screen and is sent once. A change with a setting, value or model the phone
doesn’t know can only be declined on the phone. Turning on Full autonomy always needs the PC.

When the PC allows it, the phone can allow one waiting push or merge of a pull request. It can’t start, stop or change that work. An
answer names exactly the files, branch and commit that were on screen and is sent once; after a lost connection the phone never repeats it. The
phone offers no yes when a file is missing, has hidden or misleading characters, or the PC sends a kind of merge that the phone doesn’t know. Titles,
branch names and files are shown as plain text, and the page can’t be captured in a screenshot.

## Chat sync with your PC

Nothing syncs until you turn it on in both apps and choose a chat. Chosen chats go straight to the paired PC over the same encrypted
session, only while Pagoda is on screen. Finished messages, their file names and the names of the models travel. Files, thinking, tool results,
instructions, comparisons and temporary chats stay on this phone. The PC hides text that looks like a key before it sends a chat; this
phone sends your messages as you wrote them. A chat that arrives from the PC asks you to choose a model before you can send from it, so
nothing in it reaches a provider by surprise. Deleting a chat on one device leaves the other copy alone. Another PC starts with sync off.

## PC file sharing (Pagoda PC Companion)

Use a current version of Pagoda PC Companion. Both USB and Wi-Fi pairing verify that the PC knows
the code without sending the code itself. Subsequent requests use authenticated encryption.

## Live voice

Off until you start it, each time. While it is on, your voice goes straight from the phone to OpenAI with your key, together with your
instructions and up to 30 recent messages of the chat as text. Photos and files stay on the phone. Pagoda keeps the words and never the sound. It ends when
you leave the screen, after two quiet minutes, when another app needs the sound, or at the chat's spending cap. Without headphones the microphone sends silence while
the model speaks.

## Tool servers

A tool server (MCP) is someone else's computer: it gets what a model sends to its tools, and its answers go to your model. Add only servers you
trust. Pagoda connects to them over HTTPS, and encrypts their addresses, keys and sign-ins on the phone. Each tool asks before every use, showing all it would send,
until you choose **Always allow**; when a server changes a tool, that choice ends. A tool is never repeated by itself. If a connection is lost
halfway, it may have run anyway. A tool's answer can hold text that tries to steer the model, so be careful with **Always allow** for tools that
change or send something.

## Online backup

Online backup is off until you set up a folder on your own server, and nothing is sent until you tap **Back up now**. Your chats are
encrypted on the phone with AES-256 and a key made from your backup password. The server never gets that password, and Pagoda doesn't
keep it. If you forget it, the backups can't be opened. Only `https://` addresses are accepted, and Pagoda never follows the server to
another address with your sign-in. The server can still see when you back up and how large the file is.

## Provider codes

A QR code can come from anyone, so reading one only fills in the setup page, after a review that leads with the address.
Pagoda names a provider by its address, never by the name in the code. It refuses the same addresses as the setup page,
and also ones with a user name, query or fragment. A key in a code is ignored unless you say it is yours. Codes that Pagoda
makes never hold a key.

## Scheduled prompts

A scheduled prompt goes to the provider you chose for it, at the times you set. It carries the message and Pagoda's standard
instructions, not your personal details, memory, projects or tools. The key stays in the Android Keystore. A request that
was cut off is never sent again by itself, because it may have been billed. The notification shows the prompt's name,
never the answer.

## Plain HTTP on your home Wi-Fi

Pagoda's network security config blocks plain HTTP everywhere except this phone (localhost) and the Android
emulator. Two things still talk plain HTTP to your own PC, through a small built-in client
(`companion/LanHttpTransport.kt`) instead of loosening that config for the whole app:

- **Your model server (LM Studio or Ollama).** Only when you enter an `http://` address that is a private IPv4
  literal (10.x, 172.16–31.x, 192.168.x or 100.64–127.x), with no user name, query or fragment. There is no DNS
  lookup and no redirect. Pagoda refuses to send an API key this way, because anyone on the same network could read
  it, so the chat, its photos and the model list travel unencrypted on that network. Use it only on a network you
  trust, or put the server behind HTTPS.
- **Pagoda PC Companion file sharing.** Every request after pairing is encrypted end to end with AES-GCM, and pairing
  proves knowledge of the code without sending it. Only the health check, the pairing handshake (which holds no
  secret) and request headers are readable on the network.

Public hosts always need HTTPS.

## Checking for new versions

Pagoda asks once, after your first few replies, whether it may check GitHub for new versions, and does nothing before a yes.
It then asks for the newest version number at most once a day. GitHub sees your IP address and the word "Pagoda". The app
never downloads or installs an update. Android is asked for notifications only when the first new version is found.
Settings turns the check on or off.

## Crash reports

Crash reports are off by default. Turn on **Settings > Data controls > Save crash reports** to keep the most recent
report on this phone. Turning it off deletes the saved report.

On the next start you can read or delete the report. It lists the Pagoda version, Android API level, error types and
code locations. Pagoda leaves out exception messages and file names and filters key patterns. Nothing is shared
automatically. Choosing email opens a draft. Choosing GitHub sends the report to GitHub to fill in the issue form.
You can edit or discard the draft. Submitted issues are public.
