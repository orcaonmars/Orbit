package com.hydrogen.ai.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Orbit's copy rules (docs/ORBIT_DESIGN.md): visible text joins details with plain commas, never with a middle dot
 * except in the telemetry line under the newest reply, and never ends a link or button with an arrow. Comments are skipped; only string literals are checked.
 */
class CopyRulesSourceTest {
    private val roots = listOf(
        "src/main/java/com/hydrogen/ai/ui", "src/main/java/com/hydrogen/ai/model", "src/main/java/com/hydrogen/ai/network",
        "src/main/java/com/hydrogen/ai/desktop"
    )
    private val literal = Regex("\"([^\"\\\\\\n]|\\\\.)*\"")

    private fun literals(): Sequence<Pair<String, String>> = roots.asSequence()
        .flatMap { File(it).walkTopDown().filter { f -> f.isFile && f.extension == "kt" } }
        .flatMap { file ->
            file.readLines(Charsets.UTF_8).asSequence()
                .filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }
                .flatMap { line -> literal.findAll(line).map { file.name to it.value } }
        }

    @Test
    fun visibleStringsUseNoMiddleDots() {
        val offenders = literals().filter { (file, s) -> s.contains('·') && file != "ReplyTelemetry.kt" }.toList()
        assertTrue("Middle dots in visible strings: $offenders", offenders.isEmpty())
    }

    @Test
    fun visibleStringsUseNoArrowLinks() {
        val offenders = literals().filter { (_, s) -> s.contains('→') }.toList()
        assertTrue("Arrow links in visible strings: $offenders", offenders.isEmpty())
    }

    /** Error text must name screens and buttons as they are labeled now, or the user cannot follow it. */
    @Test
    fun visibleStringsUseCurrentScreenNames() {
        val stale = listOf("Models & API keys", "Load models", "Privacy & data")
        val offenders = literals().filter { (_, s) -> stale.any { s.contains(it) } }.toList()
        assertTrue("Old screen or button names in visible strings: $offenders", offenders.isEmpty())
    }

    @Test
    fun screensDoNotShipUnfinishedCopy() {
        val unfinished = listOf("coming soon", "work in progress", "under construction", "not implemented",
            "preview only", "lorem ipsum")
        val resources = File("src/main/res").walkTopDown()
            .filter { it.isFile && it.name == "strings.xml" }
            .flatMap { file -> file.readLines().asSequence().map { file.name to it } }
        val messages = (literals() + resources).toList()
        assertTrue("Missing application sources", messages.any { it.first == "ChatScreen.kt" })
        assertTrue("Missing string resources", messages.any { it.first == "strings.xml" })
        val offenders = messages.filter { (_, text) -> unfinished.any { text.contains(it, ignoreCase = true) } }
        assertTrue("Unfinished copy: $offenders", offenders.isEmpty())
    }
}
