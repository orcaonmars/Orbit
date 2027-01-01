package com.hydrogen.ai.ui

import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.hydrogen.ai.ui.components.OrbitNotices
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/*
 * Every control on screen needs a name a screen reader can say.
 *
 * Use [createNamedComposeRule] in place of createComposeRule. It checks the whole screen each time
 * the test looks for something, and once more when the test ends, so the states a test already
 * walks through are covered without extra code. Icons beside text are fine: the control takes the
 * text as its name, and a second label would be read twice.
 *
 * Work a screen starts also goes on where the app would do it. By default it goes on in the thread that
 * loaded something, which can then change the screen while Compose is still drawing it for the first time.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
internal fun createNamedComposeRule(): ComposeContentTestRule = NamedContentRule(createComposeRule(StandardTestDispatcher()))

/** For tests that launch their own activity. */
internal fun createNamedEmptyComposeRule(): ComposeTestRule = NamedRule(createEmptyComposeRule())

/** What the newest waiting or visible notice says. */
internal fun latestNotice(): String? = OrbitNotices.waiting.value.lastOrNull()
    ?.let { it.text ?: RuntimeEnvironment.getApplication().getString(it.textId) }

/** Fails now if anything on [screen] can be pressed, switched, chosen or typed in but has no name. */
internal fun SemanticsNodeInteractionsProvider.assertEveryControlHasAName(screen: String) =
    failFor(unnamedControls().map { "$screen: $it" })

// Not OnLongClick: Material puts it alone on the box around a tooltip's control, which a screen reader skips.
private val controlKeys = listOf<SemanticsPropertyKey<*>>(
    SemanticsActions.OnClick, SemanticsActions.SetText, SemanticsActions.SetProgress,
    SemanticsProperties.ToggleableState, SemanticsProperties.Selected
)

// Links in a reply are read as part of its text, so Compose never hands them over as separate controls.
private fun SemanticsNode.isControl() = controlKeys.any { it in config } && SemanticsProperties.LinkTestMarker !in config

/**
 * A state such as "On", or a hint such as "Double tap to open", doesn't say what the control is.
 * Neither do the words someone typed or a "12 / 4000" count below them: a field needs a label that
 * stays once it is filled in.
 */
private fun SemanticsNode.name(): String {
    val field = SemanticsActions.SetText in config
    return (config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text })
        .filter { text -> text.any { it.isLetter() || !field && it.isDigit() } }.joinToString(" ")
}

private fun SemanticsNode.isHidden() =
    generateSequence(this) { it.parent }.any { SemanticsProperties.HideFromAccessibility in it.config }

/** Reads the merged tree, as a screen reader does: a control takes the words of what is inside it. */
internal fun SemanticsNodeInteractionsProvider.unnamedControls(): List<String> =
    onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = false)
        .flatMap { it.withDescendants() }
        .filter { it.isControl() && it.name().isEmpty() && !it.isHidden() }
        .map { it.describe() }

private fun SemanticsNode.withDescendants(): List<SemanticsNode> = listOf(this) + children.flatMap { it.withDescendants() }

private fun SemanticsNode.describe(): String {
    val parents = generateSequence(parent) { it.parent }.toList()
    val pane = parents.firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.PaneTitle) }
    val near = parents.firstNotNullOfOrNull { around ->
        around.withDescendants().map { it.name() }.filter(String::isNotEmpty).take(3).ifEmpty { null }
    }
    return listOfNotNull(
        "${config.getOrNull(SemanticsProperties.Role) ?: "control"} with no name",
        "at $boundsInRoot",
        "size $size",
        config.getOrNull(SemanticsProperties.TestTag)?.let { "tag \"$it\"" },
        config.getOrNull(SemanticsProperties.StateDescription)?.let { "state \"$it\"" },
        config.getOrNull(SemanticsActions.OnClick)?.label?.let { "action \"$it\"" },
        pane?.let { "in pane \"$it\"" },
        near?.let { "near ${it.joinToString { text -> "\"${text.take(60)}\"" }}" }
    ).joinToString(", ")
}

private fun failFor(problems: Collection<String>) {
    if (problems.isNotEmpty()) throw AssertionError(
        "A screen reader can't say what these do. Add a short contentDescription:\n" + problems.joinToString("\n") { "- $it" }
    )
}

private const val PATIENCE_MS = 60_000L

private open class NamedRule(private val rule: ComposeTestRule) : ComposeTestRule by rule {
    private val problems = linkedSetOf<String>()

    private fun look() { problems += rule.unnamedControls() }

    /*
     * A busy machine can need far longer than usual to draw a screen. The wait still ends the moment
     * the condition holds, so only a wait that was going to fail takes longer.
     */
    private fun patient(condition: () -> Boolean) = {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    override fun waitUntil(timeoutMillis: Long, condition: () -> Boolean) =
        rule.waitUntil(maxOf(timeoutMillis, PATIENCE_MS), patient(condition))

    override fun waitUntil(conditionDescription: String, timeoutMillis: Long, condition: () -> Boolean) =
        rule.waitUntil(conditionDescription, maxOf(timeoutMillis, PATIENCE_MS), patient(condition))

    override fun onNode(matcher: SemanticsMatcher, useUnmergedTree: Boolean): SemanticsNodeInteraction {
        look()
        return rule.onNode(matcher, useUnmergedTree)
    }

    override fun onAllNodes(matcher: SemanticsMatcher, useUnmergedTree: Boolean): SemanticsNodeInteractionCollection {
        look()
        return rule.onAllNodes(matcher, useUnmergedTree)
    }

    override fun apply(base: Statement, description: Description): Statement = rule.apply(object : Statement() {
        override fun evaluate() {
            val named = { failFor(problems.map { "${description.testClass.simpleName}.${description.methodName}: $it" }) }
            // The queue outlives a test's screen, so a message must not turn up in the next one.
            OrbitNotices.clear()
            try {
                base.evaluate()
                look()
            } catch (failure: Throwable) {
                runCatching(named).onFailure(failure::addSuppressed)
                throw failure
            }
            named()
        }
    }, description)
}

private class NamedContentRule(private val rule: ComposeContentTestRule) : NamedRule(rule), ComposeContentTestRule {
    override fun setContent(composable: @Composable () -> Unit) = rule.setContent(composable)
}
