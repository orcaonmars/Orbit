package com.hydrogen.ai.data

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pagoda writes nothing to logcat: errors go only to the on-device error log, after key redaction. Any app can
 * read its own crash buffer, and a bug report captures logcat, so a stray Log.d with a request body or key
 * would leak. This keeps production sources free of logging calls; tests and tools are not checked.
 */
class NoDeviceLoggingSourceTest {

    private val forbidden = listOf(
        Regex("""\bandroid\.util\.Log\b"""),
        Regex("""(?<![A-Za-z0-9_.])Log\.(v|d|i|w|e|wtf|println)\s*\("""),
        Regex("""\bprintStackTrace\s*\("""),
        Regex("""\bSystem\.(out|err)\b"""),
        Regex("""(?<![A-Za-z0-9_.])println\s*\("""),
        Regex("""(?<![A-Za-z0-9_.])print\s*\(""")
    )

    @Test
    fun productionSourcesNeverWriteToLogcat() {
        val root = listOf(File("src/main/java"), File("app/src/main/java")).firstOrNull { it.isDirectory }
        assertTrue("production sources not found from ${File(".").absolutePath}", root != null)
        val hits = root!!.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "java") }.flatMap { file ->
            file.readLines().mapIndexedNotNull { index, line ->
                val code = line.substringBefore("//")
                if (forbidden.any { it.containsMatchIn(code) }) "${file.relativeTo(root)}:${index + 1}: ${line.trim()}"
                else null
            }
        }.toList()
        assertTrue("Logging calls in production code:\n" + hits.joinToString("\n"), hits.isEmpty())
    }
}
