# What Orbit does

Large batches are not unlimited: file sizes, memory, model support, context and provider limits still apply. Hosted requests may cost money. Screenshots below are real app UI with fictional content, not a live provider benchmark.

| Standout | Use it | Evidence |
| --- | --- | --- |
| Hundreds of screenshots | Attach a batch to a vision model and inspect its numbered sources. | [Photo demo and disclosure](../README.md) |
| Phone steering | Start, watch, answer and stop a reachable paired PC task; review edits on the PC. | [Pairing walkthrough](DESKTOP-PREVIEW.md), [illustrative desktop Fleet UI](https://github.com/orcaonmars/orbit-desktop/blob/main/docs/screenshots/showcase/fleet.png) |
| Screenshot results | Choose receipts, a chat timeline or notes; review before saving CSV or text. | Offered after a photo batch finishes |
| Example reply | See a made-up reply and open its photos before adding a key; nothing is sent. | **See an example** on the first screen, before setup |
| A tidy model list | Hide models you rarely use from the picker. They stay saved and searchable. | [Choose which models show](PROVIDERS.md#choose-which-models-show) |
| Downloads you can check | Confirm who signed an APK and that this repository built it. | [Verify a download](../SECURITY.md#verify-a-download) |
| Builds you can check | Build the release APK yourself and compare it with your own second build or a later release. | [Reproducible release builds](BUILDING.md#reproducible-release-builds) |
| Compare answers | Ask up to four models in the same conversation. | [Comparison screen](screenshots/readme/hero-3-compare.png) |
| Formulas and diagrams | Read LaTeX math, Mermaid diagrams and Vega-Lite charts as pictures, drawn on the phone with no network. Tap a diagram or chart to see it full screen and zoom. Copy keeps the source. | Screen tests, and `:app:diagramDeviceTest` in [device tests](BUILDING.md#device-tests) |
| Documents | Ask for a PDF and Orbit makes one on the phone, with formulas, diagrams, charts, coloured code and tables. **Save as Word** makes a Word file whose formulas you can edit. Ask for a presentation or a spreadsheet and Orbit makes a PowerPoint or Excel file, with charts and working formulas you can edit. | `:app:pdfExportDeviceTest` in [device tests](BUILDING.md#device-tests) |
| Share into Orbit | Share PDF, Word, JSON and text files, photos or words from another app, or select text anywhere and tap **Ask Orbit**. They go into the message box for you to check. | `SharedFilesTest` and `ShareIntentParserTest` |
| Interactive visuals | Tap **Show visual** to run a small model or simulation inside a reply, offline and closed off from the app. | `:app:visualDeviceTest` in [device tests](BUILDING.md#device-tests) |
| Profiles | Keep work and private use apart: each profile has its own keys, chats, settings and paired PC. Add one in **Settings, Profiles**, then switch from the bottom of the chat list. | `ProfilesTest` checks that keys and chats never mix |
| Tools (MCP) | Let a model use a remote tool server you trust. Add one in **Settings, Tools**. Orbit shows the tool and everything it would send, and asks first; you can set **Always allow** or **Deny** for each tool. Comparisons and web search offer no tools. | `ToolLoopTest` and `ToolChatFlowTest` run chats against a local tool server |
| Pictures | With your own OpenAI or Google key, choose **Make a picture** in the attach menu. Orbit shows about what it costs before anything is sent. The picture is labelled as an illustration and kept on the phone, and chat models never see it. | `PictureMakerTest` answers with replies in the documented formats; `PictureFlowTest` checks that nothing goes out before the price is accepted |
| Live voice | With your own OpenAI key, choose **Voice chat**, then **Live with OpenAI**, to talk with a speech model back and forth. Orbit shows the price a minute first and the cost so far while you talk. What was said joins the chat as text. | `LiveSessionTest` runs whole conversations with a stand-in provider and sound; `LiveLineTest` uses the real connection against a local server |
| Scheduled prompts | **Settings > Scheduled prompts** sends a message on the days and at the time you choose, and saves the answer as a new chat | `ScheduledPromptsTest` uses a fake clock for clock changes, late runs, travel and interrupted requests |
| Provider codes | **Scan a provider code** fills in a provider from a QR code, and **Show as QR code** makes one without your key | `ProviderCodeTest` covers unsafe addresses and keys; `ProviderCodeScreenTest` reads the drawn code back |
| Usage | **Settings > Usage** adds up what your saved chats cost, by model and by chat, for 7 days, 30 days or all time | `UsageTest` checks that the totals equal what each chat shows |
| Chat sync | Continue a chat on your phone or PC. Turn it on in both apps and choose the chats. Only their messages travel, straight between the two while Orbit is open. | `ChatSyncTest` runs both sides over the encrypted link; the tests of both apps read the same example |
| Spoken names | Use a screen reader: icon buttons, switches and text fields say what they are for. | Checked by the screen tests; try TalkBack on your own phone |

Fleet planning and Snip to Ask run in Orbit Desktop on Windows, not directly on Android.
