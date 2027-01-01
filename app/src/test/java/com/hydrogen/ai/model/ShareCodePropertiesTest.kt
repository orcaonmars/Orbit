package com.hydrogen.ai.model

import java.util.Base64
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Random assistants and damaged codes. The seeds are fixed, so a failure can be run again. */
class ShareCodePropertiesTest {
    private val letters = listOf("a", "B", "9", " ", "\n", "\t", "\"", "\\", "é", "中", "🙂", "{", "}", ":", "<", "​")

    private fun words(random: Random, most: Int): String {
        val text = buildString { while (length < random.nextInt(most)) append(letters[random.nextInt(letters.size)]) }
        return ("x" + text).take(most).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }.trim()
    }

    private fun persona(random: Random) = SharedPersona(
        name = words(random, PersonaShareCodec.MAX_NAME),
        tagline = words(random, PersonaShareCodec.MAX_TAGLINE),
        greeting = words(random, PersonaShareCodec.MAX_GREETING),
        instructions = words(random, PersonaShareCodec.MAX_INSTRUCTIONS),
        starters = List(random.nextInt(PersonaShareCodec.MAX_STARTERS + 1)) {
            SharedStarter("Start $it", words(random, PersonaShareCodec.MAX_STARTER_HINT), words(random, PersonaShareCodec.MAX_STARTER_PROMPT))
        }
    )

    @Test fun everyCodeOrbitMakesCanBeReadBack() {
        val random = Random(8)
        repeat(2_000) { round ->
            val persona = persona(random)
            val code = PersonaShareCodec.encode(persona)
            val pasted = listOf(code, "Try this: `$code`.", "$code\n", "($code)")[random.nextInt(4)]
            assertEquals("round $round", PersonaShareCodec.validate(persona).getOrThrow(), PersonaShareCodec.decode(pasted).getOrThrow())
        }
    }

    @Test(timeout = 60_000) fun aDamagedCodeNeverThrowsOrBreaksALimit() {
        val random = Random(9)
        repeat(20_000) {
            val code = StringBuilder(PersonaShareCodec.encode(persona(random)))
            repeat(1 + random.nextInt(4)) {
                val at = random.nextInt(code.length)
                when (random.nextInt(4)) {
                    0 -> code.setCharAt(at, (32 + random.nextInt(95)).toChar())
                    1 -> code.setLength(at + 1)
                    2 -> code.insert(at, PersonaShareCodec.PREFIX)
                    else -> code.deleteCharAt(at)
                }
                if (code.isEmpty()) code.append('o')
            }
            val read = PersonaShareCodec.decode(code.toString()).getOrNull() ?: return@repeat
            assertEquals(read, PersonaShareCodec.validate(read).getOrThrow())
        }
    }

    @Test(timeout = 60_000) fun aDeeplyNestedCodeIsRefused() {
        fun code(json: String) = PersonaShareCodec.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
        for (open in listOf("[", "{\"a\":")) {
            val deep = open.repeat(17_000 / open.length)
            assertTrue(PersonaShareCodec.decode(code("{\"extra\":$deep")).isFailure)
            assertTrue(PersonaShareCodec.decode(code("{\"starters\":$deep")).isFailure)
        }
    }
}
