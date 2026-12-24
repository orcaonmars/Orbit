[English](README.md) · [简体中文](README.zh-CN.md)

<picture><source media="(prefers-color-scheme: dark)" srcset="docs/brand/logo-on-dark.svg"><img src="docs/brand/logo-on-light.svg" width="220" alt="Orbit"></picture>

[![CI](https://github.com/orcaonmars/Orbit/actions/workflows/android.yml/badge.svg)](https://github.com/orcaonmars/Orbit/actions/workflows/android.yml) [![License](https://img.shields.io/github/license/orcaonmars/Orbit)](LICENSE) [![Release](https://img.shields.io/github/v/release/orcaonmars/Orbit)](https://github.com/orcaonmars/Orbit/releases/latest)

**[Download](https://github.com/orcaonmars/Orbit/releases/latest)** · [Setup](docs/PROVIDERS.md) · [FAQ](docs/FAQ.md) · Made by [orcaonmars](https://github.com/orcaonmars)

**Send 200 screenshots in one message.** Ask Orbit for the three cheapest train fares. It [reads in batches](docs/ENGINEERING.md#streaming-keep-what-arrived) and points you to **photo 37** for the €17 fare to Lyon.

**Works with:** OpenAI · Anthropic · Google Gemini · OpenRouter · Groq · Mistral · DeepSeek · xAI · LM Studio · Ollama · self-hosted relay · OpenAI/Anthropic-compatible servers. [Connection guide](docs/PROVIDERS.md).

**Offline:** downloaded models in LM Studio or Ollama run on your PC over USB or a local network; no internet is needed for local chat with web search and hosted relay off.

<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/brand/photo-fares.png"><img width="100%" src="docs/brand/photo-fares.gif" alt="Orbit reads 200 train fares in five parts, after asking first. The three cheapest are Lyon (€17), Nice (€21) and Paris (€26). Tapping photo 37 opens the Lyon fare."></picture>

*This 10-second demo shows the real app with fictional fares and a simulated reply. Waits are shortened.* [Still image](docs/brand/photo-fares.png)

## Why Orbit

- Compare up to four answers in one chat without retyping your question.
- **In the current source build:**
  - Screenshot results: review receipts as CSV, chat timelines or notes. [Feature guide](docs/FEATURES.md).
  - Bring chats over from ChatGPT or Orbit Desktop: import a file or paste a share code.
  - Steer [Orbit Desktop](https://github.com/orcaonmars/orbit-desktop) from your phone. Start a Fleet task, answer a question or stop a run.

<p align="center">
  <a href="docs/screenshots/readme/hero-1-answer.png"><img width="32%" alt="A night-photography answer with lens, shutter, ISO and focus settings, the second of two versions" src="docs/screenshots/readme/hero-1-answer.png"></a>
  <a href="docs/screenshots/readme/hero-3-compare.png"><img width="32%" alt="Two models title a ridge photo series: Ridge After Dark and Stars Over Stone" src="docs/screenshots/readme/hero-3-compare.png"></a>
  <a href="docs/screenshots/readme/import.png"><img width="32%" alt="Settings with Import chats, from ChatGPT, RikkaHub, Kelivo, Chatbox, Cherry Studio or Orbit Desktop" src="docs/screenshots/readme/import.png"></a>
</p>

*Real app screens. The chats are examples.*

## Download · Android 8.0 or later

- **Chat and photos:** Install the APK under **Assets** in the [latest release](https://github.com/orcaonmars/Orbit/releases/latest). For photos, pick a model that accepts images.
- **Update apps:** [Obtainium and IzzyOnDroid guidance](docs/GETTING-STARTED.md#obtainium).
- **Photo links and Fleet:** [Build from `main`](docs/BUILDING.md#build) and install `app-debug.apk`. For Fleet, [pair your PC](docs/DESKTOP-PREVIEW.md#pair-a-pc) over your local network or Tailscale.

[Documentation](docs/README.md) · [Feature guide](docs/FEATURES.md) · [Contribute](CONTRIBUTING.md) · [Security](SECURITY.md)

