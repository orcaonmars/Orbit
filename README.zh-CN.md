[English](README.md) · [简体中文](README.zh-CN.md)

![Android 版 Orbit。多个模型，一个对话。](docs/brand/orbit-banner.jpg)

[![CI](https://github.com/orcaonmars/Orbit/actions/workflows/android.yml/badge.svg)](https://github.com/orcaonmars/Orbit/actions/workflows/android.yml) [![License](https://img.shields.io/github/license/orcaonmars/Orbit)](LICENSE) [![Release](https://img.shields.io/github/v/release/orcaonmars/Orbit)](https://github.com/orcaonmars/Orbit/releases/latest)

**[下载](https://github.com/orcaonmars/Orbit/releases/latest)** · [连接指南（英文）](docs/PROVIDERS.md) · [常见问题（英文）](docs/FAQ.md)

**一条消息发 200 张截图。** 问 Orbit 哪三张火车票最便宜。它会[分批读图](docs/ENGINEERING.md#streaming-keep-what-arrived)，并在答案里标明出处：去里昂，17 欧元，见第 37 张。

**支持连接：** OpenAI、Anthropic、Google Gemini、OpenRouter、Groq、Mistral、DeepSeek、xAI、LM Studio、Ollama、自建中转，以及 OpenAI/Anthropic 兼容服务。[连接指南（英文）](docs/PROVIDERS.md)。

**离线使用：** 下载好模型后，LM Studio 或 Ollama 在电脑上运行，通过 USB 或局域网与手机连接；关闭网页搜索和在线中转后，本地聊天不需要互联网。

<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/brand/photo-fares.png"><img width="100%" src="docs/brand/photo-fares.gif" alt="Orbit 分五批读取 200 张截图。最便宜的三张票分别去往里昂（17 欧元）、尼斯（21 欧元）和巴黎（26 欧元）。点按 photo 37 查看里昂车票的截图。"></picture>

*这段 10 秒演示使用虚构票价，选图过程和回复均为模拟，省略了部分等待时间。* [查看静态图](docs/brand/photo-fares.png)

## 为什么选 Orbit

- 只问一次，就能在同一个对话里比较最多四个模型的回答。
- **当前源码版：** 截图整理： 审核后可把收据保存为 CSV，把聊天截图整理成时间线，或把笔记保存为文字。[功能说明（英文）](docs/FEATURES.md)。
- **当前源码版：** 用手机操控 [Orbit Desktop](https://github.com/orcaonmars/orbit-desktop)，启动 Fleet 任务、回答任务中的问题或随时叫停。

<p align="center">
  <a href="docs/screenshots/showcase/compare.png"><img width="32%" alt="对比两个模型为优胜美地摄影集拟的书名" src="docs/screenshots/showcase/compare.png"></a>
  <a href="docs/screenshots/showcase/drawer.png"><img width="32%" alt="侧边栏中的项目、三条最近对话和搜索框" src="docs/screenshots/showcase/drawer.png"></a>
  <a href="docs/screenshots/showcase/settings.png"><img width="32%" alt="外观、记忆和模型连接设置" src="docs/screenshots/showcase/settings.png"></a>
</p>

## 安装（Android 8.0 及以上）

- 通过 Obtainium 管理更新，或查看 IzzyOnDroid 上架状态：[安装指南（英文）](docs/GETTING-STARTED.md#obtainium)。

- **聊天和读图：** 在[最新版](https://github.com/orcaonmars/Orbit/releases/latest)的 **Assets** 下找到并安装 APK。发照片时，选择支持图片的模型。
- **照片链接和 Fleet：** [从 `main` 分支构建](docs/BUILDING.md#build)并安装 `app-debug.apk`。使用 Fleet 前，请通过局域网或 Tailscale [配对电脑](docs/DESKTOP-PREVIEW.md#pair-a-pc)。

[使用文档（英文）](docs/README.md) · [功能说明（英文）](docs/FEATURES.md) · [参与贡献](CONTRIBUTING.md) · [安全说明](SECURITY.md)

[![Star history](https://api.star-history.com/svg?repos=orcaonmars/Orbit&type=Date)](https://star-history.com/#orcaonmars/Orbit&Date)
