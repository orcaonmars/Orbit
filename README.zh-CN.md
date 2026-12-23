[English](README.md) · [简体中文](README.zh-CN.md)

![Android 版 Orbit。多个模型，一个对话。](docs/brand/orbit-banner.jpg)

[![CI](https://github.com/orcaonmars/Orbit/actions/workflows/android.yml/badge.svg)](https://github.com/orcaonmars/Orbit/actions/workflows/android.yml) [![License](https://img.shields.io/github/license/orcaonmars/Orbit)](LICENSE) [![Release](https://img.shields.io/github/v/release/orcaonmars/Orbit)](https://github.com/orcaonmars/Orbit/releases/latest)

**Orbit 是一款开源的 Android AI 聊天应用。** 使用你自己的密钥或电脑上的模型，一条消息可以发送数百张照片。

**[下载 APK](https://github.com/orcaonmars/Orbit/releases/latest)** · [安装指南（英文）](docs/INSTALL.md) · [桌面版](https://github.com/orcaonmars/orbit-desktop/blob/main/README.zh-CN.md) · 作者：[orcaonmars](https://github.com/orcaonmars)

<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/brand/photo-fares.png"><img width="100%" src="docs/brand/photo-fares.gif" alt="Orbit 先征得同意，再分五批读取 200 张截图。最便宜的三张票分别去往里昂（17 欧元）、尼斯（21 欧元）和巴黎（26 欧元）。点按 photo 37 查看里昂车票的截图。"></picture>

*这段 10 秒演示是真实的应用界面，票价为虚构，回复为模拟，省略了部分等待时间。* [查看静态图](docs/brand/photo-fares.png)

<p align="center">
  <a href="docs/screenshots/showcase/start.png"><img width="24%" alt="空白对话：添加一叠截图，或继续最近的三个对话之一" src="docs/screenshots/showcase/start.png"></a>
  <a href="docs/screenshots/showcase/chat.png"><img width="24%" alt="夜景拍摄建议：镜头、快门、ISO 和对焦，这是两个版本中的第二个" src="docs/screenshots/showcase/chat.png"></a>
  <a href="docs/screenshots/showcase/compare.png"><img width="24%" alt="两个模型为山脊摄影系列拟的标题：Ridge After Dark 和 Stars Over Stone" src="docs/screenshots/showcase/compare.png"></a>
  <a href="docs/screenshots/showcase/import.png"><img width="24%" alt="导入从 Orbit Desktop 粘贴的分享码对话" src="docs/screenshots/showcase/import.png"></a>
</p>

## 可以做什么

- **一条消息发送 200 张截图。** Orbit 会先询问，再分批读取，并指出是哪几张照片。点一下 **photo 37** 就能核对。
- **比较最多四个回答。** 在同一个对话里进行，不用重新输入问题。
- **把收据整理成表格。** 核对后保存为 CSV。
- **用手机遥控 [Orbit Desktop](https://github.com/orcaonmars/orbit-desktop/blob/main/README.zh-CN.md)。** [配对电脑（英文）](docs/DESKTOP-PREVIEW.md#pair-a-pc)后，可以发起 Fleet 任务、回答问题和批准计划。
- **搬来已有的对话。** 可从 ChatGPT 或 Orbit Desktop 导入。

## 免费开始

Orbit 本身免费。可以[获取 Google Gemini 密钥](https://aistudio.google.com/apikey)（无需银行卡），选择 OpenRouter 上的免费模型，或使用[电脑上的 LM Studio 或 Ollama（英文）](docs/OLLAMA.md)。也支持 OpenAI、Anthropic、Groq、Mistral、DeepSeek、xAI 和[你自己的服务器（英文）](docs/PROVIDERS.md)。

## 默认保护隐私

没有 Orbit 账号，也没有遥测。对话保存在手机上，只会发送给你设置或选择使用的服务。[哪些内容会离开手机（英文）](docs/FAQ.md)

## 校验下载的文件

运行 `gh attestation verify <file> -R orcaonmars/Orbit`，确认文件由本仓库构建，并[查看签名者（英文）](SECURITY.md#verify-a-download)。

[使用文档（英文）](docs/README.md) · [功能说明（英文）](docs/FEATURES.md) · [常见问题（英文）](docs/FAQ.md) · [参与贡献](CONTRIBUTING.md) · [安全说明](SECURITY.md) · [许可证](LICENSE)
