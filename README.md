<p align="center"><img src="docs/brand/icon-512.png" width="88" alt=""></p>
<h1 align="center">Orbit for Android</h1>

<p align="center"><b>Send hundreds of photos in one message. Compare up to four answers in one chat.</b></p>

<p align="center"><a href="https://github.com/orcaonmars/Orbit/releases/latest"><b>Download the Android APK</b></a> · <a href="docs/launch/ad/orbit-wide.mp4">Watch the 31-second film</a> · <a href="docs/ECLIPSE.md">Try the photo example</a></p>

<p align="center">Android 8+ · Free and open source · No Orbit account, ads or tracking</p>

[![Orbit finds the one frame showing totality in a set of 200 eclipse images](docs/launch/ad/totality.jpg)](docs/launch/ad/orbit-wide.mp4)

Orbit is a chat app for models you choose. Bring a service key or connect to a compatible server on your own network. Orbit is free. A service can charge for requests.

## Start here

1. On the [latest release](https://github.com/orcaonmars/Orbit/releases/latest), open **Assets** and download the file ending in `.apk`. Install it on your Android phone.
2. Pick a service and enter its key, or connect to a server your phone can reach. Choose a model that accepts photos for the eclipse example.
3. Attach the pictures, ask **Which photo shows totality?** and send once. If your service has a photo limit, Orbit previews the extra requests and shows which photos it is reading.

If you use Obtainium, add `https://github.com/orcaonmars/Orbit` as the source. See the [release notes](RELEASE-NOTES.md) for verification and updates.

## What you can do

| When you want to… | In Orbit |
| --- | --- |
| Find one image in a shoot | Attach a set in one message. Orbit can read it in parts, then answer from numbered notes and an overview. [Try the example](docs/ECLIPSE.md). |
| Get a second opinion | Choose **Ask another model** on a reply. Compare up to four answers, one at a time, without retyping the question. |
| Explore a different direction | Choose **Branch from here** to keep the original conversation intact. |
| Work with the same files tomorrow | Group chats into a project with shared files and instructions. Search your history or pin a chat. |
| Check an answer | Use web search in a supported text chat and open the listed sources. |
| Take the work elsewhere | Export a conversation to Markdown or PDF, or copy a table as CSV. |

<p align="center">
  <img src="docs/screenshots/1.1-public/firstrun.png" width="22%" alt="Welcome and service choices">
  <img src="docs/screenshots/1.1-public/drawer.png" width="22%" alt="Find chats and projects">
  <img src="docs/screenshots/1.1-public/chat.png" width="22%" alt="A table in a conversation">
  <img src="docs/screenshots/1.1-public/settings.png" width="22%" alt="Appearance, memory and settings">
</p>

## Where your data goes

Orbit stores chats, notes and keys on your phone. When you send a message, the selected service or server processes the content it receives. **Temporary chat** skips saved history and memory. It still sends your request to the service you select. Backups exclude keys.

## Build and contribute

Use JDK 21 and Android SDK 35. Run `./gradlew :app:assembleDebug` or see the [build and test guide](docs/BUILDING.md).

Curious how one message can hold hundreds of images? Start with the [photo planner](app/src/main/java/com/hydrogen/ai/model/PhotoReadingPlan.kt) and [its tests](app/src/test/java/com/hydrogen/ai/model/PhotoReadingPlanTest.kt). If you find a limit, [report it](CONTRIBUTING.md) with your app version, photo count and the message you saw. Please leave private images, addresses and keys out of reports.

If Orbit earns a place on your phone, a star on [GitHub](https://github.com/orcaonmars/Orbit) helps others find it.

[MIT license](LICENSE) · [Build status](https://github.com/orcaonmars/Orbit/actions/workflows/android.yml) · [Good first issues](docs/GOOD-FIRST-ISSUES.md)
