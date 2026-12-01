package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.CodeFileName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit21FilenameDisplayContractAcceptanceTest {

    private val forbidden = listOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')

    @Test
    fun unicodeCommentLinesAboveTypeDoNotBlockAsciiTypeExtraction() {
        assertEquals(
            "Greeter.kt",
            CodeFileName.suggest("kotlin", "// Привет мир 🌍\nclass Greeter {}")
        )
        assertEquals(
            "CafeHelper.java",
            CodeFileName.suggest("java", "/** Café helper, ñandú edition */\npublic class CafeHelper {}")
        )
    }

    @Test
    fun unicodeStringLiteralsInsideTypeBodyDoNotChangeExtractedName() {
        val code = "object Labels {\n    val greeting = \"こんにちは\"\n    val farewell = \"До свидания\"\n}"
        assertEquals("Labels.kt", CodeFileName.suggest("kotlin", code))
    }

    @Test
    fun homoglyphAndEmojiLanguageTagsFallBackToPlainText() {
        val cyrillicO = "k\u043Etlin"
        assertEquals("txt", CodeFileName.extensionFor(cyrillicO))
        assertEquals("orbit-snippet.txt", CodeFileName.suggest(cyrillicO, "class Greeter {}"))
        assertEquals("txt", CodeFileName.extensionFor("kotlin🚀"))
        assertEquals("orbit-snippet-2.txt", CodeFileName.suggest("kotlin🚀", "class Greeter {}", index = 2))
    }

    @Test
    fun ideographicSpaceAroundUppercaseLanguageIsTrimmedBeforeMatching() {
        val tag = "\u3000JAVA\u3000"
        assertEquals("java", CodeFileName.extensionFor(tag))
        assertEquals("Main.java", CodeFileName.suggest(tag, "public class Main {}"))
    }

    @Test
    fun nonAsciiTypeNamesAlwaysProduceSafeOrdinaryFilenames() {
        val cases = listOf(
            Triple("kotlin", "class Привет\nclass Helper", "kt"),
            Triple("java", "public class Café {}", "java"),
            Triple("kotlin", "class 日本語", "kt"),
            Triple("kt", "data class Ñandú(val x: Int)", "kt"),
            Triple("kts", "object Ωmega", "kts")
        )
        for ((lang, code, ext) in cases) {
            val result = CodeFileName.suggest(lang, code)
            val base = result.substringBeforeLast('.')
            assertEquals("Extension for '$code'", ext, result.substringAfterLast('.'))
            assertFalse("Blank base for '$code'", base.isBlank())
            assertTrue("Base too long for '$code'", base.length <= CodeFileName.MAX_BASE_LENGTH)
            assertFalse("Whitespace in '$result'", result.any { it.isWhitespace() })
            for (ch in forbidden) {
                assertFalse("Result '$result' contains '$ch'", ch in result)
            }
        }
    }

    @Test
    fun firstTopLevelTypeWinsOverLaterTypes() {
        val code = "// Übersicht\nclass First {}\n\nclass Second {}\nobject Third"
        assertEquals("First.kt", CodeFileName.suggest("kotlin", code))
    }

    @Test
    fun digitsAndUnderscoresInTypeNameArePreservedVerbatim() {
        assertEquals("Http2_Client.kt", CodeFileName.suggest("kotlin", "class Http2_Client {}"))
        assertEquals("V8_Engine_3.java", CodeFileName.suggest("java", "public final class V8_Engine_3 {}"))
    }

    @Test
    fun tabIndentedTypeWithInternalModifierIsExtracted() {
        assertEquals("Worker.kt", CodeFileName.suggest("kotlin", "\tinternal class Worker {\n}"))
    }

    @Test
    fun wordsMerelyStartingWithClassKeywordAreNotTreatedAsDeclarations() {
        val code = "classifier Fake\nval classic = 1\nobject Real {}"
        assertEquals("Real.kt", CodeFileName.suggest("kotlin", code))
    }

    @Test
    fun kotlinScriptKeepsExtractedNameWithKtsExtension() {
        assertEquals("kts", CodeFileName.extensionFor("kts"))
        assertEquals("Build.kts", CodeFileName.suggest("kts", "class Build {}"))
    }

    @Test
    fun multiBlockChatMessageProducesDistinctOrderedFilenames() {
        val blocks = listOf(
            Triple("kotlin", "// Übersicht\nclass ChatHelper {}", 1),
            Triple("python", "print('héllo')", 2),
            Triple("kotlin", "fun main() = println(\"ñ\")", 3),
            Triple("dockerfile", "FROM alpine", 4),
            Triple("json", "{\"名前\": 1}", 5)
        )
        val names = blocks.map { (lang, code, index) -> CodeFileName.suggest(lang, code, index) }
        assertEquals(
            listOf(
                "ChatHelper.kt",
                "orbit-snippet-2.py",
                "orbit-snippet-3.kt",
                "Dockerfile",
                "orbit-snippet-5.json"
            ),
            names
        )
        assertEquals(names.size, names.toSet().size)
    }
}
