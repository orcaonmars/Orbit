# Orbit

Send hundreds of photos in one message. Orbit reads them in parts, then gives you one answer in the same chat.

Orbit is a free, open-source Android chat app. You bring your own API key, pick a provider, and your chats stay on
your phone.

**[Download the latest APK](https://github.com/orcaonmars/Orbit/releases/latest)** ·
**[Add to Obtainium](obtainium://add/https://github.com/orcaonmars/Orbit)**

<p>
  <img src="docs/screenshots/1.1/after-first-run.png" alt="First-run screen with the provider choices" width="200">
  <img src="docs/screenshots/1.1/current-drawer.png" alt="Side drawer with saved chats and projects" width="200">
  <img src="docs/screenshots/1.1/current-more-menu.png" alt="Chat menu with chat instructions and settings" width="200">
  <img src="docs/screenshots/1.1/current-settings.png" alt="Settings screen" width="200">
</p>

## Install

- **APK:** download the file from [Releases](https://github.com/orcaonmars/Orbit/releases). Compare its SHA-256
  with the checksum listed there, then open it. Android may ask you to allow installs from this source.
- **Obtainium:** tap [Add to Obtainium](obtainium://add/https://github.com/orcaonmars/Orbit) on a phone that has
  Obtainium installed. It will check Releases for updates for you.

Needs Android 8.0 or newer. Each release lists its known limits on its Releases page.

## What it does

- **Photos and files.** Send pictures, PDFs, Word files and plain text with your message. Photos past a provider's
  per-message limit go into numbered grid images instead of being dropped.
- **Providers.** Google Gemini, Anthropic, OpenAI, OpenRouter, Groq, xAI, Mistral and DeepSeek have their own setup
  cards. LM Studio and Ollama run models on your PC or home network with no key. Any other OpenAI-compatible service
  goes through "Custom (OpenAI-compatible)" with its base URL, your key and a model.
- **Backup keys.** Save extra keys for the same service. Eligible failures can retry with another saved key. The
  service's limits and terms still apply.
- **PDFs.** Ask for a filled-in worksheet or a document and get a real PDF you can open, share or save. Check the
  answers too, because models get things wrong.
- **Web search (optional).** Turn on the globe in a text chat to let OpenAI or Gemini search the web. Answers show
  numbered sources. Search is off by default and can cost extra with your provider. While it is on for a message,
  Orbit leaves out saved memory, custom instructions and project files.
- **Projects.** Group chats with their own instructions and files.
- **Edit and retry.** Change a message or ask again, then flip between versions with the arrows.
- **Thinking, folded away.** For models that reason before answering, you can see how long it thought and open it up.
- **Voice.** Talk instead of typing, or use the back-and-forth voice screen.
- **Temporary chats** that leave no history, an archive for chats you want out of the way, and proper rendering of
  tables, code blocks and quotes.

Orbit Desktop pairing is a debug-build preview only. From the sidebar profile menu, you can pair with a compatible
PC and review proposed changes to a shared folder. See the [pairing guide](docs/DESKTOP-PREVIEW.md).

## Privacy

Orbit does not require an account or a central chat service. Saved chats and settings stay on your device. Normal
unsent drafts are saved locally too, but chat exports do not include them. Sending a message sends the conversation
context and selected attachments to the provider you configured, under that provider's retention and privacy terms.
Optional PC connections, sharing and exported files have their own destinations.

Saved API keys use encryption backed by Android Keystore and are scoped to their destination. That is a design
boundary, not a guarantee against every device or service compromise. Backups and exports can contain sensitive
conversation content, so keep them somewhere you trust.

Voice input prefers on-device recognition when it is available, and can fall back to Android's configured
recognition service, which may process audio online. Read aloud uses the device's text-to-speech engine.

## Building it yourself

Use JDK 21, Android SDK platform 35 and Build Tools 36.0.0. The checked-in Gradle Wrapper selects Gradle 9.1.0.

```
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug
```

On Windows, use `gradlew.bat` for the same tasks. [BUILDING.md](docs/BUILDING.md) covers SDK setup, device tests,
unsigned release output and reproducibility limits.

## Known gaps

- Most testing so far has been on the Android emulator and in unit tests. Real-phone bug reports are very welcome.
- Hosted providers change their APIs from time to time. If one breaks, open an issue with the error text from
  Settings > Error log. Review and redact logs before you share them, and include the app version and the steps to
  reproduce.
- Provider cards describe supported formats and setup routes. A card does not mean every service, model, account
  tier or regional endpoint has been tested end to end.
- PC companion interoperation needs its own source and test harness.

## Release notes

Release notes for each version are on the [Releases](https://github.com/orcaonmars/Orbit/releases) page.

## License

MIT. See [LICENSE](LICENSE).
