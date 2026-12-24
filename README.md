<p align="center">
  <picture><source media="(prefers-color-scheme: dark)" srcset="docs/brand/logo-on-dark.svg"><img width="220" alt="Orbit" src="docs/brand/logo-on-light.svg"></picture>
</p>

<p align="center"><b>Open-source Android chat for any model, including one on your PC.</b></p>

<p align="center">
  <a href="https://github.com/orcaonmars/Orbit/releases/latest">Download</a> · <a href="docs/INSTALL.md">Install guide</a> · <a href="docs/README.md">Documentation</a> · <a href="https://github.com/orcaonmars/orbit-desktop">Orbit Desktop</a> · <a href="README.zh-CN.md">简体中文</a>
</p>

<p align="center">
  <a href="https://github.com/orcaonmars/Orbit/releases/latest"><img alt="Release" src="https://img.shields.io/github/v/release/orcaonmars/Orbit?style=flat-square&labelColor=111315&color=343A40"></a>
  <a href="https://github.com/orcaonmars/Orbit/releases"><img alt="Total downloads" src="https://img.shields.io/github/downloads/orcaonmars/Orbit/total?style=flat-square&labelColor=111315&color=343A40"></a>
  <a href="LICENSE"><img alt="License" src="https://img.shields.io/github/license/orcaonmars/Orbit?style=flat-square&labelColor=111315&color=343A40"></a>
</p>

<p align="center">
  <a href="docs/screenshots/readme/hero-1-answer.png"><img width="24%" alt="A night-photography answer with lens, shutter, ISO and focus settings, the second of two versions" src="docs/screenshots/readme/hero-1-answer.png"></a>
  <a href="docs/screenshots/readme/hero-2-photos.png"><img width="24%" alt="200 photos in one message: the three lowest fares, each with a link to its photo" src="docs/screenshots/readme/hero-2-photos.png"></a>
  <a href="docs/screenshots/readme/hero-3-compare.png"><img width="24%" alt="Two models title a ridge photo series: Ridge After Dark and Stars Over Stone" src="docs/screenshots/readme/hero-3-compare.png"></a>
  <a href="docs/screenshots/readme/hero-4-models.png"><img width="24%" alt="Choose a provider: Google Gemini, Anthropic, OpenAI, OpenRouter, Groq and Mistral" src="docs/screenshots/readme/hero-4-models.png"></a>
</p>

Orbit is a chat app for the AI models you choose. Use your own API key, a free Gemini key, or a model running on your PC. There is no Orbit account and no telemetry: chats are saved on your phone, and go only to the services you set up or choose to use.

## Download

Orbit needs Android 8.0 or later. On your phone, open the [latest release](https://github.com/orcaonmars/Orbit/releases/latest), download the `.apk` file under **Assets** and open it. If Android asks, allow your browser to install apps. To hear about updates, add Orbit to [Obtainium](docs/INSTALL.md#with-obtainium) instead. Both give you the same file, so you can change your mind later without losing your chats. If Android stops the install, the [install guide](docs/INSTALL.md) explains why and what to do.

**Verify your download.** With the [GitHub CLI](https://cli.github.com), run `gh attestation verify <file> -R orcaonmars/Orbit` to see that this repository built the file. You can also compare its SHA-256 with the release notes and [check who signed it](SECURITY.md#verify-a-download).

## What it does

- **Reads 200 screenshots in one message.** Orbit asks first, reads them in parts and names the photos it used. Tap **photo 37** in the answer to open that exact photo and check it.
- **Compares answers.** Ask up to four models in the same chat, without typing your question again.
- **Turns receipts into a table.** Check the table against your photos, then save it as CSV for a spreadsheet.
- **Steers your PC.** [Pair Orbit Desktop](docs/DESKTOP-PREVIEW.md#pair-a-pc) over your own network, then start Fleet tasks, answer their questions, approve plans and review finished work.
- **Draws formulas and diagrams.** LaTeX math and Mermaid diagrams appear as pictures, drawn on the phone without internet.
- **Brings your chats along.** Import them from ChatGPT, RikkaHub, Kelivo, Chatbox, Cherry Studio or Orbit Desktop, and back up the text of your chats as one file.

<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/brand/photo-fares.png"><img width="100%" src="docs/brand/photo-fares.gif" alt="Orbit reads 200 train fares in five parts, after asking first. The three cheapest are Lyon (€17), Nice (€21) and Paris (€26). Tapping photo 37 opens the Lyon fare."></picture>

*The real app with fictional fares and a simulated reply. Waits are shortened.* [Still image](docs/brand/photo-fares.png)

## Start free

Orbit is free, and you can look at a made-up example before you set anything up. Get a [Google Gemini key](https://aistudio.google.com/apikey) without a card, choose a free model on OpenRouter, or connect [LM Studio or Ollama on your PC](docs/OLLAMA.md). OpenAI, Anthropic, Groq, Mistral, DeepSeek, xAI and [your own server](docs/PROVIDERS.md) work too, and hosted services may charge for each request.

## Screenshots

<p align="center">
  <a href="docs/screenshots/readme/receipts.png"><img width="24%" alt="Three receipts in a table with a total, each row linked to its photo" src="docs/screenshots/readme/receipts.png"></a>
  <a href="docs/screenshots/readme/import.png"><img width="24%" alt="Settings with Import chats, from ChatGPT, RikkaHub, Kelivo, Chatbox, Cherry Studio or Orbit Desktop" src="docs/screenshots/readme/import.png"></a>
  <a href="docs/screenshots/readme/fleet-remote.png"><img width="24%" alt="A finished Fleet lead run on a paired PC: two tasks, US$0.31 of US$2.00 used, and Review changes" src="docs/screenshots/readme/fleet-remote.png"></a>
  <a href="docs/screenshots/readme/light.png"><img width="24%" alt="The light theme: an answer that compares two phone plans" src="docs/screenshots/readme/light.png"></a>
</p>

*The chats are examples.*

## Help and contributing

Start with the [documentation](docs/README.md), the [FAQ](docs/FAQ.md) or [troubleshooting](docs/TROUBLESHOOTING.md). If something still goes wrong, [report a bug](https://github.com/orcaonmars/Orbit/issues/new/choose) without keys, pairing codes or private messages. Report a security problem privately, as described in [Security](SECURITY.md). To work on Orbit, read [Contributing](CONTRIBUTING.md) and pick a [good first issue](docs/GOOD-FIRST-ISSUES.md). The tests run on your computer and need no phone, model account or key.

## License

Orbit is released under the [MIT License](LICENSE). Orbit is made by [Orcaonmars](https://github.com/orcaonmars).
