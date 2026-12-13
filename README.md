[![Orbit for Android. Your models. One chat. The Orbit welcome screen in dark mode.](docs/brand/orbit-banner.jpg)](https://github.com/orcaonmars/Orbit/releases/latest)

<h1 align="center">Orbit for Android</h1>

<p align="center">Use your own API key or local server. Compare up to four answers in one chat.<br>Free and open source · Android 8.0+ · No Orbit account</p>

<p align="center"><a href="https://github.com/orcaonmars/Orbit/releases/latest"><b>Download the APK</b></a> &nbsp; · &nbsp; <a href="#get-started">Set up Orbit</a> &nbsp; · &nbsp; <a href="#build-and-contribute">Build from source</a></p>

<p align="center">
  <a href="docs/screenshots/field-notes/switch.png"><img src="docs/screenshots/field-notes/switch.png" width="31%" alt="Switch between saved models from OpenAI, Google and Anthropic, or connect a local server"></a>
  <a href="docs/screenshots/field-notes/paper.png"><img src="docs/screenshots/field-notes/paper.png" width="31%" alt="A light mode chat plans a Yosemite book around scale, movement and light"></a>
  <a href="docs/screenshots/field-notes/compare.png"><img src="docs/screenshots/field-notes/compare.png" width="31%" alt="Two models suggest titles for the same book, Light on Granite and Where Water Burns"></a>
</p>

<p align="center"><i>Field Notes</i> · A 35-second tour with demo conversations<br><a href="https://raw.githubusercontent.com/orcaonmars/Orbit/20318378c89b99c5cef7b302ec062e77b11da23b/docs/launch/ad/orbit-wide.mp4">Download widescreen</a> · <a href="https://raw.githubusercontent.com/orcaonmars/Orbit/20318378c89b99c5cef7b302ec062e77b11da23b/docs/launch/ad/orbit-vertical.mp4">Download portrait</a> · <a href="https://github.com/orcaonmars/Orbit/blob/20318378c89b99c5cef7b302ec062e77b11da23b/docs/launch/ad/TRANSCRIPT.md">Read the transcript</a></p>

## Get a second opinion

Try asking *“Give my Yosemite photo book a three-word title.”* One model suggests **Light on Granite**. Another offers **Where Water Burns**.

On the latest reply, tap **More reply actions → Ask another model**. Choose another model on the same service. You can compare up to four answers, one at a time. When you continue the chat, only the original answer goes into the next prompt.

- **Check a detail.** Turn on web search in a supported OpenAI text chat. [See the sources](docs/screenshots/field-notes/sources.png) behind an answer about Yosemite’s golden waterfall.
- **Explore a different ending.** Tap **Branch from here** to try another direction while keeping the original conversation.
- **Work across chats.** Add reference files and instructions to a project once. New chats in the project can use them too.
- **Sort through a whole shoot.** Attach hundreds of photos in one message. Orbit splits them into batches for your vision model and shows progress as it goes.
- **Take the result with you.** Export a conversation to Markdown or PDF, or copy a table as CSV.

## Get started

1. Open the [latest release](https://github.com/orcaonmars/Orbit/releases/latest) and download the APK under **Assets**. Open it on your phone and allow installs from your browser if Android asks.
2. Connect a service with your own API key, or enter the address of a server your phone can reach.
3. Tap the model name at the top of the chat to choose a model. Send your first message.

| Connection | What you need |
| --- | --- |
| OpenAI, Anthropic, Google AI Studio, OpenRouter or Groq | An API key from that service |
| Ollama or LM Studio | A running model and a server address on your network |

Orbit is free. **Your provider may charge for requests**, including extra answers, searches and photo batches.

For updates through [Obtainium](https://obtainium.imranr.dev/), add `https://github.com/orcaonmars/Orbit` as the source. See the [release notes and download verification guide](RELEASE-NOTES.md).

## Where your data goes

Orbit stores your chats and keys on your phone. When you send a message, the service or server you chose receives the prompt, relevant context and attachments. **Temporary chat** leaves the conversation out of your saved history. Your provider’s own data policy still applies.

No ads or analytics. Orbit backups exclude API keys.

## Build and contribute

With JDK 21 and Android SDK 35 installed, run `./gradlew :app:assembleDebug`. The [build guide](docs/BUILDING.md) covers setup and tests.

Curious how Orbit handles hundreds of photos? Read the [batching logic](app/src/main/java/com/hydrogen/ai/model/PhotoReadingPlan.kt) and [its tests](app/src/test/java/com/hydrogen/ai/model/PhotoReadingPlanTest.kt). To help out, pick a [first issue](docs/GOOD-FIRST-ISSUES.md) and check the [contribution guide](CONTRIBUTING.md).

[MIT license](LICENSE) · Made by [orcaonmars](https://github.com/orcaonmars)
