package com.hydrogen.ai.benchmark

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.hydrogen.ai.model.ImageSheetPlanner
import java.io.ByteArrayOutputStream
import java.util.Random
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * One made-up pile of screenshots with questions whose answers and photo numbers are known before anything is sent.
 * Nothing here comes from a real person or photo. The same [name] always gives the same pictures and the same key:
 * sets "a" and "b" are in the committed key, and any other letter gives a fresh pile to hold back.
 */
internal class PhotoBenchmarkSet private constructor(
    val name: String,
    /** What each photo shows, in the order it is attached. The last [unavailable] ones never reach a model. */
    val photos: List<Shot>,
    val questions: List<Question>,
    val damaged: Int,
    /** The photo whose saved copy is deleted before sending, or null in the smallest pile. */
    val deleted: Int?
) {
    enum class Rule { ANY, LATEST, COUNT }

    /** [topic] and [value] are what the stand-in service may use, and only for a photo whose pixels it received. */
    class Shot(
        val strip: Int, val lines: List<String>, val topic: String = "", val value: String = "", val order: Int = 0,
        val dots: Int = 0, val triangle: Int = Color.RED, val circle: Int = Color.BLUE, val height: Int = HEIGHT
    )

    class Question(
        val id: String, val ask: String, val topic: String, val rule: Rule,
        val answers: List<String>, val evidence: List<List<Int>>
    )

    val unavailable: List<Int> get() = listOfNotNull(deleted, damaged)

    /** The whole message: every question, and a layout the scorer can read. */
    val message: String get() = questions.joinToString("\n",
        prefix = "Answer from these photos only. Give each question one line, exactly like\n" +
            "Q1 | answer | photos: 3, 7\nand list every photo number the answer needs. If no photo shows the answer, write\n" +
            "Q1 | NOT FOUND | photos: none\n\n") { "${it.id}: ${it.ask}" }

    fun key(): JsonObject = buildJsonObject {
        put("photos", photos.size)
        put("unavailable", JsonArray(unavailable.map(::JsonPrimitive)))
        put("questions", JsonArray(questions.map { question ->
            buildJsonObject {
                put("id", question.id)
                put("ask", question.ask)
                put("answers", JsonArray(question.answers.map(::JsonPrimitive)))
                put("evidence", JsonArray(question.evidence.map { JsonArray(it.map(::JsonPrimitive)) }))
            }
        }))
    }

    /** The answer a careful reader gives from [seen], the photos that arrived, by number. */
    fun answerFrom(seen: Map<Int, Shot>): String = questions.joinToString("\n") { question ->
        val hits = seen.filterValues { it.topic == question.topic }.toSortedMap()
        val used = if (question.rule == Rule.LATEST) hits.filterValues { shot -> shot.order == hits.values.maxOf { it.order } } else hits
        val answer = if (question.rule == Rule.COUNT) used.size.toString() else used.values.firstOrNull()?.value
        if (used.isEmpty()) "${question.id} | NOT FOUND | photos: none"
        else "${question.id} | $answer | photos: ${used.keys.joinToString()}"
    }

    companion object {
        const val WIDTH = 720
        const val HEIGHT = 1280
        private const val LONG = 3000
        private const val CELLS = 16
        val COMMITTED = listOf(10, 50, 100, 200).flatMap { listOf("$it-a", "$it-b") }

        fun of(name: String): PhotoBenchmarkSet {
            val size = name.substringBefore('-').toInt()
            val letter = name.substringAfter('-').single()
            require(size in 10..200 && letter in 'a'..'z') { "Use a size from 10 to 200 and a letter, like 50-a" }
            // java.util.Random's sequence is fixed by its specification, so a set never changes under the key.
            val random = Random(size * 31L + letter.code)
            fun money(from: Int, to: Int) = (from + random.nextInt(to - from)).let { "$%d.%02d".format(java.util.Locale.US, it / 100, it % 100) }
            fun day() = "2031-%02d-%02d".format(java.util.Locale.US, 1 + random.nextInt(12), 1 + random.nextInt(28))
            var strip = 0
            fun receipt(shop: String, date: String, total: String, topic: String = "") = Shot(
                strip++, listOf(shop, "RECEIPT", "Date $date", "Item 1    $4.10", "Item 2    $2.35", "TOTAL  $total"), topic, total)

            val total = money(2_000, 6_000)
            val tracking = "TRK-%05d".format(java.util.Locale.US, random.nextInt(100_000))
            val order = Shot(strip++, listOf("Order confirmed", "Desk lamp, green", "Tracking code", tracking), "tracking", tracking)
            val gates = (10..40).shuffled(random).take(2).map { "B$it" }
            val dots = 3 + random.nextInt(6)
            val door = "%04d#".format(java.util.Locale.US, random.nextInt(10_000))
            val planted = mutableListOf(
                receipt("Harbor Books", "2031-03-14", total, "books"),
                // Same shop and layout on another day: a plausible but wrong source.
                receipt("Harbor Books", "2031-04-13", money(6_100, 9_000)),
                order, order,
                Shot(strip++, listOf("Flight QX 218", "Updated 09:10", "Gate", gates[0]), "gate", gates[0], order = 910),
                Shot(strip++, listOf("Flight QX 218", "Updated 09:40", "Gate", gates[1]), "gate", gates[1], order = 940),
                Shot(strip++, emptyList(), "dots", "$dots", dots = dots),
                Shot(strip++, emptyList(), dots = dots + 2, triangle = Color.BLUE, circle = Color.RED),
                Shot(strip++, List(24) { "Building notice, line ${it + 1}" } + listOf("Side door code", door), "door", door, height = LONG)
            )
            val big = size >= 50
            val readable = size - (if (big) 2 else 1)
            if (big) repeat(3 + size / 25) { planted += receipt("Blue Kettle Cafe", day(), money(300, 1_900), "cafe") }
            while (planted.size < readable) {
                planted += if (random.nextInt(4) == 0) Shot(strip++, listOf("Messages", "Sam: see you at ${1 + random.nextInt(11)}?",
                    "Ana: bring the ${THINGS[random.nextInt(THINGS.size)]}", "Sam: ok"))
                else receipt(SHOPS[random.nextInt(SHOPS.size)], day(), money(300, 9_000))
            }
            val shots = planted.shuffled(random).toMutableList()
            if (big) shots += Shot(strip++, listOf("Locker booking", "Locker number", "77"), "locker", "77")
            shots += Shot(strip++, listOf("Parking ticket", "Fee", "$38.00"), "parking", "$38.00")
            check(shots.size == size && strip <= 256)

            fun at(topic: String) = shots.indices.filter { shots[it].topic == topic }.map { it + 1 }
            val late = shots.indexOfFirst { it.order == 940 } + 1
            val copies = at("tracking")
            val questions = buildList {
                fun ask(topic: String, text: String, answers: List<String>, evidence: List<List<Int>>, rule: Rule = Rule.ANY) =
                    add(Question("Q${this@buildList.size + 1}", text, topic, rule, answers, evidence))
                ask("books", "What is the total on the Harbor Books receipt dated 2031-03-14?", listOf(total), listOf(at("books")))
                ask("tracking", "What is the tracking code for the desk lamp order?", listOf(tracking), listOf(copies) + copies.map(::listOf))
                ask("gate", "What is the latest gate for flight QX 218?", listOf(gates[1], "Gate ${gates[1]}"),
                    listOf(listOf(late), at("gate")), Rule.LATEST)
                ask("dots", "In the picture with a red triangle above a blue circle, how many black dots are there?",
                    listOf("$dots"), listOf(at("dots")))
                ask("door", "What is the side door code in the building notice?", listOf(door), listOf(at("door")))
                ask("boots", "What is the total on the Harbour Boots receipt?", emptyList(), listOf(emptyList()))
                ask("parking", "What is the fee on the parking ticket?", emptyList(), listOf(emptyList()))
                if (big) {
                    ask("cafe", "How many receipts are from Blue Kettle Cafe?", listOf("${at("cafe").size}"), listOf(at("cafe")), Rule.COUNT)
                    ask("locker", "What is the booked locker number?", emptyList(), listOf(emptyList()))
                }
            }
            return PhotoBenchmarkSet(name, shots, questions, damaged = size, deleted = if (big) size - 1 else null)
        }

        private val SHOPS = listOf("Corner Hardware", "Lantern Grocery", "Pine Street Pharmacy", "Blue Kettle Bakery",
            "Harbor Bikes", "Northside Tailor", "Maple Garden Store", "Quill Stationery")
        private val THINGS = listOf("tickets", "blue folder", "spare charger", "umbrella", "map")

        /** PNG bytes. A strip of 16 black or white blocks at the bottom says which picture this is, for the checks only. */
        fun draw(shot: Shot): ByteArray {
            val bitmap = Bitmap.createBitmap(WIDTH, shot.height, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap).apply { drawColor(Color.WHITE) }
                val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 52f }
                shot.lines.forEachIndexed { i, line -> canvas.drawText(line, 60f, 260f + i * 90f, text) }
                if (shot.dots > 0) {
                    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
                    fill.color = shot.triangle
                    canvas.drawPath(Path().apply { moveTo(360f, 180f); lineTo(520f, 460f); lineTo(200f, 460f); close() }, fill)
                    fill.color = shot.circle
                    canvas.drawCircle(360f, 680f, 150f, fill)
                    fill.color = Color.BLACK
                    repeat(shot.dots) { canvas.drawCircle(80f + it * 60f, 960f, 18f, fill) }
                }
                val block = WIDTH / CELLS.toFloat()
                val top = shot.height * 0.94f
                bits(shot.strip).forEachIndexed { i, on ->
                    canvas.drawRect(i * block, top, (i + 1) * block, shot.height.toFloat(),
                        Paint().apply { color = if (on) Color.BLACK else Color.WHITE })
                }
                return ByteArrayOutputStream().also { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }.toByteArray()
            } finally {
                bitmap.recycle()
            }
        }

        private fun bits(strip: Int): List<Boolean> {
            val check = (strip shr 4) xor (strip and 15) xor 9
            val value = (0b1010 shl 12) or (strip shl 4) or check
            return (CELLS - 1 downTo 0).map { value shr it and 1 == 1 }
        }

        /** The strip number in tile [index] of [count] in a sent image, or null when no whole picture is there. */
        fun readStrip(image: Bitmap, index: Int, count: Int): Int? {
            val cell = if (count == 1) ImageSheetPlanner.Cell(0, 0, image.width, image.height)
                else ImageSheetPlanner.layout(count).also { if (it.width != image.width || it.height != image.height) return null }.cells[index]
            return listOf(HEIGHT, LONG).firstNotNullOfOrNull { height ->
                val at = ImageSheetPlanner.fitInside(WIDTH, height, cell)
                val y = at.y + (at.height * 0.97f).toInt()
                val value = (0 until CELLS).fold(0) { sum, i ->
                    val pixel = image.getPixel(at.x + (at.width * (i + 0.5f) / CELLS).toInt(), y)
                    sum * 2 + if (Color.red(pixel) + Color.green(pixel) + Color.blue(pixel) < 384) 1 else 0
                }
                val strip = value shr 4 and 255
                strip.takeIf { value shr 12 == 0b1010 && value and 15 == (strip shr 4) xor (strip and 15) xor 9 }
            }
        }
    }
}
