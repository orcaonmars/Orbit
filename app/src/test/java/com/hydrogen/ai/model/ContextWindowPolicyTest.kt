package com.hydrogen.ai.model

import com.hydrogen.ai.model.ContextWindowPolicy.DEFAULT_BUDGET_CHARS
import com.hydrogen.ai.model.ContextWindowPolicy.IMAGE_COST_CHARS
import com.hydrogen.ai.model.ContextWindowPolicy.Item
import com.hydrogen.ai.model.ContextWindowPolicy.Plan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextWindowPolicyTest {

    @Test
    fun syntheticImageCostBeyondIntMaxRemainsOverBudgetAcrossBudgetBoundaries() {
        val items = listOf(
            Item(role = "user", chars = Int.MAX_VALUE, imageCount = 1)
        )
        for (budget in intArrayOf(0, 1, Int.MAX_VALUE - 1, Int.MAX_VALUE)) {
            assertEquals(
                "budgetChars=$budget",
                Plan(keepFromIndex = 0, droppedCount = 0,
                    usedChars = Int.MAX_VALUE, overBudget = true),
                ContextWindowPolicy.plan(
                    items = items,
                    budgetChars = budget,
                    systemPromptChars = 0
                )
            )
        }
    }


    @Test
    fun allFitKeepsEverythingWithExactUsedChars() {
        val items = listOf(
            Item(role = "user", chars = 400),
            Item(role = "assistant", chars = 600),
            Item(role = "user", chars = 300)
        )

        val plan = ContextWindowPolicy.plan(
            items = items,
            budgetChars = 2_000,
            systemPromptChars = 200
        )

        assertEquals(
            Plan(keepFromIndex = 0, droppedCount = 0, usedChars = 1_500, overBudget = false),
            plan
        )
    }

    @Test
    fun oldestDroppedFirstAndPreservesContiguousSuffix() {
        // Index 0 is small enough that 0 + 2 + 3 would fit,
        // but index 1 breaks contiguity so 0 and 1 must both be dropped.
        val items = listOf(
            Item(role = "user", chars = 10),
            Item(role = "assistant", chars = 500),
            Item(role = "user", chars = 200),
            Item(role = "assistant", chars = 250)
        )

        val plan = ContextWindowPolicy.plan(
            items = items,
            budgetChars = 600,
            systemPromptChars = 0
        )

        assertEquals(
            Plan(keepFromIndex = 2, droppedCount = 2, usedChars = 450, overBudget = false),
            plan
        )
    }

    @Test
    fun newestAloneOverBudgetIsAlwaysKeptAndFlagged() {
        val items = listOf(
            Item(role = "user", chars = 100),
            Item(role = "assistant", chars = 100),
            Item(role = "user", chars = 1_500)
        )

        val plan = ContextWindowPolicy.plan(
            items = items,
            budgetChars = 1_000,
            systemPromptChars = 200
        )

        assertEquals(
            Plan(keepFromIndex = 2, droppedCount = 2, usedChars = 1_700, overBudget = true),
            plan
        )
    }

    @Test
    fun imagesCostIsIncludedAndNegativeInputsAreClampedToZero() {
        val items = listOf(
            Item(role = "user", chars = 500, imageCount = 1),
            Item(role = "assistant", chars = -50, imageCount = -3),
            Item(role = "user", chars = 200, imageCount = 2)
        )

        // Item 2 costs 6200; Item 1 costs 0; Item 0 costs 3500.
        // Budget 7000 fits items 1 and 2 (6200) but not item 0 (9700).
        // Item 1 is leading "assistant", so keepFromIndex advances to 2.
        val plan = ContextWindowPolicy.plan(
            items = items,
            budgetChars = 7_000,
            systemPromptChars = -100
        )

        assertEquals(
            Plan(keepFromIndex = 2, droppedCount = 2, usedChars = 200 + 2 * IMAGE_COST_CHARS, overBudget = false),
            plan
        )
    }

    @Test
    fun leadingAssistantIsSkippedUnlessItWouldDropNewestItem() {
        val items = listOf(
            Item(role = "user", chars = 2_000),
            Item(role = "assistant", chars = 300),
            Item(role = "assistant", chars = 200),
            Item(role = "user", chars = 400),
            Item(role = "assistant", chars = 150)
        )

        val trimmedPlan = ContextWindowPolicy.plan(items = items, budgetChars = 1_200)
        assertEquals(
            Plan(keepFromIndex = 3, droppedCount = 3, usedChars = 550, overBudget = false),
            trimmedPlan
        )

        val allAssistants = listOf(
            Item(role = "assistant", chars = 100),
            Item(role = "assistant", chars = 200)
        )
        val newestAssistantKept = ContextWindowPolicy.plan(items = allAssistants, budgetChars = 1_000)
        assertEquals(
            Plan(keepFromIndex = 1, droppedCount = 1, usedChars = 200, overBudget = false),
            newestAssistantKept
        )
    }

    @Test
    fun systemPromptIsAlwaysReserved() {
        val items = listOf(
            Item(role = "user", chars = 400),
            Item(role = "assistant", chars = 300),
            Item(role = "user", chars = 350)
        )

        val plan = ContextWindowPolicy.plan(
            items = items,
            budgetChars = 1_000,
            systemPromptChars = 400
        )
        assertEquals(
            Plan(keepFromIndex = 2, droppedCount = 2, usedChars = 750, overBudget = false),
            plan
        )

        val overPlan = ContextWindowPolicy.plan(
            items = items,
            budgetChars = 500,
            systemPromptChars = 600
        )
        assertEquals(
            Plan(keepFromIndex = 2, droppedCount = 2, usedChars = 950, overBudget = true),
            overPlan
        )
    }

    @Test
    fun emptyListAndInvalidBudgetUseDefaultsSafely() {
        val emptyPlan = ContextWindowPolicy.plan(
            items = emptyList(),
            budgetChars = 500,
            systemPromptChars = 250
        )
        assertEquals(Plan(keepFromIndex = 0, droppedCount = 0, usedChars = 250, overBudget = false), emptyPlan)

        val emptyOverSystem = ContextWindowPolicy.plan(
            items = emptyList(),
            budgetChars = 100,
            systemPromptChars = 500
        )
        assertEquals(Plan(keepFromIndex = 0, droppedCount = 0, usedChars = 500, overBudget = true), emptyOverSystem)

        val exactDefaultItems = listOf(
            Item(role = "user", chars = 1),
            Item(role = "user", chars = DEFAULT_BUDGET_CHARS - 1)
        )
        val zeroBudgetPlan = ContextWindowPolicy.plan(items = exactDefaultItems, budgetChars = 0)
        assertEquals(
            Plan(keepFromIndex = 0, droppedCount = 0, usedChars = DEFAULT_BUDGET_CHARS, overBudget = false),
            zeroBudgetPlan
        )

        val overDefaultItems = listOf(
            Item(role = "user", chars = 2),
            Item(role = "user", chars = DEFAULT_BUDGET_CHARS - 1)
        )
        val negativeBudgetPlan = ContextWindowPolicy.plan(items = overDefaultItems, budgetChars = -42)
        assertEquals(
            Plan(keepFromIndex = 1, droppedCount = 1, usedChars = DEFAULT_BUDGET_CHARS - 1, overBudget = false),
            negativeBudgetPlan
        )
    }

    @Test
    fun intSaturationPreventsOverflowAndWrapAround() {
        val hugeImageItems = listOf(
            Item(role = "user", chars = 10),
            Item(role = "user", chars = 500, imageCount = Int.MAX_VALUE)
        )

        val imageOverflowPlan = ContextWindowPolicy.plan(
            items = hugeImageItems,
            budgetChars = 10_000,
            systemPromptChars = 0
        )
        assertEquals(1, imageOverflowPlan.keepFromIndex)
        assertEquals(1, imageOverflowPlan.droppedCount)
        assertEquals(Int.MAX_VALUE, imageOverflowPlan.usedChars)
        assertTrue(imageOverflowPlan.overBudget)

        val maxPlusSystemPlan = ContextWindowPolicy.plan(
            items = listOf(Item(role = "user", chars = Int.MAX_VALUE)),
            budgetChars = Int.MAX_VALUE,
            systemPromptChars = 100
        )
        assertEquals(0, maxPlusSystemPlan.keepFromIndex)
        assertEquals(0, maxPlusSystemPlan.droppedCount)
        assertEquals(Int.MAX_VALUE, maxPlusSystemPlan.usedChars)
        assertTrue(maxPlusSystemPlan.overBudget)

        val maxExactFitPlan = ContextWindowPolicy.plan(
            items = listOf(Item(role = "user", chars = Int.MAX_VALUE)),
            budgetChars = Int.MAX_VALUE,
            systemPromptChars = 0
        )
        assertEquals(Int.MAX_VALUE, maxExactFitPlan.usedChars)
        assertFalse(maxExactFitPlan.overBudget)
    }

    @Test
    fun leadingToolAndFunctionItemsAreSkipped() {
        val items = listOf(
            Item(role = "user", chars = 2_000),
            Item(role = "tool", chars = 300),
            Item(role = "function", chars = 200),
            Item(role = "user", chars = 400),
            Item(role = "assistant", chars = 150)
        )

        val plan = ContextWindowPolicy.plan(
            items = items,
            budgetChars = 1_200,
            systemPromptChars = 100
        )

        assertEquals(
            Plan(keepFromIndex = 3, droppedCount = 3, usedChars = 650, overBudget = false),
            plan
        )
    }

    @Test
    fun leadingAssistantAndToolSequenceIsSkippedAndSystemCanStartWindow() {
        val items = listOf(
            Item(role = "user", chars = 2_000),
            Item(role = "assistant", chars = 250),
            Item(role = "tool", chars = 300),
            Item(role = "system", chars = 150),
            Item(role = "user", chars = 200)
        )

        val plan = ContextWindowPolicy.plan(
            items = items,
            budgetChars = 1_200,
            systemPromptChars = 50
        )

        assertEquals(
            Plan(keepFromIndex = 3, droppedCount = 3, usedChars = 400, overBudget = false),
            plan
        )
    }

    @Test
    fun allToolHistoryKeepsNewestItemEvenWhenOverBudget() {
        val allToolsFit = listOf(
            Item(role = "tool", chars = 100),
            Item(role = "tool", chars = 200)
        )
        val fitPlan = ContextWindowPolicy.plan(
            items = allToolsFit,
            budgetChars = 1_000,
            systemPromptChars = 50
        )
        assertEquals(
            Plan(keepFromIndex = 1, droppedCount = 1, usedChars = 250, overBudget = false),
            fitPlan
        )

        val allToolsOver = listOf(
            Item(role = "tool", chars = 100),
            Item(role = "tool", chars = 900)
        )
        val overPlan = ContextWindowPolicy.plan(
            items = allToolsOver,
            budgetChars = 500,
            systemPromptChars = 100
        )
        assertEquals(
            Plan(keepFromIndex = 1, droppedCount = 1, usedChars = 1_000, overBudget = true),
            overPlan
        )
    }

    @Test
    fun mixedCaseAndPaddedLeadingRolesAreSkipped() {
        val items = listOf(
            Item(role = "user", chars = 2_000),
            Item(role = "  ASSISTANT  ", chars = 100),
            Item(role = " ToOl ", chars = 150),
            Item(role = "\tFunction\n", chars = 200),
            Item(role = " USER ", chars = 300)
        )

        val plan = ContextWindowPolicy.plan(
            items = items,
            budgetChars = 1_000,
            systemPromptChars = 75
        )

        assertEquals(
            Plan(keepFromIndex = 4, droppedCount = 4, usedChars = 375, overBudget = false),
            plan
        )
    }

    @Test
    fun cjkTextIsWeightedHeavierThanAscii() {
        assertEquals(0, ContextWindowPolicy.estimatedChars(""))
        assertEquals(11, ContextWindowPolicy.estimatedChars("hello world"))
        assertEquals(4 * ContextWindowPolicy.CJK_CHAR_WEIGHT, ContextWindowPolicy.estimatedChars("你好世界"))
        assertEquals(9 * ContextWindowPolicy.CJK_CHAR_WEIGHT, ContextWindowPolicy.estimatedChars("こんにちはカタカナ"))
        assertEquals(5 * ContextWindowPolicy.CJK_CHAR_WEIGHT, ContextWindowPolicy.estimatedChars("안녕하세요"))
        assertEquals(2 + 2 * ContextWindowPolicy.CJK_CHAR_WEIGHT, ContextWindowPolicy.estimatedChars("hi你好"))
    }

    @Test
    fun cjkBlockInclusiveEndpointsAreWeightedAndAdjacentNonCjkAreNot() {
        // Inclusive first and last code unit of every range listed in isCjk.
        val cjkEndpoints = listOf(
            '\u3000', '\u303F', // CJK Symbols and Punctuation
            '\u3040', '\u309F', // Hiragana
            '\u30A0', '\u30FF', // Katakana
            '\u3400', '\u4DBF', // CJK Unified Ideographs Extension A
            '\u4E00', '\u9FFF', // CJK Unified Ideographs
            '\uAC00', '\uD7AF', // Hangul Syllables
            '\uF900', '\uFAFF', // CJK Compatibility Ideographs
            '\uFF00', '\uFFEF'  // Halfwidth and Fullwidth Forms
        )
        for (ch in cjkEndpoints) {
            assertEquals(
                "U+%04X".format(ch.code),
                ContextWindowPolicy.CJK_CHAR_WEIGHT,
                ContextWindowPolicy.estimatedChars(ch.toString())
            )
        }

        // Neighbors just outside a listed range that belong to non-CJK blocks:
        // U+4DC0 Yijing Hexagram Symbols, U+F8FF Private Use Area, U+FFF0 Specials.
        for (ch in listOf('\u4DC0', '\uF8FF', '\uFFF0')) {
            assertEquals("U+%04X".format(ch.code), 1, ContextWindowPolicy.estimatedChars(ch.toString()))
        }
    }
}
