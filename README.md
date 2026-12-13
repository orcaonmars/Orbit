[![Orbit. Your models. One chat. Open source for Android. No Orbit account. The model picker and a Yosemite book outline in dark and light themes.](docs/brand/orbit-banner.jpg)](docs/launch/ad/orbit-wide.mp4?raw=true)

<h1 align="center">Orbit for Android</h1>

<p align="center">Ask once, compare up to four answers, and keep your chats and files together in projects.<br>Free and open source · Android 8+ · No Orbit account</p>

<p align="center"><a href="https://github.com/orcaonmars/Orbit/releases/latest"><b>Download the Android APK</b></a> · <a href="RELEASE-NOTES.md#verify-orbit-110">Verify v1.1.0</a> · <a href="#build-and-contribute">Build from source</a></p>

<p align="center"><b>Watch <i>Field Notes</i></b> · 35-second scripted tour<br><a href="docs/launch/ad/orbit-wide.mp4?raw=true">Widescreen</a> · <a href="docs/launch/ad/orbit-vertical.mp4?raw=true">Portrait</a> · <a href="docs/launch/ad/TRANSCRIPT.md">Descriptive transcript</a></p>

## Start a conversation

1. Download the APK under **Assets** on the release page and open it to install. Android may ask you to allow installs from your browser.
2. Connect a provider with your API key or enter a compatible server address your phone can reach. Pick a model in the top bar. **Providers may charge for requests**, including searches, extra answers and photo batches.
3. Try *Give my Yosemite photo book a three-word title.* On the latest reply, open **More reply actions → Ask another model**. Choose another compatible model on the same service to compare answers without retyping the prompt.

<p align="center">
  <img src="docs/launch/ad/film/public/ui/switch.png" width="23%" alt="Choose a saved model or manage providers and a local server">
  <img src="docs/launch/ad/film/public/ui/paper.png" width="23%" alt="A photo book outline organized around scale, movement and light">
  <img src="docs/launch/ad/film/public/ui/sources.png" width="23%" alt="OpenAI web search answer with two National Park Service sources expanded">
  <img src="docs/launch/ad/film/public/ui/compare.png" width="23%" alt="Two title ideas for the same book, Light on Granite and Where Water Burns">
</p>

*Captured in Orbit with fictional conversations. [Film and photo credits](docs/launch/ad/film/README.md#credits). The v1.1.0 APK includes OpenAI web search and uses the earlier icon. The new icon and offline **Try a sample** walkthrough are in [source builds](#build-and-contribute).*

## What you can do

| When you want to… | In Orbit |
| --- | --- |
| Compare answers | Keep up to four answers together, including the original. Request one more at a time. |
| Check a detail | Enable web search in a supported text chat and open the sources behind an answer. |
| Pick a cover | Attach photos and ask a vision model to choose. For larger sets, review the extra requests before sending. [Try a 200-photo example](docs/ECLIPSE.md). |
| Keep working tomorrow | Give a project files and instructions that new chats can share. Search history or pin a chat. |
| Explore another idea | Choose **Branch from here** to keep the original conversation intact. |
| Take the work elsewhere | Export to Markdown or PDF, or copy a table as CSV. |

For Obtainium, add `https://github.com/orcaonmars/Orbit` as the source. See the [release notes](RELEASE-NOTES.md) for updates.

## Where your data goes

Orbit has no ads or tracking. You don’t need an Orbit account. Chats, notes and keys are stored on your phone. When you send a message, your chosen service or server receives the prompt and attachments. **Temporary chat** skips saved history and memory. It still sends your request to the service you select. Backups exclude keys.

## Build and contribute

Use JDK 21 and Android SDK 35. Run `./gradlew :app:assembleDebug` or see the [build and test guide](docs/BUILDING.md).

Curious how one message can hold hundreds of images? Start with the [photo planner](app/src/main/java/com/hydrogen/ai/model/PhotoReadingPlan.kt) and [its tests](app/src/test/java/com/hydrogen/ai/model/PhotoReadingPlanTest.kt). If you find a limit, [report it](CONTRIBUTING.md) with your app version, photo count and the message you saw. Please leave private images, addresses and keys out of reports.

If Orbit earns a place on your phone, a star on [GitHub](https://github.com/orcaonmars/Orbit) helps others find it.

[MIT license](LICENSE) · [Build status](https://github.com/orcaonmars/Orbit/actions/workflows/android.yml) · [Good first issues](docs/GOOD-FIRST-ISSUES.md)
