package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.Canvas as DrawCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hydrogen.ai.BuildConfig
import com.hydrogen.ai.R
import com.hydrogen.ai.model.AppearancePrefs
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryAppVersionStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.desktop.DeskController
import com.hydrogen.ai.desktop.DeskFleetPanel
import com.hydrogen.ai.desktop.DeskPair
import com.hydrogen.ai.desktop.DeskStorage
import com.hydrogen.ai.desktop.DeskTestPeer
import com.hydrogen.ai.desktop.DeskTopBar
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageBranch
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.AppearanceController
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalAppearanceController
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Draws every picture of the app that the README, the project page and the store listing use, from the real screens.
 * Run it with `python scripts/capture_screens.py`; Gradle leaves this class out of every other run.
 *
 * The chats are made up, the clock is fixed and nothing is sent anywhere. The models have their real names, so the
 * replies stay plain and never rank or praise a model, and the pages that show them say the chats are examples.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class DemoCaptures(private val shot: String, private val device: String, private val draw: DemoCaptures.() -> Unit) {
    @get:Rule(order = 0) val setUp = object : ExternalResource() {
        private val zone = TimeZone.getDefault()
        override fun before() {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            RuntimeEnvironment.setQualifiers(device)
        }
        override fun after() = TimeZone.setDefault(zone)
    }
    @get:Rule(order = 1) val compose = createNamedComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private val chinese get() = app.resources.configuration.locales[0].language == "zh"

    @Test fun capture() = draw()

    /** How far the app's clock has moved while a demo reply was on its way. */
    private var later = 0L

    private fun say(english: String, chineseText: String) = if (chinese) chineseText else english

    private fun chat(id: String, title: String, minutesAgo: Long, vararg messages: ChatMessage) = Conversation(
        id, title, NOW - (minutesAgo + 9) * MINUTE, NOW - minutesAgo * MINUTE, modelId = MODEL,
        messages = messages.toList(), preferredConnection = ChatConnectionPreference.capture(CONFIG)
    )

    private fun asked(id: String, text: String, minutesAgo: Long) =
        ChatMessage("$id-q", id, MessageRole.USER, text, NOW - (minutesAgo + 1) * MINUTE)

    private fun answered(id: String, text: String, minutesAgo: Long, model: String = MODEL, compared: Boolean = false) =
        ChatMessage("$id-$model", id, MessageRole.ASSISTANT, text, NOW - minutesAgo * MINUTE, model, comparison = compared)

    private fun phonePlans() = chat(
        "plans", say("Compare two phone plans", "比较两个手机套餐"), 12,
        asked("plans", say("Plan A is 25 a month with 20 GB. Plan B is 32 with no cap. I use about 28 GB.",
            "套餐 A 每月 25 元，含 20 GB。套餐 B 每月 32 元，不限流量。我每月用 28 GB 左右。"), 12),
        answered("plans", say("**Plan B** costs less for you.\n\n- Plan A covers 20 GB, so you would pay for 8 GB more each month.\n" +
            "- Plan B stays at 32 whatever you use.\n\nIf you can stay under 20 GB, Plan A saves 7 a month.",
            "**套餐 B** 更适合你。\n\n- 套餐 A 只含 20 GB，每月还要另付 8 GB 的费用。\n- 套餐 B 用多少都是 32 元。\n\n" +
                "如果能控制在 20 GB 以内，套餐 A 每月省 7 元。"), 12)
    )

    private fun trip() = chat(
        "kyoto", say("Plan a three day trip to Kyoto", "规划三天的京都行程"), 190,
        asked("kyoto", say("Three quiet days in Kyoto, please.", "想在京都安静地待三天。"), 190),
        answered("kyoto", say("Start early in the east, before the crowds.", "趁人少，早上先去东边。"), 190)
    )

    private fun biology() = chat(
        "cells", say("Help me study cell biology", "帮我复习细胞生物学"), 26 * 60,
        asked("cells", say("Quiz me on organelles.", "考考我细胞器。"), 26 * 60),
        answered("cells", say("What does the ribosome make?", "核糖体合成什么？"), 26 * 60)
    )

    private fun nightShoot(): Conversation {
        val first = answered("time", say("Start an hour after sunset.", "日落一小时后开始。"), 41)
        val second = answered("time", say(
            "Start at **10:15 pm**, once the sky is fully dark.\n\n- **Lens:** your widest, wide open (f/2.8 or faster)\n" +
                "- **Shutter:** 15 to 20 seconds\n- **ISO:** 3200, then check the histogram\n" +
                "- **Focus:** manual, on a bright star\n\nFace south-west and keep the ridge in the " +
                "bottom third. A red head torch saves your night vision between frames.",
            "**晚上 10:15** 开始，那时天已全黑。\n\n- **镜头：** 用最广的一支，光圈全开（f/2.8 或更大）\n" +
                "- **快门：** 15 到 20 秒，星点不会拖线\n- **ISO：** 从 3200 开始，再看直方图\n" +
                "- **对焦：** 手动，在屏幕上放大一颗亮星来对\n\n面向西南，让山脊占画面下方三分之一。" +
                "两张之间用红光头灯，眼睛更容易适应黑暗。"
        ), 40)
        return chat("ridge", say("Night shoot at the ridge", "山脊夜拍"), 40,
            asked("time", say("When should I start shooting?", "几点开始拍比较好？"), 40),
            second.copy(id = "time-second", otherVersions = listOf(MessageBranch(listOf(first))), versionIndex = 1))
    }

    private fun titles() = chat(
        "titles", say("Name my ridge photos", "给山脊照片起名"), 55,
        asked("titles", say("Give my ridge photo series a three-word title.", "给我的山脊组照起个四字标题。"), 55),
        answered("titles", say("**Ridge After Dark**\n\nPlain and clear: it says where and when.", "**夜色山脊**\n\n简单明白：地点和时间都有了。"),
            55, CLAUDE),
        answered("titles", say("**Stars Over Stone**\n\nA little rhythm, and the ridge stays in the picture.",
            "**星落石脊**\n\n有一点节奏，山脊也还在画面里。"), 54, GPT, compared = true)
    )

    private fun settle() = repeat(5) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    /** Opens the app on [open], or on a new chat, with the [others] saved. */
    private fun app(open: Conversation?, dark: Boolean, scale: Float = 1f, ready: Boolean = true,
        backend: ChatBackend = SILENT, config: RelayConfig = CONFIG, others: Boolean = ready): ChatViewModel {
        if (scale != 1f) RuntimeEnvironment.setFontScale(scale)
        val chats = if (others) listOfNotNull(phonePlans(), trip(), biology(), open).distinctBy { it.id } else emptyList()
        val model = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = chats
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            object : RelayConfigStore {
                override fun loadConfig() = if (ready) config else RelayConfig()
                override fun saveConfig(config: RelayConfig) = Unit
            },
            // Not a key. It only makes a hosted address count as set up.
            InMemoryRelayCredentialStore().apply { if (config !== CONFIG) setToken(config, "demo") },
            backend,
            appVersionStore = InMemoryAppVersionStore(BuildConfig.VERSION_CODE), clock = { NOW + later }, imageSheetComposer = DemoSheets
        )
        compose.setContent {
            HydrogenAITheme(darkTheme = dark) {
                CompositionLocalProvider(
                    LocalNow provides { NOW }, LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true),
                    LocalAppearanceController provides AppearanceController(AppearancePrefs()) {}
                ) { ChatScreen(model) }
            }
        }
        compose.waitUntil(15_000) { shadowOf(Looper.getMainLooper()).idle(); !model.uiState.value.isLoading }
        compose.runOnIdle { if (open == null) model.createNewConversation() else model.selectConversation(open.id) }
        settle()
        return model
    }

    private fun openSettings() {
        compose.onNodeWithContentDescription(app.getString(R.string.ui_more_options)).performClick()
        settle()
        compose.onNode(hasText(app.getString(R.string.studio_settings)) and hasClickAction()).performClick()
        settle()
    }

    private fun start(dark: Boolean) = screen { app(null, dark) }
    private fun chat(dark: Boolean) = screen { app(nightShoot(), dark) }
    private fun compare(dark: Boolean) = screen { app(titles(), dark) }

    /** Three made-up receipts in a table, each row with the photo it came from. */
    private fun receipts(dark: Boolean) = screen {
        val photos = DemoReceipts.photos(app.filesDir, chinese)
        app(chat("receipts", say("Trip receipts", "出差小票"), 8,
            asked("receipts", say("Put these receipts in a table and add them up.", "把这些小票做成表格，并算出总额。"), 8).copy(attachments = photos),
            answered("receipts", say("| Shop | Total | Source |\n|---|---|---|\n| Harbor Café | €17.50 | photo 1 |\n" +
                "| Corner Books | €6.25 | photo 2 |\n| Station Taxi | €21.00 | photo 3 |\n\n**Total: €44.75**",
                "| 商店 | 金额 | 来源 |\n|---|---|---|\n| 海港咖啡 | ¥42.50 | photo 1 |\n" +
                    "| 街角书店 | ¥36.00 | photo 2 |\n| 车站出租 | ¥58.00 | photo 3 |\n\n**总计：¥136.50**"), 8)), dark)
        // Thumbnails load on their own thread.
        Thread.sleep(1_500)
    }

    /** The providers to choose from, on a phone with none saved yet. */
    private fun models(dark: Boolean) = screen {
        app(null, dark, ready = false)
        openSettings()
        compose.onNode(hasText(app.getString(R.string.studio_settings_models), substring = true) and hasClickAction()).performScrollTo().performClick()
        settle()
        val all = hasText(app.getString(R.string.ui_all_providers))
        if (compose.onAllNodes(all).fetchSemanticsNodes().isNotEmpty()) compose.onNode(all).performScrollTo().performClick()
    }

    private fun importList(dark: Boolean) = screen {
        app(null, dark)
        openSettings()
        for (row in listOf(R.string.ui_paste_a_share_code, R.string.studio_settings_privacy)) {
            compose.onNode(hasText(app.getString(row), substring = true) and hasClickAction()).performScrollTo()
        }
    }

    /** The finished answer about 200 photos. */
    private fun photos(dark: Boolean) = screen {
        val model = readFares(dark) {}
        // Opened again later: the note about how the photos were sent belongs to the moment they went.
        val id = checkNotNull(model.uiState.value.activeConversationId)
        compose.runOnIdle { model.createNewConversation() }
        settle()
        compose.runOnIdle { model.selectConversation(id) }
        settle()
        Thread.sleep(1_000)
    }

    /** A finished run on a paired PC, from a stand-in PC on this computer. */
    private fun fleet(dark: Boolean) = runBlocking {
        val tasks = say(FLEET_TASK, FLEET_TASK_ZH)
        val run = say(FINISHED_RUN, FINISHED_RUN_ZH)
        DeskTestPeer().use { pc ->
            val controller = DeskController(this, object : DeskStorage {
                override val generation = 0L
                override fun load(): DeskPair? = null
                override fun save(pair: DeskPair, expectedGeneration: Long) = Unit
                override fun forget() = Unit
            }, fleetRefreshMs = 60_000)
            suspend fun ready() { while (controller.busy) delay(10); check(controller.problem == null) { controller.problem.orEmpty() } }
            val host = async(Dispatchers.IO) {
                pc.accept(fleetLead = true, leadPicks = true) {
                    answerHeartbeats = true
                    read("tasks.list"); reply("[]")
                    read("fleet.list"); reply(tasks)
                    read("fleet.lead.get"); reply(run)
                    expectClose()
                }
            }
            try {
                controller.load(); ready()
                controller.connect(pc.offer, pc.target.address); ready()
                controller.showFleet(true); ready()
                compose.setContent {
                    HydrogenAITheme(darkTheme = dark) {
                        Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg) {
                            Column {
                                DeskTopBar(controller, {}, {})
                                DeskFleetPanel(controller)
                            }
                        }
                    }
                }
                settle()
                compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(3)
                photograph(shot)
            } finally { controller.disconnect() }
            host.await()
        }
    }

    private fun reply(dark: Boolean) = screen { app(phonePlans(), dark) }

    private fun menu(dark: Boolean, scale: Float = 1f) = screen {
        app(phonePlans(), dark, scale)
        compose.onNodeWithContentDescription(app.getString(R.string.ui_add_photos_files_or_voice_chat)).performClick()
        settle()
        if (scale > 1f) compose.onNodeWithText(app.getString(R.string.ui_saved_prompts)).performScrollTo()
    }

    private fun firstRun(dark: Boolean, scale: Float = 1f) = screen { app(null, dark, scale, ready = false) }

    /** Back from the key page: Gemini's setup with the offer to paste. Nothing is on the clipboard and nothing reads it. */
    private fun geminiKey(dark: Boolean, scale: Float = 1f) = screen {
        app(null, dark, scale, ready = false)
        compose.onNodeWithText(app.getString(R.string.setup_gemini)).performScrollTo().performClick()
    }

    private fun example(dark: Boolean) = screen {
        app(null, dark, ready = false)
        compose.onNodeWithText(app.getString(R.string.example_see)).performScrollTo().performClick()
        settle()
        compose.onNodeWithText(app.getString(R.string.example_try)).performScrollTo()
    }

    /** The README's ten-second demo. The real chat reads 200 tickets in five parts, one step at a time. */
    private fun fares() {
        readFares(dark = true) { photograph(it) }
        openPhoto("photo 37")
        compose.waitUntil(30_000) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.onAllNodes(hasText("Photo 37 of 200", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        Thread.sleep(1_000)
        photograph("fares-${PARTS + 3}")
    }

    /** Asks about 200 tickets and answers every part. [keep] gets a name for each step. */
    private fun readFares(dark: Boolean, keep: (String) -> Unit): ChatViewModel {
        val backend = DemoFaresBackend(PARTS, say(DemoFares.ANSWER, DemoFares.ANSWER_ZH))
        val model = app(null, dark, backend = backend, config = CONFIG.copy(baseUrl = "https://api.openai.com/v1", modelId = GPT, maxImagesPerRequest = 10),
            others = false)
        fun wait(ready: () -> Boolean) = compose.waitUntil(30_000) { shadowOf(Looper.getMainLooper()).idle(); ready() }
        fun words(text: String) = compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        val photos = DemoFares.photos(app.filesDir)
        compose.runOnIdle {
            photos.forEach { check(model.addStagedAttachment(it)) }
            model.updateDraft(say(DemoFares.QUESTION, DemoFares.QUESTION_ZH))
        }
        settle()
        // Thumbnails load on their own thread.
        Thread.sleep(1_000)
        keep("fares-0")
        compose.onNodeWithContentDescription(app.getString(R.string.ui_send_message)).performClick()
        wait { model.uiState.value.photoJobPrompt != null }
        keep("fares-1")
        compose.runOnIdle { model.confirmPhotoJob() }
        for (part in 0 until PARTS) {
            val first = part * DemoFares.COUNT / PARTS + 1
            wait { model.uiState.value.photoReading?.first == first && (chinese || words("Reading $first to")) }
            if (part == 0) Thread.sleep(1_000)
            keep("fares-${part + 2}")
            later += 3_100
            backend.next()
        }
        later += 3_100
        backend.next()
        wait { !model.uiState.value.isSending && words("photo 164") }
        compose.onNode(hasText("photo 164", substring = true), useUnmergedTree = true).performScrollTo()
        keep("fares-${PARTS + 2}")
        return model
    }

    private fun openPhoto(link: String) {
        val answer = compose.onNode(hasText(link, substring = true), useUnmergedTree = true)
        val text = answer.fetchSemanticsNode().config[SemanticsProperties.Text].single { link in it }
        val at = text.indexOf(link)
        val target = text.getLinkAnnotations(at, at + link.length).single().item as LinkAnnotation.Clickable
        compose.runOnIdle { checkNotNull(target.linkInteractionListener).onClick(target) }
    }

    /** Every step of the demo beside its caption. The script turns them into the animation. */
    private fun faresFrames() {
        val captions = listOf("200 screenshots.\nOne question." to "Nothing is sent yet.",
            "Six requests.\nYou decide." to "Orbit asks before it sends.") +
            List(PARTS) { "Five parts.\nOne answer." to "Forty screenshots in each part." } +
            listOf("200 fares.\nThree picks." to "Every pick names its photo.", "Lyon, €17.\nSee for yourself." to "Photo 37 is one tap away.")
        val screens = captions.indices.map { read("fares-$it").asImageBitmap() }
        var step by mutableIntStateOf(0)
        compose.setContent {
            HydrogenAITheme(darkTheme = true) { FaresFrame(captions[step].first, captions[step].second, screens[step]) }
        }
        for (index in captions.indices) {
            compose.runOnIdle { step = index }
            settle()
            photograph("frame-$index")
        }
    }

    @Composable
    private fun FaresFrame(title: String, note: String, screen: androidx.compose.ui.graphics.ImageBitmap) {
        val colors = OrbitTheme.colors
        val type = OrbitTheme.type
        Box(Modifier.fillMaxSize().background(Color(0xFF111315))) {
            Row(Modifier.padding(start = 40.dp, top = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                val dot = Color(app.getColor(R.color.orbit_mark_dot))
                DrawCanvas(Modifier.size(30.dp)) { drawOrbitMark(colors.text, dot) }
                Spacer(Modifier.width(10.dp))
                Text("Orbit", style = type.displaySmall.copy(fontSize = 22.sp, lineHeight = 28.sp), color = colors.text)
            }
            Column(Modifier.align(Alignment.CenterStart).padding(start = 40.dp)) {
                Text(title, style = type.displaySmall.copy(fontSize = 42.sp, lineHeight = 49.sp), color = colors.text)
                Spacer(Modifier.height(18.dp))
                Text(note, style = type.bodyLarge.copy(fontSize = 19.sp, lineHeight = 26.sp), color = colors.muted)
            }
            Text("Fictional fares, simulated reply", Modifier.align(Alignment.BottomStart).padding(start = 40.dp, bottom = 30.dp),
                style = type.bodyMedium.copy(fontSize = 15.sp, lineHeight = 20.sp), color = colors.muted)
            Image(
                screen, contentDescription = null, contentScale = ContentScale.FillWidth,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 40.dp).size(420.dp, 492.dp)
                    .clip(RoundedCornerShape(16.dp)).border(1.dp, colors.line, RoundedCornerShape(16.dp))
            )
        }
    }

    private fun screen(show: () -> Unit) {
        show()
        settle()
        photograph(shot)
    }

    /** Draws every open window from the bottom up, with the dimming Android puts behind a dialog. */
    private fun photograph(name: String) {
        settle()
        val windows = compose.onAllNodes(isRoot()).fetchSemanticsNodes().map { (it.root as ViewRootForTest).view.rootView }
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(windows.first().width, windows.first().height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(picture)
            windows.forEachIndexed { index, window ->
                val params = window.layoutParams as? WindowManager.LayoutParams
                var x = 0f
                var y = 0f
                if (index > 0 && params != null) {
                    if (params.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0) {
                        canvas.drawColor(AndroidColor.argb((params.dimAmount * 255).toInt(), 0, 0, 0))
                    }
                    if (params.width == WindowManager.LayoutParams.WRAP_CONTENT) asOnAPhone(window, picture)
                    x = (picture.width - window.width) / 2f
                    y = (picture.height - window.height) / 2f
                }
                canvas.save()
                canvas.translate(x, y)
                window.draw(canvas)
                canvas.restore()
            }
            write(picture, "screens/$name.png")
            for (path in PUBLISHED[name].orEmpty()) write(picture, "publish/$path")
        }
    }

    /** Android first tries a dialog at its preferred width, 320 dp. The test runtime skips that and uses the whole screen. */
    private fun asOnAPhone(dialog: View, screen: Bitmap) {
        @Suppress("DiscouragedApi")
        val preferred = app.resources.getDimensionPixelSize(app.resources.getIdentifier("config_prefDialogWidth", "dimen", "android"))
        dialog.measure(
            View.MeasureSpec.makeMeasureSpec(minOf(preferred, screen.width), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(screen.height, View.MeasureSpec.AT_MOST)
        )
        dialog.layout(0, 0, dialog.measuredWidth, dialog.measuredHeight)
    }

    /** Screens side by side on grey, each [width] pixels wide, for a pull request. */
    private fun beside(width: Int, vararg names: String) {
        val screens = names.map { read(it) }
        val height = screens.maxOf { it.height * width / it.width }
        val sheet = Bitmap.createBitmap(screens.size * (width + 8) - 8, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet).apply { drawColor(AndroidColor.rgb(128, 128, 128)) }
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        screens.forEachIndexed { index, picture ->
            val left = index * (width + 8)
            canvas.drawBitmap(picture, null, Rect(left, 0, left + width, picture.height * width / picture.width), smooth)
        }
        write(sheet, "design-review/$shot.png")
    }

    /** The mark, the line and the real empty chat on one flat colour. The social preview is the same picture. */
    private fun banner() {
        val picture = read("banner-screen").asImageBitmap()
        compose.setContent { HydrogenAITheme(darkTheme = true) { Banner(picture) } }
        settle()
        val view = (compose.onAllNodes(isRoot()).fetchSemanticsNodes().single().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val banner = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
            check(banner.width == 1280 && banner.height == 640)
            write(banner, "publish/docs/social-preview.png")
            write(banner, "publish/docs/brand/orbit-banner.jpg")
        }
    }

    @Composable
    private fun Banner(screen: androidx.compose.ui.graphics.ImageBitmap) {
        val colors = OrbitTheme.colors
        val type = OrbitTheme.type
        Box(Modifier.fillMaxSize().background(Color(0xFF111315))) {
            Column(Modifier.align(Alignment.CenterStart).padding(start = 88.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val dot = Color(app.getColor(R.color.orbit_mark_dot))
                    DrawCanvas(Modifier.size(52.dp)) { drawOrbitMark(colors.text, dot) }
                    Spacer(Modifier.width(14.dp))
                    Text("Orbit", style = type.displaySmall.copy(fontSize = 40.sp, lineHeight = 48.sp), color = colors.text)
                }
                Spacer(Modifier.height(44.dp))
                Text("Your models.\nOne chat.", style = type.displaySmall.copy(fontSize = 76.sp, lineHeight = 86.sp), color = colors.text)
                Spacer(Modifier.height(36.dp))
                Text("Open source for Android", style = type.bodyLarge.copy(fontSize = 24.sp, lineHeight = 32.sp), color = colors.muted)
            }
            Image(
                screen, contentDescription = null, contentScale = ContentScale.FillWidth, alignment = Alignment.TopCenter,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = (-80).dp, y = 56.dp).size(480.dp, 584.dp)
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            )
        }
    }

    private fun read(name: String) = checkNotNull(BitmapFactory.decodeFile(File(OUT, "screens/$name.png").path)) { "Missing $name" }

    private fun write(picture: Bitmap, path: String) {
        // The pictures have no see-through parts, so they are stored without that channel.
        picture.setHasAlpha(false)
        val jpeg = path.endsWith(".jpg")
        val bytes = ByteArrayOutputStream().also {
            picture.compress(if (jpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 92, it)
        }.toByteArray()
        File(OUT, path).apply { parentFile!!.mkdirs() }.writeBytes(if (jpeg) withoutProfile(bytes) else bytes)
    }

    /** Drops the color profile a JPEG gets by default. It only says sRGB, which is assumed anyway. */
    private fun withoutProfile(jpeg: ByteArray): ByteArray {
        val kept = ByteArrayOutputStream().apply { write(jpeg, 0, 2) }
        var at = 2
        while (true) {
            val marker = jpeg[at + 1].toInt() and 0xFF
            if (marker == 0xDA) break
            val length = 2 + ((jpeg[at + 2].toInt() and 0xFF) shl 8 or (jpeg[at + 3].toInt() and 0xFF))
            if (marker !in 0xE1..0xEF) kept.write(jpeg, at, length)
            at += length
        }
        return kept.apply { write(jpeg, at, jpeg.size - at) }.toByteArray()
    }

    companion object {
        private val OUT = File(checkNotNull(System.getenv("ORBIT_CAPTURE_DIR")) { "Run scripts/capture_screens.py" })
        private const val MINUTE = 60_000L
        private const val NOW = 1_781_082_840_000L
        private const val MODEL = "gemini-3.8-flash"
        private const val CLAUDE = "claude-sonnet-5-5"
        private const val GPT = "gpt-5.5"

        /** An address on this computer that nothing listens on. The demo backend never opens a connection. */
        private val CONFIG = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = MODEL)

        private val SILENT = object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "Ready")
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit): Nothing = error("The demo sends nothing")
        }

        /** With ten images in a request and four photos in each, 200 photos take five. */
        private const val PARTS = 5

        /** Where a screen goes in the repository. Everything else stays in the output folder. */
        private val PUBLISHED = buildMap {
            for (name in listOf("hero-1-answer", "hero-2-photos", "hero-3-compare", "hero-4-models", "receipts", "import", "fleet-remote", "light")) {
                val number = Regex("hero-(\\d)").find(name)?.groupValues?.get(1)
                fun store(language: String) = listOfNotNull(number?.let { "fastlane/metadata/android/$language/images/phoneScreenshots/$it.png" })
                put(name, listOf("docs/screenshots/readme/$name.png") + store("en-US"))
                put("$name-zh", store("zh-CN"))
            }
        }

        private const val FLEET_TASK = """[{"id":"docs","title":"Check the docs links","status":"running","turns":4,"maxTurns":12,"healthNote":"On track","updated":1}]"""
        private val FLEET_TASK_ZH = FLEET_TASK.replace("Check the docs links", "检查文档链接")
        private const val FINISHED_RUN = """{"run":{"run":"run-1","phase":"ready","canReview":true,"goal":"Add a CSV export to the receipts page","folder":"receipts-app","commit":"4f2a9c1","provider":"Anthropic","model":"claude-sonnet-5-5","capUsd":2,"spentUsd":0.31,"parallel":2,"turns":20,"minutes":30,"full":false,"check":"passed","branch":"orbit/csv-export","tasks":[{"number":1,"name":"Write the export","scope":"src","after":[],"state":"done","attempt":1},{"number":2,"name":"Test the export","scope":"test","after":[1],"state":"done","attempt":1}],"log":[]}}"""
        private val FINISHED_RUN_ZH = FINISHED_RUN.replace("Add a CSV export to the receipts page", "为收据页添加 CSV 导出")
            .replace("Write the export", "编写导出").replace("Test the export", "测试导出")

        /** In this order: the sheets and the banner read screens drawn before them. */
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun shots(): List<Array<Any>> = buildList {
            fun shot(name: String, device: String, draw: DemoCaptures.() -> Unit) = add(arrayOf(name, device, draw))
            if (System.getenv("ORBIT_CAPTURE_DEMO") != null) {
                shot("fares", "en-rUS-w420dp-h492dp-night-xhdpi") { fares() }
                shot("fares-frames", "en-rUS-w1000dp-h512dp-night-mdpi") { faresFrames() }
                return@buildList
            }
            // 1080 by 2160: Google Play takes nothing taller than twice its width.
            val scenes = listOf<Triple<String, Boolean, DemoCaptures.(Boolean) -> Unit>>(
                Triple("hero-1-answer", true) { chat(it) }, Triple("hero-2-photos", true) { photos(it) },
                Triple("hero-3-compare", true) { compare(it) }, Triple("hero-4-models", true) { models(it) },
                Triple("receipts", true) { receipts(it) }, Triple("import", true) { importList(it) },
                Triple("fleet-remote", true) { fleet(it) }, Triple("light", false) { reply(it) }
            )
            for ((suffix, locale) in listOf("" to "en-rUS", "-zh" to "zh-rCN")) for ((name, dark, draw) in scenes) {
                shot(name + suffix, "$locale-w360dp-h720dp-${if (dark) "night" else "notnight"}-xxhdpi") { draw(dark) }
            }
            val review = "en-rUS-w360dp-h780dp"
            shot("reply-light", "$review-notnight-xhdpi") { reply(false) }
            shot("reply-dark", "$review-night-xhdpi") { reply(true) }
            shot("menu-light", "$review-notnight-xhdpi") { menu(false) }
            shot("menu-dark", "$review-night-xhdpi") { menu(true) }
            shot("menu-large", "$review-night-xhdpi") { menu(true, 2f) }
            shot("one-mic-composer-after", "$review-night-xhdpi") { beside(360, "reply-light", "reply-dark") }
            shot("one-mic-menu-after", "$review-night-xhdpi") { beside(300, "menu-light", "menu-dark", "menu-large") }
            shot("first-run-light", "$review-notnight-xhdpi") { firstRun(false) }
            shot("first-run-dark", "$review-night-xhdpi") { firstRun(true) }
            shot("first-run-large", "$review-night-xhdpi") { firstRun(true, 2f) }
            shot("first-run-key", "$review-night-xhdpi") { geminiKey(true) }
            shot("first-run-key-large", "$review-night-xhdpi") { geminiKey(true, 2f) }
            shot("first-run-example", "$review-night-xhdpi") { example(true) }
            shot("first-run-setup-after", "$review-night-xhdpi") { beside(300, "first-run-light", "first-run-dark", "first-run-large") }
            shot("first-run-steps-after", "$review-night-xhdpi") { beside(300, "first-run-key", "first-run-key-large", "first-run-example") }
            // 960 pixels wide, exactly twice its width on the banner, so the text scales down cleanly.
            shot("banner-screen", "en-rUS-w384dp-h800dp-night-400dpi") { start(true) }
            shot("banner", "en-rUS-w1280dp-h640dp-night-mdpi") { banner() }
        }
    }
}
