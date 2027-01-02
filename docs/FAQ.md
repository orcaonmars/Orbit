# Pagoda for Android: FAQ

**Where do I download Pagoda?**

On Android 8.0 or newer, install the APK under **Assets** in the
[latest GitHub release](https://github.com/orcaonmars/Orbit/releases/latest).
Use the APK, not the source ZIP. Check the release notes for its SHA-256.

**Do I need an account or subscription?**

There’s no Pagoda account. [Hosted providers](PROVIDERS.md) need their own API key
and may charge for requests. A chat subscription isn’t an API key. For a model
on your own computer, [connect Ollama](OLLAMA.md).

**How do I ask about lots of screenshots?**

Pick a model that accepts images. Attach screenshots in one message and ask for
photo numbers. Pagoda can use several requests for a large batch. Try a few first
to check readability and cost. Check important figures against the originals: in
a finished answer, tap a photo number to open that exact photo. Lists such as
“photos 3, 7 and 12” and Chinese labels such as “照片 3” or “第 3 张照片” work too.

**Does stopping a reply stop the charge?**

Not always. Stop closes the connection on your phone, but a hosted provider may
finish and count the reply anyway. The same goes for a reply cut off because
Pagoda closed. Pagoda never resends either one by itself. If you tap Try again, any
text that had already arrived stays as an earlier version of the reply.

When Pagoda reads a large photo set in parts, it sends a part again by itself only
if the provider turned it away as busy. If a part times out, loses its connection
or comes back empty, Pagoda leaves it out, tells you which photos weren’t read, and
says the provider may still count it. Try again sends only the missing parts, then
the overview. A model on your own server gets one more try, since that costs nothing.

**Why can’t I tap a photo number or find Fleet?**

Photo links and Fleet need Pagoda 1.2.0 or later, so [update Pagoda](INSTALL.md) first. For Fleet,
[pair your own Windows PC](PAIRING.md#pair-a-pc) and keep it reachable.

**What stays on the phone?**

Saved chats live on this device. Sending a message shares the question, relevant
history and any included photos or context with the selected provider. Pagoda leaves
out metadata such as place, time and camera from JPEG, PNG, WebP, GIF and HEIC photos it sends. Temporary
chats stay out of saved history and backups; the provider can still retain requests.
If Pagoda closes while reading a large photo set, notes from the finished parts stay
on the phone so Try again doesn’t pay for them twice. They are removed once the
question is answered, or with the chat.
[How Pagoda protects your data](SECURITY.md)

**What happens to a message I’m still editing?**

If you leave the chat or close Pagoda while editing a sent message, your changes are
there when you come back. They stay on the phone, apart from the chat’s normal
draft, and are never sent until you tap Send. Cancel drops them.

**Can I search replies I regenerated or messages I edited?**

Yes. The chat list’s search also looks through earlier versions. If only an earlier
version has your words, opening the result switches the chat to that version. Use
the arrows under the message to switch back.

**Can I bring chats from another app?**

Yes. Settings, **Import chats** reads ChatGPT and Claude exports and backups from RikkaHub,
Kelivo, Chatbox and Cherry Studio. Choose the zip you downloaded; there is no need to
unpack it. You see how many chats are new and what stays behind before
anything is saved. Only shown text comes across, never keys, settings or files. Imported
chats are saved on the phone, so **Search chats** finds them without a connection. A chat
that is too long is left out. If the rest holds more than fits, the newest chats are
imported first. Import the same file again to add older ones.

**What does a chat backup hold?**

Settings, **Back up chats** saves chat text and reply versions as one file. It never
holds photos, files, drafts or keys. **Restore chats** first shows how many chats
will be added, how many are already on the phone, and what is damaged or missing.
Nothing changes until you choose Restore, and chats already on the phone are kept.
If a chat on your phone lacks messages that the backup has, you can choose to add the
backup’s version as a separate copy. Your own chat is never changed.
A restored chat has no saved model. Before its first new message, Pagoda says which model
and provider would get the chat. Keep that one or pick another; nothing is sent until you do.
A restored chat shows the names of its photos and files, marked **Not in the backup**.
You can search for those names, but the files can’t be opened or sent.
If you ask such a question again, Pagoda first tells you they would be left out.

**Can I keep backups on my own server?**

Yes. Settings, **Online backup** saves chats to a WebDAV folder, such as one on Nextcloud.
Pagoda encrypts them on the phone with your backup password and sends them only when you tap
**Back up now**. The folder keeps the latest backup and the one before. Pagoda can’t reset
the backup password, so write it down.

**Why didn’t my scheduled prompt run on time?**

Android picks the exact moment to save battery. It waits while the battery is low or
the phone is offline, and some phones hold back apps you rarely open. More than 6 hours
late, that time is skipped. The provider’s key must be saved on the phone, and only
prompts of the profile that is open run.

**Why does Pagoda stop working in the background on my phone?**

If alerts arrive only when you open Pagoda, check **Settings > Apps > Pagoda > Notifications**.
For PC alerts, keep the paired computer awake and connected. If the phone puts Pagoda to sleep,
try the settings below for Pagoda alone. They can increase battery use. Names vary by software version.

**Samsung (One UI)**

- Open [Settings > Battery > Background usage limits](https://www.samsung.com/us/support/answer/ANS10002534/).
  Remove Pagoda from **Sleeping apps** or **Deep sleeping apps** if listed.
  In **Never auto sleeping apps**, tap **+ > Pagoda > Add**. Earlier versions call this **Never sleeping apps**.
- If the phone still pauses Pagoda, choose [Settings > Apps > Pagoda > Battery > Unrestricted](https://www.samsung.com/us/support/troubleshoot/TSG10001337/).

**Xiaomi (HyperOS)**

- Turn on Pagoda under [Settings > Apps > Permissions > Background autostart](https://www.mi.com/uk/support/faq/details/KA-507608/).
- Choose [Settings > Battery > Pagoda > No restrictions](https://www.mi.com/global/support/faq/details/KA-538010/).
  On phones with **Battery saver** in app info, use **Settings > Apps > Manage apps > Pagoda > Battery saver > No restrictions**.

Open Pagoda again after changing the settings. Android can still delay background work.

**Why is a chat shown as plain text?**

Pagoda crashed while that chat was open. It reopens as plain text so you can still
read, copy and share it. Your other chats aren’t affected. Tap **Show normally** to
go back to the usual view.

**The connection test passed. Why did my message fail?**

The test sends one very short text message. A long chat, a photo or a tool can still
go past what the model or your plan allows. Try a short text message first. If that
works, check image support and request limits.
For help, [report a bug](https://github.com/orcaonmars/Orbit/issues/new/choose)
without sharing keys, pairing codes or private messages.
