package com.hydrogen.ai.ui.voice

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.hydrogen.ai.model.VoiceConversation.Phase
import com.hydrogen.ai.model.Dictation
import com.hydrogen.ai.ui.assertTextFits
import com.hydrogen.ai.ui.atLargeType
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class VoiceControlsLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun newestPeakIsNotClippedByTheTimerOnANarrowToolbar() {
        val image = ImageBitmap(76, 28)
        val levels = List(Dictation.BAR_COUNT - 1) { Dictation.MIN_LEVEL } + 1f
        CanvasDrawScope().draw(Density(1f, 2f), LayoutDirection.Ltr, Canvas(image), Size(76f, 28f)) {
            drawVoiceBars(levels, Color.White)
        }
        val bars = image.toPixelMap()
        // Only the newest (rightmost) bar reaches a quarter of the way up the canvas.
        assertNotEquals(bars[0, bars.height / 4], bars[bars.width - 1, bars.height / 4])
    }

    @Test fun finishInterruptMuteAndEndStayWithinReachBelowLongCaptions() {
        val phase = mutableStateOf(Phase.SPEAKING)
        val muted = mutableStateOf(false)
        val caption = "This sentence reaches across several lines. ".repeat(15)
        val taps = mutableListOf<String>()
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                Box(Modifier.fillMaxWidth().height(300.dp)) {
                    VoiceChatScreen(phase.value, phase.value == Phase.LISTENING, 0f, muted.value, caption,
                        "Your phone turns speech into text.",
                        onOrbTap = { taps.add(if (muted.value) "stop" else "talk") },
                        onToggleMute = { muted.value = !muted.value }, onEnd = { taps.add("end") })
                }
            }
        }
        compose.onNodeWithText(caption).performScrollTo().assertTextFits()
        fun tap(label: String) {
            compose.onNodeWithContentDescription(label).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
                .assertHasClickAction().performClick()
        }
        tap("Interrupt and talk")
        tap("Mute mic")
        tap("Stop reading")
        tap("Turn mic on")
        compose.runOnIdle { phase.value = Phase.THINKING }
        compose.onNodeWithContentDescription("Interrupt and talk").assertDoesNotExist()
        compose.runOnIdle { phase.value = Phase.LISTENING }
        tap("Done talking")
        tap("End voice chat")
        compose.runOnIdle { assertEquals(listOf("talk", "stop", "talk", "end"), taps) }
    }
}
