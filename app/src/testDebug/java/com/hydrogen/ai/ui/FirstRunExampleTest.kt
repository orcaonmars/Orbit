package com.hydrogen.ai.ui

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class FirstRunExampleTest {
    @get:Rule val compose = createComposeRule()

    private val label = "Made-up example, included with the app. No AI was asked and nothing left this phone."

    private fun showFirstRun(temporary: Boolean = false) = compose.atLargeType {
        EmptyChatPlaceholder(configured = false, temporary = temporary,
            onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onUsePrompt = {})
    }

    @Test fun theExampleSaysItIsMadeUpAndEverySourceOpens() {
        showFirstRun()
        compose.onNodeWithText("See an example").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText(label).performScrollTo().assertIsDisplayed().assertTextFits()
        val shops = listOf("Riverside Café", "Corner Books", "Station Taxi")
        shops.forEachIndexed { index, shop ->
            compose.onNodeWithText("Open photo ${index + 1}").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
            compose.onNodeWithText(shop).performScrollTo().assertIsDisplayed().assertTextFits()
            // The label stays with the receipt, so a screenshot of it is not mistaken for a real one.
            compose.onNodeWithText(label).assertExists()
            compose.onNodeWithText("Back to the answer").performScrollTo().performClick()
        }
        compose.onNodeWithContentDescription("Close example").performClick()
        compose.onNodeWithText(label).assertDoesNotExist()
    }

    @Test fun aTemporaryChatHasNoExample() {
        showFirstRun(temporary = true)
        compose.onNodeWithText("See an example").assertDoesNotExist()
    }

    @Test fun closingReportsOnce() {
        val shown = mutableStateOf(true)
        var closed = 0
        compose.atLargeType { if (shown.value) FirstRunExample { closed++; shown.value = false } }
        compose.onNodeWithContentDescription("Close example").performClick()
        compose.runOnIdle { assertEquals(1, closed) }
    }

    @Test fun theAnswerMatchesItsReceiptsInBothLanguages() {
        val app: Application = RuntimeEnvironment.getApplication()
        fun amounts(text: String) = Regex("""\d+\.\d\d""").findAll(text).map { BigDecimal(it.value) }.toList()
        fun check() {
            val id = { name: String -> app.resources.getIdentifier("example_$name", "string", app.packageName) }
            val text = { name: String -> app.getString(id(name)) }
            val totals = listOf(1, 2).map { n ->
                val total = amounts(text("receipt_${n}_total")).single()
                assertEquals(total, amounts(text("receipt_${n}_lines")).reduce(BigDecimal::add))
                assertTrue(text("answer").contains(text("receipt_${n}_shop")))
                total
            }
            assertTrue(amounts(text("receipt_3_total")).isEmpty())
            assertEquals(listOf(totals.reduce(BigDecimal::add)) + totals, amounts(text("answer")))
        }
        check()
        RuntimeEnvironment.setQualifiers("zh-rCN")
        check()
    }
}
