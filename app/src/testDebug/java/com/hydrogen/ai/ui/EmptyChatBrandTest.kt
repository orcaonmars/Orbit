package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ContrastPolicy
import com.hydrogen.ai.model.Project
import com.hydrogen.ai.ui.components.OrbitEmptyState
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitFonts
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitPalette
import com.hydrogen.ai.ui.theme.OrbitTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class EmptyChatBrandTest {
    @get:Rule val compose = createNamedComposeRule()

    private fun verifyTitle(text: String) {
        val measured = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text).performScrollTo().assertIsDisplayed().apply {
            assertTextFits()
            performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(measured) }
        }
        val style = measured.single().layoutInput.style
        assertEquals(OrbitFonts.Sans, style.fontFamily)
        assertEquals(FontWeight.SemiBold, style.fontWeight)
    }

    @Test fun bundledFacesAreUsedInsteadOfSilentlyFallingBack() {
        fun width(face: Typeface) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = face
            textSize = 48f
        }.measureText("Still up? Good morning")
        compose.atLargeType {
            val resolver = LocalFontFamilyResolver.current
            val resources = LocalContext.current.resources
            for ((family, resource) in listOf(
                OrbitFonts.Sans to R.font.schibsted_grotesk_variable, OrbitFonts.Mono to R.font.commit_mono_regular
            )) {
                val resolved = resolver.resolve(family).value as Typeface
                assertEquals(width(resources.getFont(resource)), width(resolved), 0.1f)
            }
        }
    }

    @Test fun compactSetupAndPrivateAndProjectChatsKeepTheirContextAndMark() {
        val configured = mutableStateOf(false)
        val temporary = mutableStateOf(false)
        val project = mutableStateOf<Project?>(null)
        val dark = mutableStateOf(true)
        lateinit var host: View
        lateinit var palette: OrbitPalette
        compose.atLargeType {
            HydrogenAITheme(darkTheme = dark.value) {
                CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                    host = LocalView.current
                    palette = OrbitTheme.colors
                    assertTrue(ContrastPolicy.contrastRatio(palette.text.toArgb(), palette.bg.toArgb()) >= 7.0)
                    Box(Modifier.fillMaxWidth().height(320.dp).background(palette.bg)) {
                        EmptyChatPlaceholder(
                            configured = configured.value, temporary = temporary.value, project = project.value,
                            onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onUsePrompt = {},
                            modelId = "gemini-2.5-flash"
                        )
                    }
                }
            }
        }
        fun checkMark() {
            val bounds = compose.onNodeWithTag("emptyChatMark").performScrollTo().assertIsDisplayed()
                .fetchSemanticsNode().boundsInRoot
            val pixels = compose.runOnIdle {
                Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888).also { host.draw(Canvas(it)) }
            }
            try {
                val colors = mutableSetOf<Int>()
                for (x in bounds.left.toInt() until bounds.right.toInt()) {
                    for (y in bounds.top.toInt() until bounds.bottom.toInt()) colors += pixels.getPixel(x, y)
                }
                assertTrue("The C is missing", palette.text.toArgb() in colors)
                assertTrue("The dot is missing", palette.accent.toArgb() in colors)
            } finally {
                pixels.recycle()
            }
        }
        checkMark()
        verifyTitle("Welcome to Pagoda")
        val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        compose.onNodeWithText("Welcome to Pagoda").assert(heading)
        compose.runOnIdle { dark.value = false }
        checkMark()
        compose.runOnIdle { configured.value = true; temporary.value = true }
        checkMark()
        compose.onNodeWithText(TemporaryChatCopy.TITLE).assert(heading)
        verifyTitle("Gemini 2.5 Flash")
        compose.onNodeWithText(TemporaryChatCopy.START_LINE).performScrollTo().assertTextFits()
        val projectName = "Project layout notes for a long workshop"
        compose.runOnIdle { temporary.value = false; project.value = Project("p", projectName) }
        checkMark()
        compose.onNodeWithText(projectName).assert(heading).performScrollTo().assertTextFits()
        verifyTitle("Gemini 2.5 Flash")
        compose.runOnIdle { project.value = null }
        checkMark()
        compose.onNodeWithText("Gemini 2.5 Flash").assert(heading)
        verifyTitle("Gemini 2.5 Flash")
    }

    @Test fun emptyResultsUseASemiBoldTitleAndKeepBodyCopyDistinct() {
        compose.atLargeType {
            OrbitEmptyState("No results", "Try a different search.")
        }
        val results = mutableListOf<TextLayoutResult>()
        for ((text, weight) in listOf("No results" to FontWeight.SemiBold, "Try a different search." to FontWeight.Normal)) {
            compose.onNodeWithText(text).assertIsDisplayed().apply {
                assertTextFits()
                performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            }
            assertEquals(OrbitFonts.Sans, results.last().layoutInput.style.fontFamily)
            assertEquals(weight, results.last().layoutInput.style.fontWeight)
        }
    }
}
