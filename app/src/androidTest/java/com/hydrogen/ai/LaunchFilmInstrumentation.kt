package com.hydrogen.ai

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.hydrogen.ai.data.*
import com.hydrogen.ai.model.*
import java.io.File
import kotlinx.coroutines.runBlocking

/**
 * Launch photography on a fresh, offline emulator. Uses real saved-history, draft and
 * project stores and the production Activity. No live key or requests.
 */
class LaunchFilmInstrumentation : Instrumentation() {
    private lateinit var scene: String
    private val root get() = targetContext.filesDir
    private val now = System.currentTimeMillis()
    private val model = "gpt-5.4"
    private val config = RelayConfig(baseUrl = "https://api.openai.com", modelId = model,
        openAiProtocol = OpenAiProtocol.RESPONSES, webSearchEnabled = true, rememberTokenInKeystore = true)

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        check(arguments?.getString("disposableSynthetic") == "true")
        scene = requireNotNull(arguments.getString("scene"))
        check(scene in setOf("welcome", "plan", "draft", "first", "compare", "search", "tray", "cover", "paper", "models"))
        start()
    }

    private fun nodes(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> = buildList {
        if (node != null) {
            add(node)
            for (i in 0 until node.childCount) addAll(nodes(node.getChild(i)))
        }
    }

    private fun click(label: String) {
        val all = nodes(uiAutomation.rootInActiveWindow)
        var node = all.firstOrNull { it.isVisibleToUser && (it.text?.toString() == label ||
            it.contentDescription?.toString() == label) }
        while (node != null && !node.isClickable) node = node.parent
        check(node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) {
            "No control: $label. " + all.mapNotNull { it.text ?: it.contentDescription }.joinToString()
        }
        waitForIdleSync()
    }

    private fun photo(index: Int): AttachmentManifestItem {
        val image = File(root, "hydrogen_attachments/$index.jpg")
        check(image.isFile)
        return AttachmentManifestItem("image-$index", image.name, "image/jpeg", image.length(), image.toURI().toString())
    }

    private fun seed() {
        val search = scene == "search"
        // Offline placeholder so the real header can render a configured provider.
        AndroidKeystoreCredentialStore(targetContext).setToken(config, "offline-fictional-placeholder")
        if (scene == "models") {
            val google = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT,
                modelId = "gemini-2.5-pro", rememberTokenInKeystore = true)
            AndroidKeystoreCredentialStore(targetContext).setToken(google, "offline-fictional-placeholder")
        }
        SharedPrefsRelayConfigStore(targetContext).saveConfig(config.copy(webSearchEnabled = search))
        val saved = listOf(
            SavedConnection(config.route, config.baseUrl, model, openAiProtocol = OpenAiProtocol.RESPONSES),
            SavedConnection(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, HydrogenDefaults.GOOGLE_AI_STUDIO_BASE_URL, "gemini-2.5-pro"),
            SavedConnection(ProviderRoute.ANTHROPIC_MESSAGES, HydrogenDefaults.ANTHROPIC_BASE_URL, "claude-sonnet-4-5"),
            SavedConnection(config.route, "http://10.0.2.2:11434", "gemma-3")
        )
        SavedConnectionStore(File(root, "hydrogen_connections.json")).save(saved)
        val title = scene == "compare" || scene == "first"
        val photos = if (scene in setOf("tray","cover")) (1..6).map(::photo) else emptyList()
        val prompt = when {
            search -> "Why does Horsetail Fall turn gold?"
            title -> "Give my Yosemite photo book a three-word title."
            photos.isNotEmpty() -> "Which photo should be the cover?"
            else -> "Help me plan a photo book about Yosemite."
        }
        val reply = when {
            search -> "In late February, the setting sun can light up the waterfall on El Capitan. For a few minutes, the water looks like fire."
            title -> "**Light on Granite**\n\nA quiet title for the last sun on the cliffs."
            photos.isNotEmpty() -> "**Photo 3.** The waterfall cuts a single line of gold through the dark rock. Put the title in the shadow."
            else -> "Tell the story in three scenes.\n\n**Scale**\nOpen with the valley in mist.\n\n**Movement**\nGet close to the rushing water.\n\n**Light**\nFinish with the last glow on granite."
        }
        val results = WebSearchResult(listOf(
            WebSource("Waterfalls of Yosemite", "https://www.nps.gov/yose/planyourvisit/waterfalls.htm", "nps.gov", listOf(reply.indexOf('.') + 1)),
            WebSource("Horsetail Fall", "https://www.nps.gov/yose/planyourvisit/horsetailfall.htm", "nps.gov", listOf(reply.length))
        ))
        val messages = buildList {
            add(ChatMessage("q", "q", MessageRole.USER, prompt, now-3, modelId = model, attachments = photos))
            add(ChatMessage("a", "q", MessageRole.ASSISTANT, reply, now-2, modelId = model,
                turnMetadata = if (search) GeminiTurnMetadata(webSearch = results) else null,
                requestProfile = ReplyRequestProfile.from(config.copy(webSearchEnabled = search))))
            if (scene == "compare") add(ChatMessage("b", "b", MessageRole.ASSISTANT,
                "**Where Water Burns**\n\nA little mystery, drawn from the golden waterfall.", now-1,
                modelId = "gpt-5-mini", comparison = true))
        }
        val name = when {
            search -> "The light on Horsetail Fall"
            title -> "Book title ideas"
            photos.isNotEmpty() -> "Choosing a cover"
            else -> "Yosemite photo book"
        }
        val draft = scene in setOf("tray", "draft", "models")
        val chat = Conversation("film", name, now-10000, now, modelId = model,
            messages = if (draft) emptyList() else messages)
        val others = listOf("Notes from the valley", "Print sizes and paper", "A weekend in the Sierra", "Packing list")
            .mapIndexed { i, s -> chat.copy(id = "other-$i", title = s, updatedAtEpochMs = now-50000L*(i+1),
                messages = listOf(ChatMessage("question-$i", "q-$i", MessageRole.USER, s, now-60000))) }
        runBlocking {
            FileConversationStore(File(root, "hydrogen_chats")).saveConversations(listOf(chat) + others)
            FileChatDraftStore(root).save(if (draft) mapOf(chat.id to StoredChatDraft(prompt, photos)) else emptyMap())
            FileProjectStore(root).save(listOf(Project("yosemite", "Yosemite", "Keep the writing spare. Use natural light.",
                listOf(ProjectFile("notes", "Field notes.txt", "Mist, rushing water and granite.")), now-60000, now)))
        }
    }

    private fun shot(name: String) {
        Thread.sleep(920)
        val bitmap = checkNotNull(uiAutomation.takeScreenshot())
        File(root, "film-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    override fun onStart() {
        val report = Bundle()
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish") &&
                targetContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 &&
                File(root, "orbit-film-sandbox").isFile)
            SharedPrefsAppVersionStore(targetContext).recordSeen(BuildConfig.VERSION_CODE)
            AppearanceStore(targetContext).save(AppearancePrefs(themeMode = if (scene == "paper") ThemeMode.LIGHT else ThemeMode.DARK))
            if (scene != "welcome") seed()
            startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitForIdleSync()
            Thread.sleep(1400)
            shot(scene)
            when (scene) {
                "welcome" -> { click("Other services and local models"); shot("providers") }
                "plan" -> { click(ModelDisplayName.friendly(model)); shot("switch") }
                "models" -> {
                    click(ModelDisplayName.friendly(model))
                    Thread.sleep(800)
                    click("Gemini 2.5 Pro")
                    shot("gemini")
                    click("Gemini 2.5 Pro")
                    shot("picker")
                    click(ModelDisplayName.friendly(model))
                    shot("selected")
                }
                "first" -> { click("More reply actions"); shot("actions") }
                "search" -> { click("2 sources"); shot("sources") }
                "compare" -> { click("Open conversations"); shot("drawer"); click("Yosemite"); shot("project") }
            }
            report.putString("stream", "CAPTURED $scene")
            finish(Activity.RESULT_OK, report)
        } catch (t: Throwable) {
            report.putString("stream", "FAILED $scene " + t.stackTraceToString())
            finish(Activity.RESULT_CANCELED, report)
        }
    }
}
