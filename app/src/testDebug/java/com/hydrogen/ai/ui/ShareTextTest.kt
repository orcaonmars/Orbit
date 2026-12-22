package com.hydrogen.ai.ui

import android.content.Intent
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.Persona
import com.hydrogen.ai.model.PersonaShareCodec
import com.hydrogen.ai.model.PromptPackCodec
import com.hydrogen.ai.model.ShareAnswer
import com.hydrogen.ai.model.ShareWords
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShareTextTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val persona = Persona("custom-demo", "Demo 100%", "", "", "Answer briefly.")
    private val prompts = listOf(PromptPackCodec.SharedPrompt("Trip", "Plan a day"), PromptPackCodec.SharedPrompt("周报", "写一份周报"))
    private val messages = listOf(
        ChatMessage("q", "t", MessageRole.USER, "Hello", 1, attachments = listOf(
            AttachmentManifestItem("p1", "a.jpg", "image/jpeg", 1, "local1"), AttachmentManifestItem("p2", "", "image/jpeg", 1, "local2"))),
        ChatMessage("a", "t", MessageRole.ASSISTANT, "Hi there", 2, modelId = "demo-model"),
        ChatMessage("b", "t", MessageRole.ASSISTANT, "Half", 3, modelId = "demo-model", status = MessageStatus.CANCELLED)
    )

    @Test fun englishWordsMatchTheDefaults() {
        assertEquals(ShareWords(), shareWords(app.resources))
        assertTrue(promptPackShareText(app.resources, prompts.take(1)).startsWith("Here is 1 prompt for Orbit: open Saved prompts, tap \"Import pack\""))
        assertTrue(personaShareText(app.resources, persona)!!.startsWith("Try my Orbit AI persona \"Demo 100%\": open Orbit"))
    }

    @Test @Config(qualifiers = "zh-rCN") fun chineseInstructionsStillImportAsOneMessage() {
        val assistant = personaShareText(app.resources, persona)!!
        assertTrue(assistant, assistant.startsWith("试试我的 Orbit 助手“Demo 100%”："))
        assertEquals("Answer briefly.", PersonaShareCodec.decode(assistant).getOrThrow().instructions)
        val pack = promptPackShareText(app.resources, prompts)
        assertTrue(pack, pack.startsWith("这里有 2 条 Orbit 提示词："))
        assertEquals(prompts, PromptPackCodec.decode(pack).getOrThrow())
    }

    @Test @Config(qualifiers = "zh-rCN") fun chineseChatsAndAnswersKeepTheirOwnText() {
        val words = shareWords(app.resources)
        assertEquals("问：Hello\n\n答：Hi there", ShareAnswer.text(messages, 1, words))
        val long = ShareAnswer.text(listOf(messages[0], messages[1].copy(content = "word ".repeat(20_000))), 1, words)!!
        assertTrue(long.endsWith("\n\n……（已截短）"))
        assertTrue(long.length <= ShareAnswer.MAX_TOTAL)
        val chat = Conversation("chat", "Museum", 1, 2, modelId = "demo-model", messages = messages)
        val expected = "# Museum\n\n_从 Orbit 导出，模型：demo-model_\n\n## 你\n\n附件：a.jpg、附件\n\nHello\n" +
            "\n## 助手 (demo-model)\n\nHi there\n\n## 助手 (demo-model)\n\nHalf\n\n_（已停止，内容不完整）_\n"
        assertEquals(expected, ChatShare.prepare(app, chat)!!.getStringExtra(Intent.EXTRA_TEXT))
        val file = ByteArrayOutputStream()
        assertTrue(ChatExport.chat(chat).save(listOf(chat), words) { file })
        assertEquals(expected, file.toString("UTF-8"))
    }
}
