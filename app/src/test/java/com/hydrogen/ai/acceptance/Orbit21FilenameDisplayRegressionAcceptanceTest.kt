package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.CodeFileName
import org.junit.Assert.assertEquals
import org.junit.Test

class Orbit21FilenameDisplayRegressionAcceptanceTest {

    @Test
    fun constructorGenericAndSupertypeDelimitersEndNameBeforeUnicodeContent() {
        assertEquals("User.kt", CodeFileName.suggest("kotlin", "data class User(val \u0438\u043c\u044f: String)"))
        assertEquals("Box.kt", CodeFileName.suggest("kotlin", "class Box<\u0422>(val item: \u0422)"))
        assertEquals("Impl.kt", CodeFileName.suggest("kotlin", "class Impl: \u0420\u0435\u043f\u043e\u0437\u0438\u0442\u043e\u0440\u0438\u0439"))
        assertEquals("Pair.java", CodeFileName.suggest("java", "public class Pair<\u0410, \u0411> {}"))
    }

    @Test
    fun byteOrderMarkNeverReachesFilename() {
        assertEquals("orbit-snippet.kt", CodeFileName.suggest("kotlin", "\uFEFFclass Main {}"))
        assertEquals("orbit-snippet-2.java", CodeFileName.suggest("java", "\uFEFFpublic class Main {}", index = 2))
        assertEquals(
            "Menu.java",
            CodeFileName.suggest("java", "\uFEFFpackage com.example.caf\u00e9;\n\nimport java.util.List;\n\npublic class Menu {}")
        )
    }

    @Test
    fun unicodeSpaceIndentationBeforeKeywordSkipsThatLine() {
        val code = "\u00A0class First\n\u3000class Second\n\u2003class Third\n\tclass Fourth {}"
        assertEquals("Fourth.kt", CodeFileName.suggest("kotlin", code))
        assertEquals("orbit-snippet-4.kt", CodeFileName.suggest("kotlin", "\u00A0class Only {}", index = 4))
    }

    @Test
    fun crlfLineEndingsWithUnicodeCommentsStillExtractType() {
        val javaCode = "// \u30b3\u30e1\u30f3\u30c8\r\n/* \u8aac\u660e */\r\npublic class Windows {\r\n}\r\n"
        assertEquals("Windows.java", CodeFileName.suggest("java", javaCode))
        assertEquals("Uni.kt", CodeFileName.suggest("kotlin", "// \u00fcber\r\nclass Uni\r\n"))
    }

    @Test
    fun annotationLinesWithUnicodeArgumentsDoNotBlockNextDeclaration() {
        val code = "@file:JvmName(\"\u00dcnicode\")\n\n@Deprecated(\"\u0443\u0441\u0442\u0430\u0440\u0435\u043b\u043e\")\n@Suppress(\"\u540d\u524d\")\nclass Legacy {}"
        assertEquals("Legacy.kt", CodeFileName.suggest("kotlin", code))
    }

    @Test
    fun backtickQuotedNamesNeverReachFilename() {
        assertEquals(
            "Plain.kt",
            CodeFileName.suggest("kotlin", "class `\u041f\u0440\u0438\u0432\u0435\u0442 \u043c\u0438\u0440`\nclass Plain {}")
        )
        assertEquals("orbit-snippet-3.kt", CodeFileName.suggest("kotlin", "class `My Class` {}", index = 3))
    }

    @Test
    fun zeroWidthFormatCharactersAdjacentToNamePreventExtraction() {
        assertEquals("orbit-snippet.kt", CodeFileName.suggest("kotlin", "class \u200BHidden {}"))
        assertEquals("orbit-snippet.kt", CodeFileName.suggest("kotlin", "class Hidden\u200D {}"))
        assertEquals("Visible.kt", CodeFileName.suggest("kotlin", "class Hidden\u2060\nclass Visible {}"))
    }

    @Test
    fun dottedAndDotlessTurkishILanguageTagsAreNotKotlin() {
        assertEquals("txt", CodeFileName.extensionFor("KOTL\u0130N"))
        assertEquals("orbit-snippet.txt", CodeFileName.suggest("KOTL\u0130N", "class Main"))
        assertEquals("txt", CodeFileName.extensionFor("kotl\u0131n"))
        assertEquals("orbit-snippet-2.txt", CodeFileName.suggest("kotl\u0131n", "class Main", index = 2))
        assertEquals("Main.kt", CodeFileName.suggest("KOTLIN", "class Main"))
    }

    @Test
    fun underscoreAtTruncationBoundaryIsKept() {
        val name = "A".repeat(59) + "_Tail"
        val expectedBase = "A".repeat(59) + "_"
        assertEquals("$expectedBase.kt", CodeFileName.suggest("kotlin", "class $name {}"))
    }
}
