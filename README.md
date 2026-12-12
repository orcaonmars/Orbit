<p align="center"><img src="docs/brand/icon-512.png" width="88" alt=""></p>
<h1 align="center">Orbit for Android</h1>

<p align="center"><b>Send hundreds of photos in one message.</b><br>Compare up to four answers from AI models you choose.</p>

<p align="center"><a href="https://github.com/orcaonmars/Orbit/releases/latest"><b>Download the Android APK</b></a> · Android 8+ · Free and open source</p>

<p align="center">Bring your own API key or connect to a compatible server.<br>Your provider may charge for several requests per message.</p>

[![Watch Totality in widescreen. A grid of eclipse images illustrates “200 photos. One message.”](docs/launch/ad/totality.jpg)](docs/launch/ad/orbit-wide.mp4?raw=true)

<p align="center"><i>Totality</i> · 31-second scripted demo<br><a href="docs/launch/ad/orbit-wide.mp4?raw=true">Wide MP4</a> · <a href="docs/launch/ad/orbit-vertical.mp4?raw=true">Portrait MP4</a> · <a href="docs/launch/ad/TRANSCRIPT.md">Descriptive transcript</a></p>

## Try it with your own model

1. Under **Assets** on the release page, download the `.apk` file. For v1.1.0, [verify `Orbit-1.1.0.apk`](RELEASE-NOTES.md#verify-orbit-110). Open the file to install. Android may ask you to allow installs from your browser.
2. In Orbit, enter your provider’s API key or connect to a server your phone can reach. Choose a model that accepts photos.
3. [Get the numbered eclipse images](docs/ECLIPSE.md#run-it-with-your-own-model). Attach frames 141–150 or all 200. Ask **Which image shows totality? Give the three-digit number printed on it and explain what you see.**
4. If Orbit splits the photos into batches to fit your provider’s image limit, check the extra request count in the photo tray before sending. Compare the result with the guide.

The v1.1.0 APK uses the earlier icon. The new icon and the offline **Try a sample** walkthrough are in [builds from this source](#build-and-contribute).

If you use Obtainium, add `https://github.com/orcaonmars/Orbit` as the source. See the [release notes](RELEASE-NOTES.md) for updates.

## What you can do

| When you want to… | In Orbit |
| --- | --- |
| Find one image in a shoot | Attach a set in one message. Orbit can read it in parts, then answer from numbered notes and an overview. [Try the example](docs/ECLIPSE.md). |
| Get a second opinion | Choose **Ask another model** on the latest reply. Compare up to four answers, one at a time, without retyping the question. |
| Explore a different direction | Choose **Branch from here** to keep the original conversation intact. |
| Work with the same files tomorrow | Group chats into a project with shared files and instructions. Search your history or pin a chat. |
| Check an answer | Use web search in a supported text chat and open the listed sources. |
| Take the work elsewhere | Export a conversation to Markdown or PDF, or copy a table as CSV. |

<p align="center">
  <img src="docs/screenshots/1.1-public/firstrun.png" width="22%" alt="Welcome screen with Google Gemini and a link to other services and local models">
  <img src="docs/screenshots/1.1-public/drawer.png" width="22%" alt="Chat drawer with search, New project and recent conversations">
  <img src="docs/screenshots/1.1-public/chat.png" width="22%" alt="A reply groups eight receipts in a table with Copy table and Copy CSV actions">
  <img src="docs/screenshots/1.1-public/settings.png" width="22%" alt="Searchable settings for personalization, memory, appearance and providers">
</p>

## Where your data goes

Orbit has no ads or tracking. You don’t need an Orbit account. Chats, notes and keys are stored on your phone. When you send a message, your chosen service or server receives the prompt and attachments. **Temporary chat** skips saved history and memory. It still sends your request to the service you select. Backups exclude keys.

## Build and contribute

Use JDK 21 and Android SDK 35. Run `./gradlew :app:assembleDebug` or see the [build and test guide](docs/BUILDING.md).

Curious how one message can hold hundreds of images? Start with the [photo planner](app/src/main/java/com/hydrogen/ai/model/PhotoReadingPlan.kt) and [its tests](app/src/test/java/com/hydrogen/ai/model/PhotoReadingPlanTest.kt). If you find a limit, [report it](CONTRIBUTING.md) with your app version, photo count and the message you saw. Please leave private images, addresses and keys out of reports.

If Orbit earns a place on your phone, a star on [GitHub](https://github.com/orcaonmars/Orbit) helps others find it.

[MIT license](LICENSE) · [Build status](https://github.com/orcaonmars/Orbit/actions/workflows/android.yml) · [Good first issues](docs/GOOD-FIRST-ISSUES.md)
