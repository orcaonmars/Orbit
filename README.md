<p align="center"><img src="docs/launch/orbit-demo.gif" width="260" alt="Orbit: photos sent in one message, then a table of totals"></p>
<h1 align="center">Orbit</h1>
<p align="center">
  <a href="https://github.com/orcaonmars/Orbit/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/orcaonmars/Orbit"></a>
  <a href="LICENSE"><img alt="License: MIT" src="https://img.shields.io/github/license/orcaonmars/Orbit"></a>
  <a href="https://github.com/orcaonmars/Orbit/actions/workflows/android.yml"><img alt="Build status" src="https://github.com/orcaonmars/Orbit/actions/workflows/android.yml/badge.svg"></a>
</p>
<p align="center">
  <img src="docs/screenshots/1.1-public/firstrun.png" width="150" alt="Welcome screen with the service list">
  <img src="docs/screenshots/1.1-public/drawer.png" width="150" alt="Chat list with search and projects">
  <img src="docs/screenshots/1.1-public/chat.png" width="150" alt="A reply with a table and a long-chat notice">
  <img src="docs/screenshots/1.1-public/settings.png" width="150" alt="Settings">
</p>
<p align="center"><b>A chat app for Android that can read hundreds of photos at once.</b><br>Free and open source. No account.</p>
<p align="center"><a href="https://github.com/orcaonmars/Orbit/releases/latest"><b>Download the APK</b></a> · <a href="obtainium://add/https://github.com/orcaonmars/Orbit">Add to Obtainium</a></p>

Orbit is a chat app for AI models. Send it text, photos or files, and it answers. You bring your own key from
OpenAI, Claude, Gemini, OpenRouter or Groq, or run a model on your own computer with Ollama or LM Studio.

**Good for:** anyone with an AI key who wants a simple app on their phone, and people who want to send a pile of
photos (receipts, notes, a whiteboard) in one message.

## What it does

- **Lots of photos in one go.** Orbit splits them across messages when a model can't take them all at once, and
  shows the progress.
- **Your models, your way.** Pick a hosted service or a server on your own network.
- **Web search with sources.** Where the model supports it, answers link to where they came from.
- **Keeps your data on your phone.** Chats, notes and keys stay on the phone. No analytics, no account.
- **Handy extras.** Search across chats, pin the ones you use, export a chat to Markdown or PDF, and share text or
  photos into Orbit from other apps.

## Install

1. Download the APK from the [releases page](https://github.com/orcaonmars/Orbit/releases/latest), or add it with
   [Obtainium](https://obtainium.imranr.dev/) to get updates.
2. Open the file and allow installs from your browser if Android asks.
3. Open Orbit, pick a service, paste your key, and start chatting.

Needs Android 8.0 or newer.

## Build it yourself

You need JDK 21 and Android SDK 35.

```sh
./gradlew :app:assembleDebug
```

The full steps and tests are in [docs/BUILDING.md](docs/BUILDING.md). Release notes are in [RELEASE-NOTES.md](RELEASE-NOTES.md).

## Contributing

Read [CONTRIBUTING.md](CONTRIBUTING.md) first. Small, focused fixes with a test are the easiest to review.

## License

MIT. Made by [orcaonmars](https://github.com/orcaonmars).
