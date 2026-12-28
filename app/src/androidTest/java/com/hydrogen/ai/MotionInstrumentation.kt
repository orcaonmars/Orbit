package com.hydrogen.ai

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import com.hydrogen.ai.data.FileChatDraftStore
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.SharedPrefsAppVersionStore
import com.hydrogen.ai.data.SharedPrefsRelayConfigStore
import com.hydrogen.ai.data.StoredChatDraft
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.RelayConfig
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/** Disposable emulator only. Exercise the actual UI, loopback stream parser and history writer together. */
class MotionInstrumentation : Instrumentation() {
    private var disposable = false
    private var longChat = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        disposable = arguments?.getString("disposableSynthetic") == "true"
        longChat = arguments?.getString("scenario") == "history"
        start()
    }

    override fun onStart() {
        val ui = SyntheticUi(this, disposable)
        val report = Bundle()
        val pool = Executors.newSingleThreadExecutor()
        var stage = "prepare"
        try {
            SharedPrefsAppVersionStore(targetContext).recordSeen(BuildConfig.VERSION_CODE)
            ServerSocket(0, 2, InetAddress.getByName("127.0.0.1")).use { server ->
                val config = RelayConfig(baseUrl = "http://127.0.0.1:${server.localPort}/v1", modelId = "Observatory")
                SharedPrefsRelayConfigStore(targetContext).saveConfig(config)
                val turns = List(if (longChat) 1000 else 2) { i ->
                    val q = i % 2 == 0
                    ChatMessage("step-$i", "turn-${i / 2}", if (q) MessageRole.USER else MessageRole.ASSISTANT,
                        if (q) "What should we look for on night ${i / 2 + 1}?"
                        else "Find a clear view of the **northern sky**. Leave city lights behind and let your eyes adjust.",
                        i + 1L, modelId = config.modelId)
                }
                val chat = Conversation("sky", "Stargazing notes", 1L, 1001L, modelId = config.modelId, messages = turns,
                    preferredConnection = checkNotNull(ChatConnectionPreference.capture(config)))
                runBlocking {
                    FileConversationStore(File(targetContext.filesDir, "hydrogen_chats")).saveConversations(listOf(chat))
                    if (!longChat) FileChatDraftStore(targetContext.filesDir).save(
                        mapOf(chat.id to StoredChatDraft("Plan an evening under the stars.", emptyList())))
                }
                stage = "open"
                declineUpdateChecks(targetContext)
                startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                waitForIdleSync()
                if (longChat) {
                    // The question is exposed once, in the bubble's spoken label.
                    val lastQuestion = turns[turns.lastIndex - 1].content
                    ui.waitFor("last question") { it.contentDescription?.endsWith(lastQuestion) == true }
                    stage = "scroll"
                    Thread.sleep(900)
                    val size = targetContext.resources.displayMetrics
                    val x = size.widthPixels / 2
                    val high = size.heightPixels / 4
                    val low = size.heightPixels * 2 / 3
                    repeat(8) { i ->
                        val from = if (i < 4) high else low
                        val to = if (i < 4) low else high
                        uiAutomation.executeShellCommand("input swipe $x $from $x $to 370").close()
                        SystemClock.sleep(620)
                        if (i == 3) check(ui.nodes().none {
                            it.isVisibleToUser && it.contentDescription?.endsWith(lastQuestion) == true
                        }) { "The list did not scroll away from the last question" }
                    }
                } else {
                    stage = "send"
                    val answer = "Choose a **clear evening** away from bright lights. Let your eyes adjust for a few minutes.\n\n" +
                        "### What to pack\n\n- A notebook and a pencil\n- A warm jacket\n- A small telescope\n\n" +
                        "Start with the moon. Compare light and shadow along the edge of the craters.\n\n" +
                        "| Time | Target |\n| --- | --- |\n| 8 pm | Moon |\n| 9 pm | Stars |\n\n" +
                        "Keep a record of your observations.\n\n```python\nfor target in [\"Moon\", \"Vega\"]:\n    print(target)\n```\n\n" +
                        "Revisit the same spot next week."
                    val fixture = pool.submit {
                        server.soTimeout = 25_000
                        server.accept().use { socket ->
                            socket.soTimeout = 8_000
                            val input = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                            check(input.readLine().startsWith("POST "))
                            var length = 0
                            while (true) {
                                val header = input.readLine() ?: error("Truncated request")
                                if (header.isBlank()) break
                                check(!header.startsWith("Authorization:", true))
                                if (header.startsWith("Content-Length:", true)) length = header.substringAfter(':').trim().toInt()
                            }
                            check(length in 1..500000)
                            repeat(length) { check(input.read() != -1) }
                            val output = socket.getOutputStream().bufferedWriter()
                            output.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n")
                            output.flush()
                            Thread.sleep(460)
                            answer.chunked(3).forEach {
                                output.write("data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":${JSONObject.quote(it)}}}]}\n\n")
                                output.flush()
                                Thread.sleep(34)
                            }
                            output.write("data: [DONE]\n\n")
                            output.flush()
                        }
                    }
                    ui.click("Send message")
                    stage = "stream"
                    fixture.get(32, TimeUnit.SECONDS)
                    stage = "finish"
                    ui.waitFor("last line", true) { it.text?.contains("Revisit the same spot") == true }
                }
                Thread.sleep(1200)
                report.putString("stream", "ORBIT_MOTION_PASS $stage")
            }
            finish(Activity.RESULT_OK, report)
        } catch (e: Exception) {
            report.putString("stream", "ORBIT_MOTION_FAIL $stage ${e.javaClass.simpleName} ${e.cause?.javaClass?.simpleName.orEmpty()}")
            finish(Activity.RESULT_CANCELED, report)
        } finally {
            pool.shutdownNow()
        }
    }
}
