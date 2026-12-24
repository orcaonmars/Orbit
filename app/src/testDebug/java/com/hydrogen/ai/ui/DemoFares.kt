package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.ImageSheetComposer
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import java.io.File
import java.util.Locale
import kotlinx.coroutines.channels.Channel

/** 200 made-up train tickets. Three of them are the answer. */
internal object DemoFares {
    const val COUNT = 200
    const val QUESTION = "Which three train fares are cheapest?"
    const val ANSWER = "**Three lowest fares**\n\n1. **Lyon** · €17 · photo 37\n2. **Nice** · €21 · photo 98\n3. **Paris** · €26 · photo 164"
    const val QUESTION_ZH = "哪三张车票最便宜？"
    const val ANSWER_ZH = "**最便宜的三张**\n\n1. **里昂** · €17 · photo 37\n2. **尼斯** · €21 · photo 98\n3. **巴黎** · €26 · photo 164"

    private val picks = mapOf(37 to ("Lyon" to 17), 98 to ("Nice" to 21), 164 to ("Paris" to 26))
    private val cities = listOf("Annecy", "Milan", "Turin", "Dijon", "Basel", "Genoa")
    private val skies = listOf(
        Triple("#3f8f88", "#28665f", "#153d3a"), Triple("#c9603c", "#9c4526", "#5a2a22"), Triple("#3f7fb5", "#28598a", "#16334f")
    )

    /** Saves the tickets where the app keeps its own copies of photos. */
    fun photos(filesDir: File): List<AttachmentManifestItem> {
        val folder = File(filesDir, "hydrogen_attachments").apply { mkdirs() }
        return (1..COUNT).map { number ->
            val file = File(folder, "fare-$number.png")
            val ticket = ticket(number)
            file.outputStream().use { check(ticket.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            ticket.recycle()
            AttachmentManifestItem("fare-$number", file.name, "image/png", file.length(), file.toURI().toString())
        }
    }

    private fun ticket(number: Int): Bitmap {
        val (city, price) = picks[number] ?: (cities[number % cities.size] to 29 + number * 7 % 60)
        val (sky, far, near) = skies[number % skies.size]
        val bitmap = Bitmap.createBitmap(360, 480, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun ink(color: String) = paint.apply { this.color = Color.parseColor(color) }
        fun hills(color: String, vararg points: Int) = canvas.drawPath(Path().apply {
            moveTo(0f, 280f)
            for (at in points.indices step 2) lineTo(points[at].toFloat(), points[at + 1].toFloat())
            lineTo(360f, 280f)
            close()
        }, ink(color))
        fun words(text: String, x: Float, y: Float, size: Float, color: String, bold: Boolean = false, end: Boolean = false) {
            ink(color).textSize = size
            paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            paint.textAlign = if (end) Paint.Align.RIGHT else Paint.Align.LEFT
            canvas.drawText(text, x, y, paint)
        }
        canvas.drawColor(Color.parseColor(PAPER))
        canvas.drawRect(0f, 0f, 360f, 280f, ink(sky))
        canvas.drawCircle(180f, 110f, 42f, ink("#fde7ae"))
        hills(far, 0, 190, 60, 110, 120, 180, 190, 96, 260, 176, 310, 120, 360, 170)
        hills(near, 0, 236, 70, 172, 150, 232, 230, 164, 300, 226, 360, 190)
        canvas.drawRoundRect(-8f, 238f, 318f, 258f, 8f, 8f, ink(PAPER))
        for (window in 0 until 13) canvas.drawRoundRect(10f + window * 22, 243f, 24f + window * 22, 250f, 2f, 2f, ink(INK))
        words("RAIL / %03d".format(Locale.ROOT, number), 24f, 34f, 13f, PAPER)
        words(city, 24f, 340f, 46f, INK, bold = true)
        ink(sky).apply { strokeWidth = 2f; pathEffect = DashPathEffect(floatArrayOf(6f, 5f), 0f) }
        canvas.drawLine(24f, 366f, 336f, 366f, paint)
        paint.pathEffect = null
        words("ONE WAY", 24f, 410f, 15f, INK)
        words("13:05 · Direct", 24f, 436f, 17f, INK)
        words("€$price", 336f, 436f, 50f, INK, bold = true, end = true)
        return bitmap
    }

    private const val PAPER = "#fbefd9"
    private const val INK = "#2b2220"
}

/** Never opens a connection. It answers one request each time the demo calls [next]: the parts first, then the answer. */
internal class DemoFaresBackend(private val parts: Int, private val answer: String) : ChatBackend {
    private val steps = Channel<Unit>(Channel.UNLIMITED)
    private var sent = 0

    fun next() = check(steps.trySend(Unit).isSuccess)

    override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "Ready")

    override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
        onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
        steps.receive()
        return ChatDispatchResult.Success(if (++sent <= parts) "Fares noted." else answer, config.modelId, usedVision = true)
    }
}

/** The demo shows no grid, so each one is only stood in for by its first photo. */
internal object DemoSheets : ImageSheetComposer {
    override suspend fun compose(items: List<AttachmentManifestItem>, firstNumber: Int, onUnreadable: (String) -> Unit) =
        items.first().copy(id = "sheet-$firstNumber")
    override fun discard(item: AttachmentManifestItem) = Unit
}

/** Three made-up receipts, drawn as plain slips. */
internal object DemoReceipts {
    fun photos(filesDir: File, chinese: Boolean): List<AttachmentManifestItem> {
        val folder = File(filesDir, "hydrogen_attachments").apply { mkdirs() }
        val slips = if (chinese) listOf(Triple("海港咖啡", "6月3日", "¥42.50"), Triple("街角书店", "6月4日", "¥36.00"), Triple("车站出租", "6月4日", "¥58.00"))
            else listOf(Triple("Harbor Café", "3 June", "€17.50"), Triple("Corner Books", "4 June", "€6.25"), Triple("Station Taxi", "4 June", "€21.00"))
        return slips.mapIndexed { index, (shop, date, total) ->
            val picture = Bitmap.createBitmap(360, 480, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(picture).apply { drawColor(Color.parseColor("#8d8478")) }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#fbf8f1") }
            canvas.drawRect(36f, 24f, 324f, 456f, paint)
            fun words(text: String, y: Float, size: Float, bold: Boolean = false) {
                paint.color = Color.parseColor("#2b2220")
                paint.textSize = size
                paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                canvas.drawText(text, 60f, y, paint)
            }
            words(shop, 86f, 34f, bold = true)
            words(date, 124f, 22f)
            for (line in 0 until 5) {
                paint.color = Color.parseColor("#c9c2b6")
                canvas.drawRect(60f, 168f + line * 34, if (line % 2 == 0) 250f else 210f, 178f + line * 34, paint)
            }
            words(total, 416f, 48f, bold = true)
            val file = File(folder, "receipt-$index.png")
            file.outputStream().use { check(picture.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            picture.recycle()
            AttachmentManifestItem("receipt-$index", file.name, "image/png", file.length(), file.toURI().toString())
        }
    }
}
