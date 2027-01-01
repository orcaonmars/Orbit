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
    fun lectureResourceCopyUsesPlainCommasAndShortText() {
        for (folder in listOf("values", "values-zh-rCN")) {
            val xml = File("src/main/res/$folder/lecture_strings.xml").readText(Charsets.UTF_8)
            val messages = Regex("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
                .findAll(xml).map { it.groupValues[1] to it.groupValues[2] }.toList()
            assertTrue("Missing lecture resource strings in $folder", messages.size > 60)
            assertTrue("Middle dots in lecture strings in $folder", messages.none { '·' in it.second })
            assertTrue("Long lecture strings in $folder", messages.none { it.second.replace("\\", "").length > 120 })
        }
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

    /** Every text in strings.xml, plurals too, with its name. */
    private fun texts(folder: String): List<Pair<String, String>> {
        val xml = File("src/main/res/$folder/strings.xml").readText(Charsets.UTF_8)
        val single = Regex("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml).map { it.groupValues[1] to it.groupValues[2] }
        val plural = Regex("<plurals name=\"([^\"]+)\"[^>]*>(.*?)</plurals>", RegexOption.DOT_MATCHES_ALL).findAll(xml)
            .flatMap { group -> Regex("<item[^>]*>(.*?)</item>").findAll(group.groupValues[2]).map { group.groupValues[1] to it.groupValues[1] } }
        return (single + plural).toList().also { assertTrue("No texts in $folder", it.size > 1_000) }
    }

    /** One noun per idea: a provider runs models, and an assistant is a set of instructions. */
    @Test
    fun oneNounForEachIdea() {
        val old = Regex("\\b(services?|connections?|personas?)\\b", RegexOption.IGNORE_CASE)
        val inResources = texts("values").filter { (_, text) -> old.containsMatchIn(text) }
        assertTrue("Say provider, model, network or assistant: $inResources", inResources.isEmpty())
        // Sentences written in code. Lower-case notes to a model, protocol names and developer errors are not copy.
        val sentence = Regex("^\"[A-Z][^\"]* [^\"]*\"$")
        val inCode = literals().filter { (file, text) ->
            sentence.matches(text) && old.containsMatchIn(text.replace(Regex("\\$\\{.*"), "")) && file !in setOf("OlderCopy.kt", "CustomPersonaLibrary.kt", "LanHttpTransport.kt")
        }.toList()
        assertTrue("Say provider, model, network or assistant: $inCode", inCode.isEmpty())
    }

    @Test
    fun buttonsSayWhatTheyDo() {
        val offenders = texts("values").filter { (_, text) -> Regex("\\b(OK|Okay)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) }
        assertTrue("Use a verb, never OK: $offenders", offenders.isEmpty())
    }

    /** A longer explanation is one short sentence, with the rest in a "_details" text that OrbitNote folds away. */
    @Test
    fun longTextStandsBehindDetails() {
        val all = texts("values")
        val names = all.map { it.first }.toSet()
        val offenders = all.filter { (name, text) ->
            text.replace("\\", "").length > 120 && !(name.endsWith("_details") && name.removeSuffix("_details") in names)
        }.map { it.first }
        assertTrue("Over 120 characters: $offenders", offenders.isEmpty())
        val missing = names.filter { it.endsWith("_details") }.filterNot { name -> usedInCode.contains("R.string.$name") }
        assertTrue("Details that no screen shows: $missing", missing.isEmpty())
    }

    private val usedInCode by lazy {
        File("src/main/java").walkTopDown().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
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
