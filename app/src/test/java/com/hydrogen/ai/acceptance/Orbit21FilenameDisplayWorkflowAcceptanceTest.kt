package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.CodeFileName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit21FilenameDisplayWorkflowAcceptanceTest {

    private val forbiddenChars = setOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')

    @Test
    fun suggestedExtensionAgreesWithExtensionForAcrossJvmAliasesWithUnicodeBody() {
        val code = "class Receipt {\n    val label = \"合計 €\"\n}"
        for (language in listOf("kotlin", "kt", "kts", "java", " Java ", "KTS")) {
            val expected = "Receipt." + CodeFileName.extensionFor(language)
            assertEquals("Failed for '$language'", expected, CodeFileName.suggest(language, code))
        }
    }

    @Test
    fun dockerfileTagIgnoresUnicodeAndAsciiTypeDeclarationsAndIndex() {
        val code = "class Caf\u00E9\nclass Helper {}"
        assertEquals("", CodeFileName.extensionFor("DOCKERFILE"))
        assertEquals("Dockerfile", CodeFileName.suggest("dockerfile", code, index = 5))
        assertEquals("Dockerfile", CodeFileName.suggest(" Dockerfile ", code))
    }

    @Test
    fun nonBreakingSpaceBetweenKeywordAndNameIsNotADeclarationSeparator() {
        assertEquals(
            "orbit-snippet-3.kt",
            CodeFileName.suggest("kotlin", "class\u00A0Draft {}", index = 3)
        )
        assertEquals(
            "Invoice.kt",
            CodeFileName.suggest("kotlin", "class\u00A0Draft {}\nclass Invoice {}")
        )
    }

    @Test
    fun nonBreakingSpaceAfterNameDoesNotTerminateTypeName() {
        val result = CodeFileName.suggest("java", "public class Invoice\u00A0{}", index = 2)
        assertEquals("orbit-snippet-2.java", result)
        assertFalse(result.contains('\u00A0'))
    }

    @Test
    fun semicolonAndCommaEndAsciiTypeNamesBeforeUnicodeComments() {
        assertEquals("Ledger.kt", CodeFileName.suggest("kotlin", "class Ledger; // 帳簿"))
        assertEquals("Token.kt", CodeFileName.suggest("kt", "object Token;"))
        assertEquals("Holder.java", CodeFileName.suggest("java", "final class Holder; // 保持"))
        assertEquals("Pair.kt", CodeFileName.suggest("kotlin", "class Pair, Triple // 組"))
    }

    @Test
    fun asciiPrefixBeforeAccentedLetterIsNeverEmittedAsTruncatedName() {
        val cases = listOf(
            Triple("java", "public class Caf\u00E9 {}", "Caf.java") to "Caf\u00E9.java",
            Triple("kotlin", "class Stra\u00DFe", "Stra.kt") to "Stra\u00DFe.kt",
            Triple("kotlin", "class Na\u00EFve2 {}", "Na.kt") to "Na\u00EFve2.kt"
        )
        for ((input, fullName) in cases) {
            val (language, code, truncated) = input
            val ext = CodeFileName.extensionFor(language)
            val result = CodeFileName.suggest(language, code)
            assertNotEquals("Truncated name for '$code'", truncated, result)
            assertTrue(
                "Unexpected '$result' for '$code'",
                result == fullName || result == "${CodeFileName.FALLBACK_BASE}.$ext"
            )
            assertFalse(result.any { it in forbiddenChars })
        }
    }

    @Test
    fun cyrillicHomoglyphKeywordsAreNotTreatedAsDeclarations() {
        // U+0441 is Cyrillic small es, U+0435 is Cyrillic small ie.
        assertEquals(
            "Real.kt",
            CodeFileName.suggest("kotlin", "\u0441lass Spoof {}\nclass Real {}")
        )
        assertEquals(
            "orbit-snippet-4.kt",
            CodeFileName.suggest("kotlin", "obj\u0435ct Fake", index = 4)
        )
        assertEquals(
            "orbit-snippet.java",
            CodeFileName.suggest("java", "public \u0441lass Spoof {}")
        )
    }

    @Test
    fun unicodeTextAfterNameDelimiterDoesNotAffectExtractedName() {
        assertEquals("Box.kt", CodeFileName.suggest("kotlin", "class Box<\u00DCnit>"))
        assertEquals("Point.kt", CodeFileName.suggest("kotlin", "data class Point(val gr\u00F6\u00DFe: Int)"))
        assertEquals("Wallet.kt", CodeFileName.suggest("kotlin", "class Wallet : W\u00E4hrung()"))
        assertEquals("Menu.java", CodeFileName.suggest("java", "public class Menu{ String s = \"菜单\"; }"))
    }
}
