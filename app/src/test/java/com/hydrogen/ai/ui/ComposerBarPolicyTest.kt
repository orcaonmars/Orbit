package com.hydrogen.ai.ui

import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertTrue
import org.junit.Test

/** Static regression guard for ComposerBar Pagoda tokens, focus, 48dp touch targets and reduced motion. */
class ComposerBarPolicyTest {
    private val chatScreen = Paths.get("src/main/java/com/hydrogen/ai/ui/ChatScreen.kt")
    private fun source(): String = String(Files.readAllBytes(chatScreen), Charsets.UTF_8)

    @Test fun composerTracksFocusAndRespectsReducedMotion() {
        val src = source()
        // The border animates through the shared motion tokens, whose durations drop to zero under reduced motion.
        assertTrue(Regex("""animationSpec = motion\.tap\(\),\s+label = "composer-border"""").containsMatchIn(src))
        assertTrue(src.contains("var composerFocused by remember { mutableStateOf(false) }"))
        assertTrue(src.contains(".onFocusChanged { composerFocused = it.isFocused }"))
        assertTrue(src.contains("label = \"composer-border\""))
    }

    @Test fun composerEnforcesAccessibleTouchTargetsAndProminentAction() {
        val src = source()
        val composerStart = src.indexOf("internal fun ComposerBar(")
        val stagedStart = src.indexOf("private fun StagedPhoto(")
        assertTrue(composerStart >= 0 && stagedStart > composerStart)
        val composerSection = src.substring(composerStart, stagedStart)
        assertTrue(composerSection.contains(".minimumInteractiveComponentSize()"))
        assertTrue(composerSection.contains("size = 44.dp"))
        val stagedSection = src.substring(stagedStart, (stagedStart + 1200).coerceAtMost(src.length))
        assertTrue(stagedSection.contains(".minimumInteractiveComponentSize()"))
    }

    @Test fun composerPreservesInsetsDictationEditingAndLargeFontAdaptation() {
        val src = source()
        val composerStart = src.indexOf("internal fun ComposerBar(")
        val stagedStart = src.indexOf("private fun StagedPhoto(")
        val composerSection = src.substring(composerStart, stagedStart)
        assertTrue(composerSection.contains(".navigationBarsPadding()"))
        assertTrue(composerSection.contains(".imePadding()"))
        // Controls only: the reminder about wrong answers is in first run and About.
        assertTrue(!composerSection.contains("ui_answers_can_be_wrong"))
        assertTrue(composerSection.contains("DictationToolbar("))
        assertTrue(composerSection.contains("onCancelEdit"))
        assertTrue(composerSection.contains("short && largeFont -> 1"))
        assertTrue(composerSection.contains("largeFont -> 3"))
        assertTrue(composerSection.contains("reverseScrolling = true"))
        assertTrue(!src.contains("CapFontScale("))
        assertTrue(composerSection.contains("ContextMeterRow(usage = contextUsage,"))
        assertTrue(composerSection.contains("The model lives in the header pill only"))
    }
}
