# Orbit

An Android chat app for AI models, with your own keys and your choice of provider.

I built this because I wanted one app on my phone that could talk to whatever model I felt like using that day,
without signing up for yet another subscription or handing my chats to some middleman server. You paste a key,
pick a model, and talk. That's most of it.

The latest 1.0 source is [tagged here](../../releases/tag/v1.0.0). This branch contains **1.1 development work**.
Check the release assets for a signed APK and checksum before installing. Source archives cannot be installed on a phone.

## Try web search on the development branch

1. In **Models and providers**, set up a Gemini chat model with Google AI Studio, or choose OpenAI and set
   **Advanced settings → API format → Responses API**. Use your own provider key.
2. In a text chat, tap the globe next to the attachment button. Review what the provider can search and choose
   **Allow search**. Search is off by default. Tap the globe again to turn it off.
3. Ask a time-sensitive question. The model decides whether to search. Tap a numbered citation or expand
   **Sources** to check the original sites. A search can cost extra, and a citation can still be wrong.

This uses [OpenAI web search](https://developers.openai.com/api/docs/guides/tools-web-search/) or
[Gemini grounding](https://ai.google.dev/gemini-api/docs/google-search) through the selected provider.
Availability varies by model and account. Orbit does not add a search tool to custom endpoints, Chat Completions,
local servers, Gemma, model comparisons or photo batches. Search pauses when a chat includes images.

The provider can form queries from the chat text, including pasted or imported text. For web-enabled turns,
Orbit skips saved memory, personalization, custom instructions, project files and PC actions. Earlier messages
may still contain sensitive information. Start a fresh chat for a private topic. Source links are stored with
the answer and included in Markdown exports. Orbit does not download cited pages in the background.

## Try Orbit Desktop in a debug build

From the sidebar profile menu, choose **Orbit Desktop** to pair with a compatible PC, start a plan in a shared
folder and review proposed changes. This preview needs the desktop phone-link v1 branch. It is separate from
the Python PC Companion and stays out of release builds pending physical-device testing.
See the [pairing and task guide](docs/DESKTOP-PREVIEW.md).

## What changed in 1.0

- Partial-response recovery, prompt Stop handling and retry isolation for interrupted streams.
- Protected history recovery and streamed storage for large conversations.
- Unsent text and staged files restored for normal chats after restart; temporary drafts stay in memory.
- Context preview aligned with the actual send budget and bounded Google model-list pagination.
- Improved theme contrast and full completed reply accessibility labels.

Availability depends on the selected service and model. See [build and verification instructions](docs/BUILDING.md)
and [candidate installation and rollback](docs/PRIVATE-RC.md). Real-provider, physical-device, independent review,
security and beta acceptance remain separate gates.

## What is new in 0.3.5-alpha

- Choose Responses API or Chat Completions in a compatible provider's advanced settings.
- Model discovery handles pasted response endpoints.
- Responses API streaming supports live text, available reasoning summaries and token usage.

## What is new in 0.3.4-alpha

- Delete any saved model from its menu, including the one in use; Orbit switches to another saved model first.
- Delete a whole provider, with its saved models and saved key, from its menu or the header of its page.
- The provider in use is listed first, and favorites sit at the top of each provider.
- A service that blocks requests until billing is verified now says so, instead of showing out of credits.

## What is new in 0.3.3-alpha

- Each service's own photo limit per message; photos past it go into numbered grid images instead of being dropped.
- Photos are scaled to 1568 px before sending, so large camera photos are no longer turned away.
- A busy free OpenRouter model no longer looks like every saved key ran out, and other limit messages are clearer.
- A photo from earlier in a chat that can no longer be read no longer blocks later messages.

## What is new in 0.3.2-alpha

- A two-level model switcher: recent and favorite models first, then one list per provider.
- A new home screen with quiet start ideas; replies no longer dim while streaming or jump when they finish.
- Settings, About and other sheets clear the navigation bar, including with 3-button navigation.
- Pairing with a PC no longer crashes on Android 8 to 12, and read aloud picks the best on-device voice.
- New line icons, 12 dp buttons and clearer labels and error messages.

## What is new in 0.3.1-alpha

- A simpler provider picker and guided account, model, and connection setup.
- Model discovery no longer switches the active chat or saves unfinished credentials.
- Accurate daily-quota and temporary rate-limit messaging.

## What is new in 0.3.0-alpha

- In-conversation search, searchable prompts, compact reply actions and playback controls.
- Clean APIs preset, model favorites, supported reasoning options and retry isolation.
- Safer local storage, backups, attachments and project imports.
- Improved context accounting and code export snapshots.

Test results belong to an exact source commit and build. CI reports and release notes should identify both;
historical test counts are not evidence that the current candidate passed.

## What it does

- **Lots of providers.** Anthropic, OpenAI, Google Gemini, OpenRouter, Groq, Mistral, DeepSeek, xAI, Together,
  Fireworks, Cerebras, Hugging Face, NVIDIA, Moonshot, Qwen, SambaNova and Cohere each get their own setup card.
  Other compatible services can use "Another service". Local servers such as LM Studio or Ollama can provide
  chat over your own network. Local use needs a reachable server and model; voice services may still use a network.
- **Backup keys.** Save extra authorized keys for the same service. Eligible failures can retry with another
  saved key; the service's limits and terms still apply.
- **Photos and files.** Send pictures, PDFs, Word files and plain text along with your message.
- **It can make PDFs.** Take a photo of a worksheet, ask for it filled in as a PDF, and you get a real document back
  that you can open, share or save. Do check the answers though. The model is guessing like everyone else.
- **Projects.** Group chats with their own instructions and files, for when you're working on one thing for a while.
- **Edit and retry.** Change a message or ask again, then flip between the versions with the little arrows.
- **Thinking, folded away.** For models that reason before answering, you can see how long it thought and open it up
  if you're curious.
- **Voice.** Talk instead of typing, plus a separate calm screen for back-and-forth voice chat.
- **Temporary chats**, an archive for stuff you want out of the way, and rendering for
  tables, code blocks and quotes.

## Privacy

Orbit does not require an Orbit account or a central chat service. Saved chats and settings are stored on your
device. Normal unsent drafts are saved locally too; chat exports do not include those drafts. Sending a message sends the conversation context and selected attachments to the configured provider
endpoint. That provider's retention and privacy terms apply. Optional PC connections, sharing and exported files
have their own destinations.

Saved API keys use encryption backed by Android Keystore and destination-scoped storage. This is a design
boundary, not a guarantee against every device or service compromise. Backups and exports may contain sensitive
conversation content; keep them somewhere you trust.

Voice input prefers on-device recognition when available, and can fall back to Android's configured recognition
service. That service may process audio online. Read aloud uses the device's text-to-speech engine. Check your
engine and language settings when offline processing matters.

## Install

Use an APK from a release you trust in [Releases](../../releases), read its known limitations and compare its
SHA-256 with the published checksum before installing. Android may require permission to install from that
source. Investigate system security warnings before proceeding. CI debug builds are development artifacts.

Needs Android 8.0 or newer.

## Building it yourself

Use JDK 21, Android SDK platform 35 and Build Tools 36.0.0. The checked-in Gradle Wrapper selects Gradle 9.1.0.

```
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug
```

On Windows, use `gradlew.bat` for the same tasks. See [BUILDING.md](docs/BUILDING.md) for SDK setup, conditional
companion tests, device instrumentation, unsigned release output and reproducibility limits.

## Known gaps

- So far it's been tested mostly on the Android emulator, plus a pile of unit tests. Real-phone bug reports are
  very welcome.
- Hosted providers change their APIs now and then. If one breaks, open an issue with the error text from
  Settings > Error log. Review and redact logs before sharing them; include the app version and steps to reproduce.
- Provider cards describe supported formats and setup routes. Their presence is not proof that every service,
  model, account tier or regional endpoint has passed end-to-end testing.
- PC companion interoperation needs separate companion source and a test harness. Physical phone-to-PC and
  production upgrade checks remain separate release gates.

## License

MIT. See [LICENSE](LICENSE).
