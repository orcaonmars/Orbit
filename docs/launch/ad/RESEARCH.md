# Orbit launch research
12 December 2026 · Android · Internal working paper

## Editorial update

The final [Field Notes trailer](TRANSCRIPT.md) follows a Yosemite book project. It demonstrates model choice, web citations, images, comparison and projects. The original study below proposed the eclipse as the main story. That demonstration now lives in the [standalone exercise](../../ECLIPSE.md). The new piano recording and image credits are in the [production notes](film/README.md#credits).

## Initial recommendation

**Lead with a task that is easy to repeat.** In a roll of 200 eclipse images, ask which one caught totality. Give people the same demo before they connect a service. Use a single Android download action in the trailer. The project page can invite developers to check the batching code, try the sample set and star the project if it is useful.

The comparison changed three decisions. Keep setup requirements next to the download. Demonstrate what a large photo set looks like in the chat. And give the developer audience something to verify, including where service limits turn a send into extra paid requests.

## How rare is 100,000?

[This public GitHub search](https://github.com/search?q=llm+chat+android+language%3AKotlin+fork%3Afalse&type=repositories) returned **272 distinct repositories**. All three pages were collected through the [repository search API](https://api.github.com/search/repositories?q=llm+chat+android+language%3AKotlin+fork%3Afalse&per_page=100). The attached [data](REPOSITORIES.csv) records every match, its age and its star count. The filters cover non-fork Kotlin repositories whose indexed metadata matches all three terms. The results include libraries and prototypes, miss some clients with different keywords or languages and can change with the search index. The case studies below add deliberate comparisons outside that search.

| Minimum project age | Projects | Zero stars | 10+ | 100+ | 1,000+ | 10,000+ |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| All | 272 | 139 | 31 | 12 | 3 | 1 |
| 90 days | 153 | 62 | 25 | 10 | 2 | 1 |
| 180 days | 89 | 29 | 18 | 8 | 2 | 1 |
| 365 days | 34 | 8 | 11 | 7 | 2 | 1 |

Zero stars were much more common among new projects. No result in this search reached 100,000. The three archived projects were [Parchment](https://github.com/baros4294/parchment), [Conversa](https://github.com/Maheswara660/Conversa) and [etllm-demo](https://github.com/john-rocky/etllm-demo). Archiving confirms the repositories are read-only. It does not establish the maintainers' reasons or whether they continued elsewhere.

## What gets in the way

- **Before installation.** eChat asks visitors to build from source. Aetheris offers an alpha with five APK choices and a screenshot placeholder. Jnna-Chat puts its APK note near the bottom. These are observable obstacles. Test whether a first-time visitor can identify the correct file in 10 seconds.
- **After installation.** Several small projects list broad provider support but still require a key and configuration before visitors can evaluate the experience. Orbit faces the same issue. An offline sample lets a visitor experience one complete interaction without a bill or permission dialog. It must be labeled as simulated.
- **Discovery and reach.** GPTMobile and RikkaHub illustrate multiple distribution and update paths. ChatterUI is a useful counterexample to the idea that a store is essential. A single GitHub build exceeded 42,000 requests. PocketPal and Edge Gallery each show a million-plus store band at very different star counts.
- **Stars can hide use.** Four of five zero-star cases had APK downloads. TokenFlowApp had 175 across its releases. A long feature list, polished release page or signed APK cannot establish demand on its own.
- **What scales past 100K.** Open WebUI serves operators and everyday users through multiple install paths and extensive localization. The other 100K examples below are runtimes or platforms that plug into many workflows. A native Android client has a narrower audience. A concrete path to developer interest is a reusable large-photo batching example, a reproducible test and an open invitation for compatible service reports.

The evidence shows differences in presentation, distribution and adoption. It cannot isolate the influence of funding, timing, pre-existing audiences or product quality. No maintainer interviews or private traffic data were available.

## Experiments in order

| Window | Test | Decision rule |
| --- | --- | --- |
| Before release | Ask 5 new Android users to find the download, try the local sample and explain what a real send costs. Use fictional data and observe with consent. | If fewer than 4 can complete the sample unaided or explain the difference, revise the entry screen. |
| First 7 days after an authorized launch | Compare a hook showing the 200-image grid against the eclipse result first. Keep placement, audience, offer and length alike. | Review qualified release-page visits per 1,000 views and the first 3 seconds of retention. Do not pick a winner on small counts. |
| Days 7–28 | Compare GitHub release traffic with source visits to the photo example. Publish a compatibility matrix only after real device checks. | Report star growth and APK requests separately. Investigate any point where users stall before changing the ad. |
| After repeatable activation | Evaluate a signed store track, reproducible builds for an alternative distribution channel, and localization of setup and release copy. | Require signing continuity, update tests and owner approval before distribution. Review opt-in feedback on repeat use. |

At five million downloads over two years the average would have to exceed 6,840 per day. At 100,000 stars over two years the average would be 137 per day. These are scale checks, not forecasts. Preserve the no-analytics promise. Use aggregate release counters, store reports where available and opt-in sessions. No analytics SDK is required.

## Music and editorial direction

The [interview with editor Zack Arnold](https://blog.frame.io/2021/06/02/art-of-the-cut-cobra-kai-zack-arnold/) suggests checking that an edit works silent and fitting accents after the story is clear. [Frame.io on musical endings](https://blog.frame.io/2017/11/08/make-music-fit-your-video/) explains why a cue needs a convincing finish. The earlier Totality cut used a [recorded Vivaldi performance](https://commons.wikimedia.org/wiki/File:The_Modena_Chamber_Orchestra_-_Vivaldi%27s_Summer,_RV_315_-_III._Presto.ogg) with its natural final chord and a [recorded camera shutter](https://freesound.org/people/aGreenGuy/sounds/723156/). The violin briefly has the frame to itself around the reveal. The music is one continuous passage with human timing. There is no repeating beat underneath it.

---

# Orbit and 11 Android chat clients

Snapshot taken 12 December 2026, around 21:50–21:52 UTC. The sample contains eight repositories with 0–12 stars, three higher-star comparisons, and Orbit. This is a purposive sample of public projects supporting Android with user-supplied keys and multiple models or compatible servers. AgentChat and Enclave are adjacent cases. Jnna-Chat describes itself as an Agora derivative. None of these repositories had the GitHub archive flag set.

**What stands out.** Five of the eight low-star projects have zero stars. Four of those five have published APK assets. TokenFlowApp alone shows 175 historical GitHub APK downloads despite zero stars. Orbit already has a more direct installation path than several small projects. The release page and the app's first connection are worth testing before adding more feature copy.

**Orbit's starting point.** Its [v1.1.0 release](https://github.com/orcaonmars/Orbit/releases/tag/v1.1.0) appeared at 21:45:45 UTC on the observation date. The new asset's counter still read zero about six minutes later. Its earlier eight alpha releases had 25 APK downloads together. This is too little observation time to judge the release.

## Evidence

Repository names link to live GitHub metadata. Dates show creation and most recent push in UTC. The release column links to the first item returned by the public release list, including prereleases. The next column links to the full release data and gives counts in this order — release entries, attached APK files, summed GitHub APK download counts. A dash means there was no APK counter to read. README links show the observed installation path or product claim.

| Repository | Stars | Created / last push | Archived | First listed release and date | Releases / APK files / APK downloads | What a visitor encounters |
| --- | ---: | --- | --- | --- | ---: | --- |
| [ethanchzhong/eChat](https://api.github.com/repos/ethanchzhong/eChat) | 5 | 2025-12-15 / 2025-12-25 | No | [None](https://github.com/ethanchzhong/eChat/releases) | [0 / 0 / —](https://api.github.com/repos/ethanchzhong/eChat/releases?per_page=100) | [README](https://github.com/ethanchzhong/eChat/blob/main/README.md#L28-L48) Android and iOS, three hosted options. The Android start guide builds a debug version with Gradle. |
| [dynodevv/relay](https://api.github.com/repos/dynodevv/relay) | 3 | 2026-05-03 / 2026-05-16 | No | [v1.0-beta.3](https://github.com/dynodevv/relay/releases/tag/v1.0-beta.3) prerelease · 2026-05-16 | [3 / 3 / 5](https://api.github.com/repos/dynodevv/relay/releases?per_page=100) | [README](https://github.com/dynodevv/relay/blob/main/README.md#L16-L37) Multiple providers, keys and on-device history. The build section links to both Actions artifacts and releases. |
| [rahulmasal/AetherisAI](https://api.github.com/repos/rahulmasal/AetherisAI) | 12 | 2026-04-28 / 2026-05-23 | No | [v1.0.0-alpha.8](https://github.com/rahulmasal/AetherisAI/releases/tag/v1.0.0-alpha.8) prerelease · 2026-04-29 | [4 / 16 / 397](https://api.github.com/repos/rahulmasal/AetherisAI/releases?per_page=100) | [README](https://github.com/rahulmasal/AetherisAI/blob/main/README.md#L21-L45) Switch models mid-chat. The screenshot section contains a placeholder. The alpha offers five APK variants, including universal. |
| [Starsparse-Z/AgentChat](https://api.github.com/repos/Starsparse-Z/AgentChat) | 0 | 2026-08-13 / 2026-08-13 | No | [None](https://github.com/Starsparse-Z/AgentChat/releases) | [0 / 0 / —](https://api.github.com/repos/Starsparse-Z/AgentChat/releases?per_page=100) | [README](https://github.com/Starsparse-Z/AgentChat/blob/main/README.md#L16-L71) Adjacent case, multiple configurable participants and models. The guide explains Gradle builds and key setup. |
| [mekwenby/TokenFlowApp](https://api.github.com/repos/mekwenby/TokenFlowApp) | 0 | 2026-08-18 / 2026-11-30 | No | [v2.6.10](https://github.com/mekwenby/TokenFlowApp/releases/tag/v2.6.10) · 2026-11-30 | [16 / 16 / 175](https://api.github.com/repos/mekwenby/TokenFlowApp/releases?per_page=100) | [README](https://github.com/mekwenby/TokenFlowApp/blob/main/README.md#L9-L53) Custom server URL and key, three protocols, attachments and local history. A signed APK and checksum are linked after the feature and build details. |
| [umvkp/flak](https://api.github.com/repos/umvkp/flak) | 0 | 2026-10-05 / 2026-12-12 | No | [v9.3.19](https://github.com/umvkp/flak/releases/tag/v9.3.19) · 2026-11-28 | [1 / 1 / 17](https://api.github.com/repos/umvkp/flak/releases?per_page=100) | [README](https://github.com/umvkp/flak/blob/main/README.md#L78-L156) Keys in provider settings, cost per reply and projects. The signed APK link follows the source-build instructions. |
| [jiannan614/Jnna-Chat](https://api.github.com/repos/jiannan614/Jnna-Chat) | 0 | 2026-11-19 / 2026-12-12 | No | [v1.6.0](https://github.com/jiannan614/Jnna-Chat/releases/tag/v1.6.0) · 2026-12-12 | [5 / 1 / 6](https://api.github.com/repos/jiannan614/Jnna-Chat/releases?per_page=100) | [README](https://github.com/jiannan614/Jnna-Chat/blob/main/README.md#L5-L41) Cloud-first derivative of Agora. Fifteen provider presets. Published APK path described near the end of a long technical README. [APK note](https://github.com/jiannan614/Jnna-Chat/blob/main/README.md#L265-L266) |
| [shippopotamuslabs/enclave](https://api.github.com/repos/shippopotamuslabs/enclave) | 0 | 2026-10-24 / 2026-12-12 | No | [v0.0.0-drill6](https://github.com/shippopotamuslabs/enclave/releases/tag/v0.0.0-drill6) · 2026-12-11 | [2 / 2 / 2](https://api.github.com/repos/shippopotamuslabs/enclave/releases?per_page=100) | [README](https://github.com/shippopotamuslabs/enclave/blob/main/README.md#L17-L42) Adjacent case, on-device and hosted chat. README instructs a source build for Android 14+ arm64, while Releases also has APKs named as drills. |
| [humammalhas/maskan](https://api.github.com/repos/humammalhas/maskan) | 37 | 2026-05-23 / 2026-10-25 | No | [v2.7.1](https://github.com/humammalhas/maskan/releases/tag/v2.7.1) · 2026-10-25 | [17 / 29 / 1,147](https://api.github.com/repos/humammalhas/maskan/releases?per_page=100) | [README](https://github.com/humammalhas/maskan/blob/main/README.md#L86-L106) Distinct Arabic-first focus, provider check and encrypted storage. Lists F-Droid, signed APK and Obtainium. |
| [Taewan-P/gpt_mobile](https://api.github.com/repos/Taewan-P/gpt_mobile) | 1,290 | 2023-03-06 / 2026-11-18 | No | [v0.9.1](https://github.com/Taewan-P/gpt_mobile/releases/tag/v0.9.1) · 2026-09-28 | [25 / 25 / 25,719](https://api.github.com/repos/Taewan-P/gpt_mobile/releases?per_page=100) | [README](https://github.com/Taewan-P/gpt_mobile/blob/main/README.md#L72-L80) Multi-provider Android chat. README groups F-Droid, Google Play and GitHub badges and explains update channels. |
| [rikkahub/rikkahub](https://api.github.com/repos/rikkahub/rikkahub) | 9,521 | 2025-03-11 / 2026-12-12 | No | [3.4.0](https://github.com/rikkahub/rikkahub/releases/tag/3.4.0) · 2026-12-12 | [191 / 195 / 253,449](https://api.github.com/repos/rikkahub/rikkahub/releases?per_page=100) + [p.2](https://api.github.com/repos/rikkahub/rikkahub/releases?per_page=100&page=2) | [README](https://github.com/rikkahub/rikkahub/blob/master/README.md#L5-L49) Multi-provider Android chat. Website and Google Play paths are near the top. Provider import via QR code is documented. |
| [orcaonmars/Orbit](https://api.github.com/repos/orcaonmars/Orbit) | 0 | 2026-11-23 / 2026-12-12 | No | [v1.1.0](https://github.com/orcaonmars/Orbit/releases/tag/v1.1.0) · 2026-12-12 | [9 / 9 / 25](https://api.github.com/repos/orcaonmars/Orbit/releases?per_page=100) | [README](https://github.com/orcaonmars/Orbit/blob/main/README.md#L1-L39) Photo demo opens the page. APK and Obtainium links are near the top. Browser sideloading permission may be needed. Bring a key or a server. |

## What to test on Orbit

1. Put the outcome in the first two seconds. Compare a hundreds-of-photos demonstration against a one-question, multiple-answers demonstration. Both are more concrete than a blanket promise of model choice. [GPT Mobile](https://github.com/Taewan-P/gpt_mobile#readme) and [RikkaHub](https://github.com/rikkahub/rikkahub#readme) already foreground multiple providers.
2. Keep one download action in the end card. On the destination show the APK filename, Android requirement and existing setup steps, with a clearly labeled alternative for a local server. Place the GitHub star invitation after the demonstration on the project page. A star and an APK download are separate outcomes.
3. Check the path with first-time Android users. Can they identify the correct APK, understand why Android prompts for permission, and reach their first reply? Track video completion, link clicks, APK counter changes and new stars separately where available. Only call a number installs if it actually measures installs.

## Method and limits

Candidate discovery used web search plus GitHub searches for [Android chat with BYOK in Kotlin](https://github.com/search?q=android+%22chat%22+%22BYOK%22+language%3AKotlin+stars%3A%3C15&type=repositories) and [older compatible clients](https://github.com/search?q=android+%22chat%22+%22ollama%22+%22openai%22+language%3AKotlin+stars%3A%3C20+created%3A%3C2026-06-01&type=repositories). Selection favored a readable README and comparable chat flow. No install or app testing was performed. The three higher-star controls are illustrative, without matching by age, language, audience, or distribution.

GitHub REST [repository data](https://docs.github.com/en/rest/repos/repos#get-a-repository) supplied stars, dates and archive status. For [public releases](https://docs.github.com/en/rest/releases/releases#list-releases), I followed pagination and summed `download_count` for all attached files ending in `.apk`, including prerelease, debug and architecture variants. Deleted files and channels such as Google Play, F-Droid and project websites are outside these totals. A count can include repeat requests, updates, or automated downloads. It does not establish a unique user, install, active user or endorsement. Push timestamps can reflect any branch. An unarchived repository may be inactive. Live counters and README content may change.

This sample does not establish that any project failed, that a particular design caused adoption, or that any campaign can guarantee an audience size.
# Orbit launch research | Market benchmarks

**12 December 2026, 21:51–21:53 UTC.** Public evidence for planning.

**Lead with the task.** A camera roll fills the frame, a single question goes out, and the images become something useful. Show the reading progress so viewers can see what Orbit adds. Give developers a reproducible example with a test set and the exact request. Route viewers to the Android download and developers to the source.

## Projects with more than 100,000 stars

Only the first is primarily a chat interface. The other projects reach beyond chat to developers or existing messaging channels. The stars link to each project's GitHub API. Counts are observations at the snapshot above.

| Project and scope | Stars | How a newcomer gets started | Release evidence |
|---|---:|---|---|
| [Open WebUI](https://github.com/open-webui/open-webui) · self-hosted chat | [160,908](https://api.github.com/repos/open-webui/open-webui) | More than 20 README languages, Python, Docker and desktop options. Each command has a destination to open. Separate links cover troubleshooting and updates. | [v0.14.0, 7 Dec](https://github.com/open-webui/open-webui/releases/tag/v0.14.0) opens with a concrete team-sharing example. [Two prior releases](https://api.github.com/repos/open-webui/open-webui/releases?per_page=3) were 25 and 17 Nov. |
| [Ollama](https://github.com/ollama/ollama) · runtime with chat | [189,982](https://api.github.com/repos/ollama/ollama) | Downloads by OS, a working chat example and integrations with other products. | [v0.40.22, 5 Dec](https://github.com/ollama/ollama/releases/tag/v0.40.22) explains why a long conversation resumes faster and documents storage limits. [Previous releases](https://api.github.com/repos/ollama/ollama/releases?per_page=3) were 4 Dec and 28 Nov. |
| [OpenClaw](https://github.com/openclaw/openclaw) · assistant across messaging channels | [396,068](https://api.github.com/repos/openclaw/openclaw) | Users enter through existing chat channels. Onboarding verifies access and prompts a test message. | [v2026.12.10, published 12 Dec UTC](https://github.com/openclaw/openclaw/releases/tag/v2026.12.10) separates reader-friendly notes and a technical changelog. The [release feed](https://api.github.com/repos/openclaw/openclaw/releases?per_page=20) includes prereleases. |
| [Dify](https://github.com/langgenius/dify) · adjacent application builder | [162,916](https://api.github.com/repos/langgenius/dify) | Cloud, private cloud and self-hosted deployments serve a broader developer audience. | [1.21.0, 11 Dec](https://github.com/langgenius/dify/releases/tag/1.21.0) followed [1.20.0, 18 Nov](https://github.com/langgenius/dify/releases/tag/1.20.0). |

Treat 100,000 stars as a stretch goal. Even the broader chat projects [NextChat](https://api.github.com/repos/ChatGPTNextWeb/NextChat) and [LobeHub](https://api.github.com/repos/lobehub/lobehub) showed 88,977 and 86,621 respectively. This selected sample cannot show which tactic caused growth.

## Android distribution evidence

Play figures are public download bands. Each APK figure is the count for one asset. Release dates are UTC in 2026. Exposure windows vary. Blank cells reflect the scope of this research.

| Project | GitHub stars | Play | One APK on GitHub | Distribution and releases |
|---|---:|---:|---:|---|
| [RikkaHub](https://github.com/rikkahub/rikkahub) · native Android, multiple providers | [9,521](https://api.github.com/repos/rikkahub/rikkahub) | [10K+](https://play.google.com/store/apps/details?id=me.rerere.rikkahub) | [7,814 · 3.3.4, 2 Dec](https://api.github.com/repos/rikkahub/rikkahub/releases/tags/3.3.4) | Official site, Play and GitHub. The project warns about forks. [3.4.0](https://github.com/rikkahub/rikkahub/releases/tag/3.4.0) on 12 Dec included Chinese and English notes. |
| [GPTMobile](https://github.com/Taewan-P/gpt_mobile) · native Android, own keys | [1,290](https://api.github.com/repos/Taewan-P/gpt_mobile) | [10K+](https://play.google.com/store/apps/details?id=dev.chungjungsoo.gptmobile) | [3,285 · v0.9.1, 28 Sep](https://api.github.com/repos/Taewan-P/gpt_mobile/releases/tags/v0.9.1) | README demos. [F-Droid](https://f-droid.org/en/packages/dev.chungjungsoo.gptmobile/) lists 0.9.1 on 1 Oct, three days after GitHub. |
| [ChatterUI](https://github.com/Vali-98/ChatterUI) · Android chat | [3,015](https://api.github.com/repos/Vali-98/ChatterUI) | — | [42,465 · 22 Sep](https://api.github.com/repos/Vali-98/ChatterUI/releases/tags/v0.10.0) | README directs users to APK. [v0.10.0](https://github.com/Vali-98/ChatterUI/releases/tag/v0.10.0) combined betas and invited translation help. The attached file is ChatterUI_v0.10.1.apk. Check exact filenames. |
| [PocketPal](https://github.com/a-ghorbani/pocketpal-ai) · on-device chat | [10,352](https://api.github.com/repos/a-ghorbani/pocketpal-ai) | [1M+](https://play.google.com/store/apps/details?id=com.pocketpalai) | [22,112 · v1.25.1, 2 Dec](https://api.github.com/repos/a-ghorbani/pocketpal-ai/releases/tags/v1.25.1) | Mobile stores and APK. Setup walks through model download and chat. The [2 Dec patch](https://github.com/a-ghorbani/pocketpal-ai/releases/tag/v1.25.1) addressed a device regression from the previous day. |
| [Google Edge Gallery](https://github.com/google-ai-edge/gallery) · on-device demos | [25,713](https://api.github.com/repos/google-ai-edge/gallery) | [1M+](https://play.google.com/store/apps/details?id=com.google.ai.edge.gallery) | [12,548 · 1.0.23, 4 Nov](https://api.github.com/repos/google-ai-edge/gallery/releases/tags/1.0.23) | Play, App Store and GitHub. This figure covers only the general APK. [1.0.24](https://github.com/google-ai-edge/gallery/releases/tag/1.0.24) on 8 Dec led with new interactive demonstrations. |
| [Chatbox](https://github.com/chatboxai/chatbox) · cross-platform brand | [42,727](https://api.github.com/repos/chatboxai/chatbox) | [100K+](https://play.google.com/store/apps/details?id=xyz.chatboxapp.chatbox) | — | Platform-specific installers and a mobile listing. The public repo describes the desktop community edition, so its stars cannot be assigned to Android. |

**Read the measures separately.** GitHub's per-asset download count can reflect repeat downloads, updates and automation. Play bands are lower bounds. Neither measures retained users. Do not sum these figures or assume a star-to-download conversion rate. PocketPal and Edge Gallery are both in the 1M+ band with very different star counts. Neither listing established 5M downloads. Their on-device execution is a different promise from connecting a phone to a home server.

## Next steps for Orbit

1. **Current download route.** The [Orbit 1.1.0 release](https://github.com/orcaonmars/Orbit/releases/tag/v1.1.0) was published on 12 Dec at 21:45 UTC. It lists Android 8+, one APK, its SHA-256 and signing certificate fingerprint. Use [latest stable release](https://github.com/orcaonmars/Orbit/releases/latest) for durable download links and [the repo](https://github.com/orcaonmars/Orbit) for source and stars. At 21:52 UTC, [the repository](https://api.github.com/repos/orcaonmars/Orbit) and [new release asset](https://api.github.com/repos/orcaonmars/Orbit/releases/tags/v1.1.0) each showed zero stars and downloads respectively, minutes after release and too early to assess demand. The [release commit](https://github.com/orcaonmars/Orbit/commit/8ae3abef3b52d0fe03be8ab7998bd5a2b5d3dcfb) differs from the ad worktree. Check distributed artwork before claiming the new icon has shipped.
2. **Test two openings.** Multiple providers alone overlap RikkaHub and GPTMobile. Lead one version with the sheer volume of photos, another with the finished result. Hold duration, audience, placement and CTA constant. One user message can trigger several paid service requests. Keep web citations in a separate text chat. Avoid claims that everything runs offline or all services are free.
3. **Make the first session repeatable.** Provide a demo set, one useful question and sample result under the install link. Explain setup with an existing key or compatible server. On the developer path, link to the photo batching implementation and tests. Offer star and contribution links after the demo.
4. **Plan distribution independently.** Separate stable release, beta and source paths. Evaluate Play and F-Droid eligibility, signing continuity, update paths and support costs before promising those channels. Keep plain-language highlights above detailed changes. Any publication requires owner authorization.
5. **Measure by channel.** Record date, release, exact asset, download count and stars at 24 hours and days 7 and 28. Compare equal windows. Review aggregate link clicks and store acquisitions separately if available. Test setup with consenting participants. Preserve the no-analytics promise. The two goals need separate plans.
