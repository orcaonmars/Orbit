package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.CodeFileName
import org.junit.Assert.assertEquals
import org.junit.Test

class Orbit21FilenameDisplayBoundaryAcceptanceTest {

    @Test
    fun emptyAndWhitespaceOnlyJvmCodeUsesIndexedFallback() {
        assertEquals("orbit-snippet.kt", CodeFileName.suggest("kotlin", ""))
        assertEquals("orbit-snippet-4.java", CodeFileName.suggest("java", "", 4))
        assertEquals("orbit-snippet.kts", CodeFileName.suggest("kts", "   \n\t\n"))
        assertEquals("orbit-snippet-2.kt", CodeFileName.suggest("kt", "\u3000\u3000", 2))
    }

    @Test
    fun declarationKeywordWithoutNameFallsBack() {
        val inputs = listOf("class", "object ", "interface\n", "class {", "data class (", "class\n{")
        for (code in inputs) {
            assertEquals("Input: $code", "orbit-snippet.kt", CodeFileName.suggest("kotlin", code))
        }
    }

    @Test
    fun extremeIndexValuesProduceBoundedFallbackNames() {
        assertEquals(
            "orbit-snippet-2147483647.py",
            CodeFileName.suggest("python", "print(1)", Int.MAX_VALUE)
        )
        assertEquals("orbit-snippet.kt", CodeFileName.suggest("kotlin", "", Int.MIN_VALUE))
        assertEquals("orbit-snippet.kt", CodeFileName.suggest("kotlin", "", -1))
        assertEquals(
            "orbit-snippet-2147483647.kt",
            CodeFileName.suggest("kotlin", "class NUL", Int.MAX_VALUE)
        )
    }

    @Test
    fun extractedTypeNameIgnoresIndexSuffix() {
        assertEquals("Foo.kt", CodeFileName.suggest("kotlin", "class Foo", 7))
        assertEquals("Main.java", CodeFileName.suggest("java", "public class Main", Int.MAX_VALUE))
    }

    @Test
    fun typeExtractionIsLimitedToKotlinAndJavaLanguageTags() {
        assertEquals(
            "orbit-snippet-2.swift",
            CodeFileName.suggest("swift", "class Fa\u00e7ade {}\nclass Plain {}", 2)
        )
        assertEquals("orbit-snippet.cs", CodeFileName.suggest("csharp", "class Program {}"))
        assertEquals(
            "orbit-snippet.py",
            CodeFileName.suggest("python", "class \u65e5\u672c:\n    pass")
        )
        assertEquals("orbit-snippet.dart", CodeFileName.suggest("dart", "class Widget {}"))
        assertEquals("orbit-snippet.txt", CodeFileName.suggest("scala", "class Foo"))
    }

    @Test
    fun nameExactlyAtMaxBaseLengthIsKeptAndLongerNamesAreCut() {
        val name60 = "A" + "b".repeat(CodeFileName.MAX_BASE_LENGTH - 1)
        assertEquals("$name60.kt", CodeFileName.suggest("kotlin", "class $name60"))
        assertEquals("$name60.kt", CodeFileName.suggest("kotlin", "class ${name60}C"))

        val extreme = "Z" + "y".repeat(9_999)
        val expectedBase = "Z" + "y".repeat(CodeFileName.MAX_BASE_LENGTH - 1)
        assertEquals("$expectedBase.kt", CodeFileName.suggest("kotlin", "class $extreme {}"))
    }

    @Test
    fun reservedDeviceNameCheckRequiresExactWholeNameMatch() {
        for (name in listOf("CONSOLE", "NULL", "AUXILIARY", "CON_", "PRN2")) {
            assertEquals("Name: $name", "$name.kt", CodeFileName.suggest("kotlin", "class $name", 3))
        }
    }

    @Test
    fun softModifiersBeforeDeclarationAreConsumed() {
        assertEquals("Color.kt", CodeFileName.suggest("kotlin", "enum class Color {"))
        assertEquals("Marker.kt", CodeFileName.suggest("kotlin", "annotation class Marker"))
        assertEquals("Platform.kt", CodeFileName.suggest("kotlin", "expect object Platform"))
        assertEquals("Base.kt", CodeFileName.suggest("kotlin", "actual abstract class Base"))
        assertEquals("Greeter.java", CodeFileName.suggest("java", "public interface Greeter {"))
        assertEquals("Shape.java", CodeFileName.suggest("java", "public abstract class Shape {}"))
    }

    @Test
    fun unicodeLineTerminatorsStartNewDeclarationLines() {
        assertEquals("Alpha.kt", CodeFileName.suggest("kotlin", "// \u6ce8\u91ca\u2028class Alpha"))
        assertEquals("Beta.kt", CodeFileName.suggest("kotlin", "/* x */\u2029object Beta"))
        assertEquals("Gamma.kt", CodeFileName.suggest("kotlin", "val v = 1\u0085interface Gamma"))
        assertEquals("Delta.kt", CodeFileName.suggest("kotlin", "// h\r\nclass Delta\r\n"))
        assertEquals("Epsilon.kt", CodeFileName.suggest("kotlin", "class Epsilon\u2028fun x() {}"))
    }

    @Test
    fun symbolsEmojiAndCombiningMarksGluedToNameNeverReachFilename() {
        assertEquals("orbit-snippet.kt", CodeFileName.suggest("kotlin", "class Price\u20ac"))
        assertEquals("orbit-snippet.kt", CodeFileName.suggest("kotlin", "class Rocket\uD83D\uDE80"))
        assertEquals("orbit-snippet.kt", CodeFileName.suggest("kotlin", "class Cafe\u0301"))
        assertEquals("Ledger.kt", CodeFileName.suggest("kotlin", "class Price\u20ac\nclass Ledger"))
    }
}
