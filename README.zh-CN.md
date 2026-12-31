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

Orbit 是一款聊天应用，模型由你选择。你可以使用自己的 API 密钥、免费的 Gemini 密钥，或电脑上运行的模型。没有 Orbit 账号，也没有遥测：对话保存在手机上，只会发送给你选择的服务。

## 下载

在 Android 8.0 或更高版本的手机上打开[最新版本](https://github.com/orcaonmars/Orbit/releases/latest)，下载并打开 `.apk` 文件。想收到更新提醒，可以改用 [Obtainium（英文）](docs/INSTALL.md#with-obtainium)添加 Orbit。如果 Android 阻止安装，请看[安装指南（英文）](docs/INSTALL.md)。

想确认文件由本仓库构建，可以用 [GitHub CLI](https://cli.github.com) 运行 `gh attestation verify <file> -R orcaonmars/Orbit`。[其他校验方法（英文）](SECURITY.md#verify-a-download)

## 可以做什么

- **一条消息读取 200 张截图。** 点按回答中的 **photo 37**，就能打开那张照片核对。
- **比较回答。** 在同一个对话里询问最多四个模型。
- **把收据整理成表格。** 对照照片核对，再保存为 CSV。
- **遥控电脑。** [配对 Orbit Desktop（英文）](docs/DESKTOP-PREVIEW.md#pair-a-pc)，发起 Fleet 任务、批准计划，并查看完成的工作。
- **绘制公式和图表**，在手机上完成，不需要联网。
- **带上已有的对话**，可从 ChatGPT、RikkaHub、Kelivo、Chatbox、Cherry Studio 或 Orbit Desktop 导入。

<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/brand/photo-fares.png"><img width="100%" src="docs/brand/photo-fares.gif" alt="Orbit 先征得同意，再分五批读取 200 张截图。最便宜的三张票分别去往里昂（17 欧元）、尼斯（21 欧元）和巴黎（26 欧元）。点按 photo 37 查看里昂车票的截图。"></picture>

*画面来自真实应用，票价为虚构，回复为模拟，省略了部分等待时间。*

## 免费开始

不用设置，就可以先看一个虚构的示例。然后[获取 Google Gemini 密钥](https://aistudio.google.com/apikey)（无需银行卡），选择 OpenRouter 上的免费模型，或连接[电脑上的 LM Studio 或 Ollama（英文）](docs/OLLAMA.md)。也支持[许多其他服务商（英文）](docs/PROVIDERS.md)和你自己的服务器。托管服务可能会按请求收费。

## 截图

<p align="center">
  <a href="docs/screenshots/readme/receipts.png"><img width="24%" alt="三张收据整理成的表格和总额，每行都链接到对应的照片" src="docs/screenshots/readme/receipts.png"></a>
  <a href="docs/screenshots/readme/import.png"><img width="24%" alt="设置中的导入对话，可从 ChatGPT、RikkaHub、Kelivo、Chatbox、Cherry Studio 或 Orbit Desktop 导入" src="docs/screenshots/readme/import.png"></a>
  <a href="docs/screenshots/readme/fleet-remote.png"><img width="24%" alt="已配对电脑上完成的 Fleet 运行：两项任务，2.00 美元用了 0.31 美元，可查看改动" src="docs/screenshots/readme/fleet-remote.png"></a>
  <a href="docs/screenshots/readme/light.png"><img width="24%" alt="浅色主题：比较两个手机套餐的回答" src="docs/screenshots/readme/light.png"></a>
</p>

*对话内容均为示例。*

## 帮助与贡献

可以先看[使用文档（英文）](docs/README.md)、[常见问题（英文）](docs/FAQ.md)或[故障排查（英文）](docs/TROUBLESHOOTING.md)。[报告错误](https://github.com/orcaonmars/Orbit/issues/new/choose)时不要附上密钥或私人消息，安全问题请[私下报告（英文）](SECURITY.md)。想参与开发，请阅读[贡献指南（英文）](CONTRIBUTING.md)，再选一个[适合入门的问题（英文）](docs/GOOD-FIRST-ISSUES.md)。

## 许可证

[AGPL-3.0](LICENSE)，并附加许可，允许包含 Google 的设备端 AI 库（ML Kit、Gemini Nano），这些库不是开源软件。由 [Orcaonmars](https://github.com/orcaonmars) 制作。
