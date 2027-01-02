package com.hydrogen.ai.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Screens use Pagoda's own dialogs, fields, notices, indicators, choices and icon sizes. Only `ui/components` and `ui/theme` build on the stock ones. */
class SharedComponentsSourceTest {
    private val stock = mapOf(
        Regex("""\bAlertDialog\(""") to "OrbitDialog",
        Regex("""\bOutlinedTextField\(""") to "OrbitTextField or OrbitSearchField",
        Regex("""\bToast\.makeText""") to "OrbitNotices.show",
        Regex("""\bCircularProgressIndicator\(""") to "OrbitIndicator or OrbitProgressRing",
        Regex("""\.toggleable\(""") to "orbitToggle",
        Regex("""\.selectable\(""") to "orbitChoice",
        Regex("""\bFilterChip\(""") to "OrbitFilterChip",
        Regex("""(?<!\w)Switch\(""") to "OrbitSwitch",
        Regex("""(?<!\w)(?:Outlined|Elevated|FilledTonal)?Button\(""") to "OrbitButton",
        Regex("""\bwidth\.sheet\b""") to "OrbitPanel",
        Regex("""\bperformHapticFeedback\(""") to "OrbitHaptics"
    )
    private val icon = Regex("""(?<![A-Za-z.])Icon\(""")
    private val rawSize = Regex("""\b(?:size|width|height|requiredSize)\([^()]*\d\.dp""")

    private val words = Regex("""(?<![A-Za-z.])Text\(""")
    private val stateColor = Regex("""\bcolor = (?:\w+\.)*(?:negative|error|warning)\b""")

    /** The call that starts at [open], up to its closing bracket. */
    private fun call(source: String, open: Int): String {
        var depth = 0
        for (i in open until source.length) {
            if (source[i] == '(') depth++
            if (source[i] == ')' && --depth == 0) return source.substring(open, i + 1)
        }
        return source.substring(open)
    }

    private fun problems(name: String, source: String): List<String> =
        stock.filterKeys { it.containsMatchIn(source) }.map { (rule, use) -> "$name: ${rule.find(source)!!.value} Use $use." } +
            icon.findAll(source).map { call(source, it.range.last) }.mapNotNull(rawSize::find)
                .map { "$name: Icon with ${it.value} Use OrbitTheme.icon." } +
            // A color alone says nothing to someone who can't see it. A red button label announces nothing, so it may.
            words.findAll(source).map { call(source, it.range.last) }.filter { "liveRegion" in it && stateColor.containsMatchIn(it) }
                .map { "$name: ${it.take(60)} Use OrbitProblem." }

    @Test fun screensUseTheSharedComponents() {
        val root = File("src/main/java/com/hydrogen/ai")
        val files = root.walkTopDown().filter { it.extension == "kt" }
            .filterNot { it.toRelativeString(root).replace('\\', '/').matches(Regex("ui/(components|theme)/.*")) }.toList()
        assertTrue("Missing sources", files.size > 100)
        assertEquals(emptyList<String>(), files.flatMap { problems(it.name, it.readText()) })
    }

    @Test fun eachRuleCatchesItsStockComponent() {
        val bad = listOf("AlertDialog(onDismissRequest = {})", "OutlinedTextField(value, {})", "Toast.makeText(context, text, 0).show()",
            "CircularProgressIndicator()", "Modifier.toggleable(on) {}", "Modifier.selectable(on) {}", "FilterChip(on, {}, {})", "Switch(on, null)", "Button(onClick = save) {", "OutlinedButton(cancel) {", "haptics.performHapticFeedback(HapticFeedbackType.LongPress)", "Icon(OrbitIcons.Add, null, Modifier.padding(space.s).size(18.dp))",
            "Surface(Modifier.widthIn(max = OrbitTheme.width.sheet))", "Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = OrbitTheme.colors.negative)")
        assertEquals(bad.map { 1 }, bad.map { problems("Sample.kt", it).size })
        assertEquals(emptyList<String>(), problems("Sample.kt", "OrbitDialog(a) OrbitTextField(b) OrbitIndicator(c) OrbitSwitch(on) onSwitch(e) OrbitButton(f) IconButton(g) TextButton(h) Icon(d, null, Modifier.size(OrbitTheme.icon.m))"))
    }
}
