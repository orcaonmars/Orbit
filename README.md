![Orbit for Android. Your models. One chat.](docs/brand/orbit-banner.jpg)

**[Download](https://github.com/orcaonmars/Orbit/releases/latest)** · [Setup](docs/PROVIDERS.md) · [FAQ](docs/FAQ.md) · [简体中文](README.zh-CN.md)

**Send 200 screenshots in one message.** Ask Orbit for the three cheapest train fares. It [reads in batches](docs/ENGINEERING.md#streaming-keep-what-arrived) and points you to **photo 37** for the €17 fare to Lyon.

Use OpenAI, Anthropic, Gemini or OpenRouter. For local models, connect to Ollama on your PC.

<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/brand/photo-fares.png"><img width="100%" src="docs/brand/photo-fares.gif" alt="Orbit reads 200 train fares in five batches. The three cheapest are Lyon (€17), Nice (€21) and Paris (€26). Tapping photo 37 opens the Lyon fare."></picture>

*This 10-second demo uses fictional fares, an illustrated selection and a simulated reply. Waits are shortened.* [Still image](docs/brand/photo-fares.png)

## Why Orbit

- Compare up to four answers in one chat without retyping your question.
- Find a conversation by a phrase you remember, or keep related chats in a project.
- Steer [Orbit Desktop](https://github.com/orcaonmars/orbit-desktop) from your phone. Start a Fleet task, answer a question or stop a run.

<p align="center">
  <a href="docs/screenshots/showcase/compare.png"><img width="32%" alt="Two titles for a Yosemite photo book: Light on Granite and Where Water Burns" src="docs/screenshots/showcase/compare.png"></a>
  <a href="docs/screenshots/showcase/drawer.png"><img width="32%" alt="Chat drawer with projects, three recent chats and a search box" src="docs/screenshots/showcase/drawer.png"></a>
  <a href="docs/screenshots/showcase/settings.png"><img width="32%" alt="Settings for appearance, memory and model connections" src="docs/screenshots/showcase/settings.png"></a>
</p>

## Install on Android 8.0 or later

- **Chat and photos:** Install the APK under **Assets** in the [latest release](https://github.com/orcaonmars/Orbit/releases/latest). For photos, pick a model that accepts images.
- **Photo links and Fleet:** [Build from `main`](docs/BUILDING.md#build) and install `app-debug.apk`. For Fleet, [pair your PC](docs/DESKTOP-PREVIEW.md#pair-a-pc) over your local network or Tailscale.
