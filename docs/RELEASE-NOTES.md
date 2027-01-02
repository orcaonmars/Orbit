# Release notes

The **Publish release** workflow puts the part for its version into the release, English first, then Simplified Chinese.
Write 3 to 8 bullets for each version, under **Added** and **Fixed**, with the same bullets in both languages. Say what someone
can do now, not how it was built. CI checks the version in `app/build.gradle.kts`.

Put the most important bullets first: stores show only the first 500 characters. After a change, run `python .github/scripts/store_text.py`.

## 1.2.0

### Added

- Orbit is now called Pagoda, and you can use it in Simplified Chinese. Your chats, keys and settings stay as they were.
- Use Pagoda Desktop from your phone: start a Fleet task, answer its questions, approve a plan and review finished work.
- See formulas and diagrams drawn in a reply. They are drawn on the phone and need no internet.
- Turn a batch of receipt photos into a table, check it, and save it as CSV.
- Bring your chats over from ChatGPT or Pagoda Desktop.

### Fixed

- A chat is no longer sent a second time after a server error.
- A photo batch keeps its finished parts if Pagoda closes or one photo is damaged.
- An unsent edit is still there when you leave the chat or close Pagoda.

## 1.2.0 简体中文

### 新增

- Orbit 现在叫 Pagoda，并支持简体中文界面。你的对话、密钥和设置都原样保留。
- 在手机上使用 Pagoda Desktop：发起 Fleet 任务、回答它的问题、批准计划，并查看完成的工作。
- 回复中的公式和图表会直接画出来。绘制在手机上完成，不需要联网。
- 把一批收据照片整理成表格，核对后保存为 CSV。
- 从 ChatGPT 或 Pagoda Desktop 导入对话。

### 修复

- 服务器出错后，不再重复发送同一段对话。
- Pagoda 中途关闭或某张照片损坏时，已读完的部分会保留。
- 离开对话或关闭 Pagoda 后，未发送的修改仍然保留。
