package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeExportSnapshotCaptureTest {

    private fun block(language: String, code: String, closed: Boolean = true) =
        MdBlock.CodeBlock(language = language, code = code, closed = closed)

    @Test fun kotlinClassNamesTheFile() {
        val snapshot = CodeExportSnapshot.capture(block("kotlin", "data class User(val id: Int)\n"))
        assertEquals(CodeExportSnapshot("User.kt", "data class User(val id: Int)\n"), snapshot)
    }

    @Test fun javaPublicClassNamesTheFile() {
        val code = "public final class Main {\n  public static void main(String[] a) {}\n}"
        assertEquals("Main.java", CodeExportSnapshot.capture(block("java", code))?.fileName)
    }

    @Test fun unicodeClassNameIsKept() {
        assertEquals("Größe.kt", CodeExportSnapshot.capture(block("kotlin", "class Größe {}"))?.fileName)
    }

    @Test fun languagesWithoutTypeDetectionUseTheFallbackName() {
        assertEquals("orbit-snippet.py", CodeExportSnapshot.capture(block("python", "class A:\n    pass"))?.fileName)
        assertEquals("orbit-snippet.kt", CodeExportSnapshot.capture(block("kotlin", "fun main() {}"))?.fileName)
        assertEquals("orbit-snippet.txt", CodeExportSnapshot.capture(block("", "plain words"))?.fileName)
        assertEquals("orbit-snippet.txt", CodeExportSnapshot.capture(block("brainfreeze", "+++"))?.fileName)
    }

    @Test fun dockerfileKeepsItsConventionalName() {
        assertEquals("Dockerfile", CodeExportSnapshot.capture(block("Dockerfile", "FROM alpine"))?.fileName)
    }

    @Test fun reservedDeviceClassNameFallsBack() {
        assertEquals("orbit-snippet.kt", CodeExportSnapshot.capture(block("kotlin", "class CON {}"))?.fileName)
    }

    @Test fun codeIsKeptExactlyIncludingSurroundingWhitespace() {
        val code = "\n  print(\"hi\")  \n\n"
        assertEquals(code, CodeExportSnapshot.capture(block("python", code))?.code)
    }

    @Test fun whitespaceOnlyOrUnclosedBlocksAreNotCaptured() {
        assertNull(CodeExportSnapshot.capture(block("kotlin", "")))
        assertNull(CodeExportSnapshot.capture(block("kotlin", "\n\t  \n")))
        assertNull(CodeExportSnapshot.capture(block("kotlin", "class Open {}", closed = false)))
    }

    @Test fun headerStacksExactlyBelowTheScaledWidth() {
        assertFalse(ReplyLayoutPolicy.stackHeader(280f, 1f))
        assertTrue(ReplyLayoutPolicy.stackHeader(279.5f, 1f))
        assertFalse(ReplyLayoutPolicy.stackHeader(420f, 1.5f))
        assertTrue(ReplyLayoutPolicy.stackHeader(419f, 1.5f))
    }

    @Test fun smallFontScalesDoNotShrinkTheThreshold() {
        assertTrue(ReplyLayoutPolicy.stackHeader(279f, 0.85f))
        assertFalse(ReplyLayoutPolicy.stackHeader(280f, 0.5f))
        assertTrue(ReplyLayoutPolicy.stackHeader(0f, 0f))
    }
}
