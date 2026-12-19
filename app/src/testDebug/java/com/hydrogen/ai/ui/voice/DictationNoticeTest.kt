package com.hydrogen.ai.ui.voice

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hydrogen.ai.ui.theme.LocalOrbitPalette
import com.hydrogen.ai.ui.theme.OrbitPalettes
import androidx.compose.runtime.CompositionLocalProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The note shown when dictation stops early: its words are already in the box, and Keep talking starts again. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [35])
class DictationNoticeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun keepTalkingAndDismissEachRunOnce() {
        var resumed = 0
        var dismissed = 0
        compose.setContent {
            CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Paper) {
                DictationNoticeRow(DictationNotice("Lost the connection. Your words so far are in the message box.",
                    onKeepTalking = { resumed++ }, onDismiss = { dismissed++ }))
            }
        }
        compose.onNodeWithText("Lost the connection. Your words so far are in the message box.").assertExists()
        compose.onNodeWithText("Keep talking").performClick()
        compose.runOnIdle { assertEquals(1, resumed); assertEquals(0, dismissed) }
        compose.onNodeWithText("Dismiss").performClick()
        compose.runOnIdle { assertEquals(1, resumed); assertEquals(1, dismissed) }
    }

    @Test fun aNoteWithoutAnActionOffersOnlyDismiss() {
        compose.setContent {
            DictationNoticeRow(DictationNotice("Switched to on-device speech.", onKeepTalking = null, onDismiss = {}))
        }
        compose.onNodeWithText("Keep talking").assertDoesNotExist()
        compose.onNodeWithText("Dismiss").assertExists()
    }
}
