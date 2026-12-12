package com.hydrogen.ai.demo

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.SharedPrefsRelayConfigStore
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.HydrogenDefaults
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.model.ReplyRequestProfile
import com.hydrogen.ai.model.WebSearchResult
import com.hydrogen.ai.model.WebSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

/**
 * Debug builds only (this file lives in src/debug, so release builds never contain it). Replaces the saved chats with
 * sample chats and generated receipt images, for the README screenshots:
 *
 *   adb shell am broadcast -n com.hydrogen.ai/.demo.DemoSeedReceiver -a com.hydrogen.ai.DEMO_SEED
 *
 * Every receipt, merchant and address here is invented. No personal photos are read or written.
 */
class DemoSeedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val now = System.currentTimeMillis()
                val dir = File(app.filesDir, "hydrogen_attachments").apply { mkdirs() }
                val receipts = (1..RECEIPT_COUNT).map { writeReceipt(dir, it, now) }
                FileConversationStore(File(app.filesDir, "hydrogen_chats"))
                    .saveConversations(DemoChats.build(now, receipts))
                // A local relay on the emulator's loopback counts as connected without a key. Nothing is sent
                // to it unless someone sends a message, and no credential is written.
                SharedPrefsRelayConfigStore(app).saveConfig(
                    RelayConfig(
                        route = ProviderRoute.GEMINI_HYDROGEN_RELAY,
                        baseUrl = "http://10.0.2.2:1234/v1",
                        modelId = HydrogenDefaults.PRIMARY_MODEL_ID
                    )
                )
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION = "com.hydrogen.ai.DEMO_SEED"
    }
}

private const val RECEIPT_COUNT = 8

private val MERCHANTS = listOf(
    "Harbor Cafe" to "Coffee and pastry",
    "Lantern Books" to "Books",
    "Corner Hardware" to "Tools and fixings",
    "Maple Bakery" to "Bread and lunch",
    "Riverside Pharmacy" to "Pharmacy",
    "Northline Fuel" to "Fuel",
    "Blue Door Diner" to "Dinner for two",
    "Parcel Post Office" to "Postage"
)

/** One generated receipt, drawn on a plain canvas. Returns the attachment the chat message will point at. */
private fun writeReceipt(dir: File, index: Int, now: Long): AttachmentManifestItem {
    val (merchant, item) = MERCHANTS[(index - 1) % MERCHANTS.size]
    val total = 4.25 + index * 3.1
    val width = 600
    val height = 900
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(Color.rgb(250, 248, 243))
    val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(40, 38, 34); textSize = 34f }
    val bold = Paint(ink).apply { textSize = 44f; isFakeBoldText = true }
    val faint = Paint(ink).apply { color = Color.rgb(140, 132, 120); textSize = 28f }
    canvas.drawText(merchant, 60f, 110f, bold)
    canvas.drawText("Demo receipt $index of $RECEIPT_COUNT", 60f, 160f, faint)
    canvas.drawText(item, 60f, 260f, ink)
    canvas.drawText("1 x ${"%.2f".format(total - 1.5)}", 60f, 320f, ink)
    canvas.drawText("Service and tax", 60f, 380f, ink)
    canvas.drawText("1.50", 430f, 380f, ink)
    canvas.drawText("Total  ${"%.2f".format(total)}", 60f, 500f, bold)
    canvas.drawText("Paid by card  ****0000", 60f, 580f, faint)
    canvas.drawText("Thank you for visiting", 60f, 800f, faint)

    val name = "demo-receipt-%02d.png".format(index)
    val file = File(dir, "demo-$index-$name")
    FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    bitmap.recycle()
    return AttachmentManifestItem(
        id = "demo-receipt-$index",
        displayName = name,
        mimeType = "image/png",
        sizeBytes = file.length(),
        localUri = file.toURI().toString()
    )
}

/** The three sample chats. Plain data: no network, no provider, no keys. */
private object DemoChats {
    fun build(now: Long, receipts: List<AttachmentManifestItem>): List<Conversation> = listOf(
        chat(
            id = "demo-trip",
            title = "Plan a five-day trip to Lisbon",
            now = now,
            user = "Plan a five-day trip to Lisbon for two in May. We have about 1,200 euros for hotel and food.",
            reply = """
                Here is a simple plan that keeps the budget in reach.

                **Day 1: Alfama.** Settle in, then walk the old streets and watch the sunset from a miradouro.
                **Day 2: Belem.** Tram 15 to the monastery and the riverside, then pastries at a local bakery.
                **Day 3: Sintra.** Take the train in the morning, then the palace gardens. Back in the evening.
                **Day 4: Baixa and Chiado.** Shops, a long lunch and the old cafes.
                **Day 5: Free time.** Pick a viewpoint or a beach day, then fly home.

                For the budget, a guesthouse in Mouraria or Graca keeps the hotel near 600 euros for four nights, and
                a daily food budget of about 35 euros for two covers most meals.
            """.trimIndent()
        ),
        chat(
            id = "demo-receipts",
            title = "Total my receipts",
            now = now - 60_000,
            user = "Here are my receipts from June. Total them by category.",
            userAttachments = receipts,
            reply = """
                Here is a summary of the eight receipts.

                | Category | Receipts | Total |
                | --- | --- | --- |
                | Food and drink | 3 | 49.95 |
                | Household and health | 2 | 33.30 |
                | Travel and fuel | 1 | 22.85 |
                | Other | 2 | 39.50 |
                | **All receipts** | **8** | **145.60** |

                The largest single receipt is Parcel Post Office at 29.05.
            """.trimIndent()
        ),
        chat(
            id = "demo-code",
            title = "Why does my loop print twice?",
            now = now - 120_000,
            user = "My loop prints every name twice. Why?\n\n```kotlin\nval names = listOf(\"Ana\", \"Ben\")\nfor (name in names) {\n    println(name)\n    names.forEach { println(name) }\n}\n```",
            reply = """
                The inner `forEach` runs once for every name, and it prints the current name again. Remove it and keep
                one line in the loop:

                ```kotlin
                val names = listOf("Ana", "Ben")
                for (name in names) {
                    println(name)
                }
                ```

                The output is now `Ana` and `Ben`, one line each.
            """.trimIndent()
        )
    )

    private fun chat(
        id: String,
        title: String,
        now: Long,
        user: String,
        reply: String,
        userAttachments: List<AttachmentManifestItem> = emptyList(),
        webSources: List<WebSource> = emptyList()
    ): Conversation {
        // The sources list only shows for replies whose request had web search on.
        val profile = if (webSources.isEmpty()) null else ReplyRequestProfile(
            route = ProviderRoute.GEMINI_HYDROGEN_RELAY,
            endpointFingerprint = "demo",
            requestedModel = HydrogenDefaults.PRIMARY_MODEL_ID,
            providerLabel = "Demo",
            reasoningMode = ReasoningMode.AUTO,
            webSearchEnabled = true
        )
        val userMessage = ChatMessage(
            id = "$id-user",
            correlationId = "$id-turn",
            role = MessageRole.USER,
            content = user,
            createdAtEpochMs = now,
            status = MessageStatus.COMPLETED,
            attachments = userAttachments
        )
        val answer = ChatMessage(
            id = "$id-reply",
            correlationId = "$id-turn",
            role = MessageRole.ASSISTANT,
            content = reply,
            createdAtEpochMs = now + 1_000,
            modelId = HydrogenDefaults.PRIMARY_MODEL_ID,
            status = MessageStatus.COMPLETED,
            turnMetadata = if (webSources.isEmpty()) null
            else GeminiTurnMetadata(webSearch = WebSearchResult(sources = webSources)),
            requestProfile = profile
        )
        return Conversation(
            id = id,
            title = title,
            createdAtEpochMs = now,
            updatedAtEpochMs = now + 1_000,
            messages = listOf(userMessage, answer)
        )
    }
}
