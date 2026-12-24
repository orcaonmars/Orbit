<p align="center">
  <picture><source media="(prefers-color-scheme: dark)" srcset="docs/brand/logo-on-dark.svg"><img width="220" alt="Orbit" src="docs/brand/logo-on-light.svg"></picture>
</p>

<p align="center"><b>开源的 Android 聊天应用，可以使用任何模型，包括你电脑上的模型。</b></p>

<p align="center">
  <a href="https://github.com/orcaonmars/Orbit/releases/latest">下载</a> · <a href="docs/INSTALL.md">安装指南（英文）</a> · <a href="docs/README.md">使用文档（英文）</a> · <a href="https://github.com/orcaonmars/orbit-desktop/blob/main/README.zh-CN.md">Orbit Desktop</a> · <a href="README.md">English</a>
</p>

<p align="center">
  <a href="https://github.com/orcaonmars/Orbit/releases/latest"><img alt="版本" src="https://img.shields.io/github/v/release/orcaonmars/Orbit?style=flat-square&labelColor=111315&color=343A40"></a>
  <a href="https://github.com/orcaonmars/Orbit/releases"><img alt="总下载量" src="https://img.shields.io/github/downloads/orcaonmars/Orbit/total?style=flat-square&labelColor=111315&color=343A40"></a>
  <a href="LICENSE"><img alt="许可证" src="https://img.shields.io/github/license/orcaonmars/Orbit?style=flat-square&labelColor=111315&color=343A40"></a>
</p>

<p align="center">
  <a href="docs/screenshots/readme/hero-1-answer.png"><img width="24%" alt="夜景拍摄建议：镜头、快门、ISO 和对焦，这是两个版本中的第二个" src="docs/screenshots/readme/hero-1-answer.png"></a>
  <a href="docs/screenshots/readme/hero-2-photos.png"><img width="24%" alt="一条消息中的 200 张照片：票价最低的三张，每张都链接到对应的照片" src="docs/screenshots/readme/hero-2-photos.png"></a>
  <a href="docs/screenshots/readme/hero-3-compare.png"><img width="24%" alt="两个模型为山脊摄影系列拟的标题：Ridge After Dark 和 Stars Over Stone" src="docs/screenshots/readme/hero-3-compare.png"></a>
  <a href="docs/screenshots/readme/hero-4-models.png"><img width="24%" alt="选择服务商：Google Gemini、Anthropic、OpenAI、OpenRouter、Groq 和 Mistral" src="docs/screenshots/readme/hero-4-models.png"></a>
</p>

Orbit 是一款聊天应用，模型由你选择。你可以使用自己的 API 密钥、免费的 Gemini 密钥，或电脑上运行的模型。没有 Orbit 账号，也没有遥测：对话保存在手机上，只会发送给你设置或选择使用的服务。

## 下载

Orbit 需要 Android 8.0 或更高版本。在手机上打开[最新版本](https://github.com/orcaonmars/Orbit/releases/latest)，下载 **Assets** 下的 `.apk` 文件并打开。如果 Android 询问，请允许浏览器安装应用。想收到更新提醒，可以改用 [Obtainium（英文）](docs/INSTALL.md#with-obtainium)添加 Orbit。两种方式得到的是同一个文件，以后更换方式也不会丢失对话。如果 Android 阻止安装，[安装指南（英文）](docs/INSTALL.md)说明了原因和处理方法。

**校验下载的文件。** 使用 [GitHub CLI](https://cli.github.com) 运行 `gh attestation verify <file> -R orcaonmars/Orbit`，确认文件由本仓库构建。你也可以将文件的 SHA-256 与发布说明核对，并[查看签名者（英文）](SECURITY.md#verify-a-download)。

## 可以做什么

- **一条消息读取 200 张截图。** Orbit 会先询问，再分批读取，并指出用到了哪几张照片。点按回答中的 **photo 37**，就能打开那张照片核对。
- **比较回答。** 在同一个对话里询问最多四个模型，不用重新输入问题。
- **把收据整理成表格。** 对照照片核对表格，再保存为 CSV，用电子表格打开。
- **遥控电脑。** 通过自己的网络[配对 Orbit Desktop（英文）](docs/DESKTOP-PREVIEW.md#pair-a-pc)，然后发起 Fleet 任务、回答问题、批准计划，并查看完成的工作。
- **绘制公式和图表。** LaTeX 公式和 Mermaid 图表会显示为图片，在手机上绘制，不需要联网。
- **带上已有的对话。** 可从 ChatGPT、RikkaHub、Kelivo、Chatbox、Cherry Studio 或 Orbit Desktop 导入，也可以把对话文字备份成一个文件。

<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/brand/photo-fares.png"><img width="100%" src="docs/brand/photo-fares.gif" alt="Orbit 先征得同意，再分五批读取 200 张截图。最便宜的三张票分别去往里昂（17 欧元）、尼斯（21 欧元）和巴黎（26 欧元）。点按 photo 37 查看里昂车票的截图。"></picture>

*画面来自真实应用，票价为虚构，回复为模拟，省略了部分等待时间。* [查看静态图](docs/brand/photo-fares.png)

## 免费开始

Orbit 本身免费，设置之前可以先看一个虚构的示例。可以[获取 Google Gemini 密钥](https://aistudio.google.com/apikey)（无需银行卡），选择 OpenRouter 上的免费模型，或连接[电脑上的 LM Studio 或 Ollama（英文）](docs/OLLAMA.md)。也支持 OpenAI、Anthropic、Groq、Mistral、DeepSeek、xAI 和[你自己的服务器（英文）](docs/PROVIDERS.md)，托管服务可能会按请求收费。

## 截图

<p align="center">
  <a href="docs/screenshots/readme/receipts.png"><img width="24%" alt="三张收据整理成的表格和总额，每行都链接到对应的照片" src="docs/screenshots/readme/receipts.png"></a>
  <a href="docs/screenshots/readme/import.png"><img width="24%" alt="设置中的导入对话，可从 ChatGPT、RikkaHub、Kelivo、Chatbox、Cherry Studio 或 Orbit Desktop 导入" src="docs/screenshots/readme/import.png"></a>
  <a href="docs/screenshots/readme/fleet-remote.png"><img width="24%" alt="已配对电脑上完成的 Fleet 运行：两项任务，2.00 美元用了 0.31 美元，可查看改动" src="docs/screenshots/readme/fleet-remote.png"></a>
  <a href="docs/screenshots/readme/light.png"><img width="24%" alt="浅色主题：比较两个手机套餐的回答" src="docs/screenshots/readme/light.png"></a>
</p>

*对话内容均为示例。*

## 帮助与贡献

可以先看[使用文档（英文）](docs/README.md)、[常见问题（英文）](docs/FAQ.md)或[故障排查（英文）](docs/TROUBLESHOOTING.md)。如果仍有问题，请[报告错误](https://github.com/orcaonmars/Orbit/issues/new/choose)，不要附上密钥、配对码或私人消息。安全问题请按[安全说明（英文）](SECURITY.md)私下报告。想参与开发，请阅读[贡献指南（英文）](CONTRIBUTING.md)，再选一个[适合入门的问题（英文）](docs/GOOD-FIRST-ISSUES.md)。测试在电脑上运行，不需要手机、模型账号或密钥。

## 许可证

Orbit 采用 [MIT 许可证](LICENSE)发布。Orbit 由 [Orcaonmars](https://github.com/orcaonmars) 制作。
