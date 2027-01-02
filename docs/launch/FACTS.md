# Pagoda for Android

| [1.2.0](../../app/build.gradle.kts) | [2026-12-25](https://github.com/orcaonmars/Orbit/actions/runs/51810021208) |
| --- | --- |
| Android | 8.0+ (API 26+) |
| Target | API 36 |
| Languages | en, zh-CN |
| [JVM tests](https://github.com/orcaonmars/Orbit/actions/runs/51810021208/job/160172614939) | 4,941 passed / 2 skipped / 0 failed |
| [1.2.0 unsigned test APK](https://github.com/orcaonmars/Orbit/actions/runs/51810021208/job/160172615203) | 7,290,868 bytes |
| [1.1.0 release APK](https://github.com/orcaonmars/Orbit/releases/tag/v1.1.0) | 2,599,884 bytes |

## [Providers](../PROVIDERS.md)

| Route | Providers |
| --- | --- |
| [8 hosted](../PROVIDERS.md#online-providers) | OpenAI, Anthropic, Google Gemini, OpenRouter, Groq, Mistral, DeepSeek, xAI |
| [2 local](../PROVIDERS.md#your-own-server) | LM Studio, Ollama |
| [3 custom](../PROVIDERS.md#your-own-server) | Self-hosted relay, OpenAI-compatible, Anthropic-compatible |

## [Verify a download](../../SECURITY.md#verify-a-download)

| Check | Command |
| --- | --- |
| SHA-256, PowerShell | `Get-FileHash <file>` |
| SHA-256, Linux | `sha256sum <file>` |
| Certificate | `apksigner verify --print-certs <file>` |
| Attestation, 1.2.0+ | `gh attestation verify <file> -R orcaonmars/Orbit` |

[GitHub](https://github.com/orcaonmars/Orbit/releases) · [Install](../INSTALL.md) · [Obtainium](../INSTALL.md#with-obtainium) · [FAQ](../FAQ.md) · [Desktop](https://github.com/orcaonmars/orbit-desktop/blob/main/docs/launch/FACTS.md)
