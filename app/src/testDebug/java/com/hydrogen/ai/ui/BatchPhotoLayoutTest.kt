package com.hydrogen.ai.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollToIndex
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class BatchPhotoLayoutTest {
    @get:Rule val compose = createComposeRule()

    private fun message(count: Int) = ChatMessage(
        id = "m", correlationId = "turn", role = MessageRole.USER, content = "", createdAtEpochMs = 0,
        attachments = (1..count).map {
            AttachmentManifestItem("photo-$it", "Photo $it.jpg", "image/jpeg", 2000, "")
        }
    )

    @Test fun aLargeMessageOnlyComposesVisibleThumbnailsAndCanReachBothEnds() {
        val batch = message(500)
        compose.atLargeType { MessageAttachments(batch) }
        compose.onNodeWithText("500 photos").assertIsDisplayed().assertTextFits()
        compose.onNodeWithText("Photo 1.jpg").assertIsDisplayed().assertTextFits()
        compose.onNodeWithText("Photo 250.jpg").assertDoesNotExist()
        compose.onNodeWithText("Photo 500.jpg").assertDoesNotExist()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(499)
        compose.onNodeWithText("Photo 500.jpg").assertIsDisplayed().assertTextFits()
        compose.onNodeWithText("Photo 1.jpg").assertDoesNotExist()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.onNodeWithText("Photo 1.jpg").assertIsDisplayed()
    }

    @Test fun aSinglePhotoStillShowsItsNameWithoutExtraScrolling() {
        compose.atLargeType { MessageAttachments(message(1)) }
        compose.onNodeWithText("Photo 1.jpg").assertIsDisplayed().assertTextFits()
        compose.onNode(hasScrollToIndexAction()).assertDoesNotExist()
    }
}
