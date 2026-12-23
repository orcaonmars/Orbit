# Get started

1. Install the APK from [GitHub Releases](https://github.com/orcaonmars/Orbit/releases/latest), or [build current source](BUILDING.md#build) for the latest features.
2. To look before setting anything up, tap **See an example** on the first screen. It is made up, works offline and needs no key or photo access.
3. [Choose a provider](PROVIDERS.md). Use its own API key, or connect a downloaded local model. Never paste credentials into a chat.
4. Send a short non-sensitive question. For images, choose a vision model and try a small batch before sending hundreds.
5. To steer tasks, [pair Orbit Desktop](DESKTOP-PREVIEW.md#pair-a-pc).

**From January 2027**, phones start to check who made an app before installing it, country by country. [What that means for Orbit](DEVELOPER-VERIFICATION.md).

## Offline chat

Download a model into LM Studio or Ollama first. Local inference can run without internet; model downloads, hosted providers, web search and remote connections cannot. Keep hosted provider relay and web search off when working offline. Android uses the model on a reachable computer, not on the phone itself.

## Obtainium

[Add Orbit to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.orcaonmars.orbit%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Forcaonmars%2FOrbit%22%2C%22author%22%3A%22Orcaonmars%22%2C%22name%22%3A%22Orbit%22%7D). The [source config](../packaging/obtainium.json) tracks official GitHub releases, not CI builds.

To set it up by hand, install [Obtainium](https://obtainium.imranr.dev/), choose **Add app**, paste `https://github.com/orcaonmars/Orbit`, and confirm GitHub as the source. Select the APK offered by the release. Updates follow published releases, not commits on main. See [Obtainium’s guide](https://wiki.obtainium.imranr.dev/ui_overview/). Keep the same signing certificate; don’t uninstall to bypass a signature mismatch without a backup.

## IzzyOnDroid

An Orbit listing is not verified. Do not expect an install button there today. In an F-Droid-compatible client, follow [IzzyOnDroid’s official repository instructions](https://izzyondroid.org/) and search for Orbit only after a listing is confirmed. Check that its source is `orcaonmars/Orbit` and its package is `io.github.orcaonmars.orbit`; if absent, use GitHub Releases or Obtainium. No store submission is part of this change.
