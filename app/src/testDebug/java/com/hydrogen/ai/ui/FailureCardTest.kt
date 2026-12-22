package com.hydrogen.ai.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ReplyRequestProfile
import com.hydrogen.ai.network.RelayErrorClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
@Config(sdk = [35], qualifiers = "w411dp-h875dp-mdpi")
class FailureCardTest {
    @get:Rule val compose = createComposeRule()

    private val openAi = RelayConfig(baseUrl = "https://api.openai.com", modelId = "demo-model")

    private fun show(
        error: ProviderError?, now: RelayConfig = openAi, sentTo: RelayConfig = openAi,
        onRetry: (String) -> Unit = {}, onSetUp: () -> Unit = {}
    ) {
        val question = ChatMessage("q", "t", MessageRole.USER, "Where is the sundial?", 1)
        val failed = ChatMessage("a", "t", MessageRole.ASSISTANT, "", 2, modelId = openAi.modelId,
            status = if (error == null) MessageStatus.CANCELLED else MessageStatus.FAILED,
            requestProfile = ReplyRequestProfile.from(sentTo), error = error)
        compose.atLargeType {
            ChatBodyContent(
                modifier = Modifier.fillMaxSize(), speaker = rememberMessageSpeaker(),
                state = ChatUiState(isLoading = false, relayConfig = now, activeConversationId = "chat",
                    conversations = listOf(Conversation("chat", "Museum", 1, 2, messages = listOf(question, failed),
                        preferredConnection = com.hydrogen.ai.model.ChatConnectionPreference.capture(now))),
                    readiness = ProviderReadiness(configured = true)),
                onOpenSettings = onSetUp, onSetupProvider = {}, onOpenDesktop = {}, onRetryMessage = onRetry,
                onShowVersion = { _, _ -> }, onCompare = {}, onBranch = {}, onLoadModels = {},
                onDraftChange = {}, onEditMessage = {}, onSetSystemPrompt = { _, _ -> }, onAskPcAction = { _, _ -> }
            )
        }
    }

    @Test fun aFixedKeyCanSendTheSameMessageAgain() {
        val retried = mutableListOf<String>()
        var opened = 0
        show(RelayErrorClassifier.classifyHttpError(401, """{"error":{"code":"invalid_api_key"}}""", serviceName = "OpenAI"),
            onRetry = { retried += it }, onSetUp = { opened++ })
        compose.onNodeWithText("Check your key").performScrollTo().performClick()
        compose.onNodeWithText("Try again").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1, opened)
            assertEquals(listOf("a"), retried)
        }
    }

    private val ownServer = RelayConfig(baseUrl = "http://127.0.0.1:1234", modelId = "demo-model")

    @Test fun aStoppedHostedReplySaysItMayStillCountEvenAfterMovingToAnOwnServer() {
        show(error = null, now = ownServer)
        compose.onNodeWithText("Stopped on this phone. The service may still count this reply.").performScrollTo().assertTextFits()
        compose.onNodeWithText("Try again").performScrollTo().assertIsEnabled()
    }

    @Test fun aStoppedReplyFromAnOwnServerOnlySaysStopped() {
        show(error = null, sentTo = ownServer)
        compose.onNodeWithText("Stopped").performScrollTo()
        compose.onNodeWithText("may still count", substring = true).assertDoesNotExist()
    }

    @Test fun detailsNameTheServiceThatFailedAfterTheChatMovesToAnotherOne() {
        val secret = "sk-proj-" + "a1B2c3D4".repeat(5)
        show(RelayErrorClassifier.classifyHttpError(403, """{"error":{"message":"No access for $secret"}}""", serviceName = "OpenAI"),
            now = RelayConfig(baseUrl = "https://api.groq.com/openai", modelId = "other-model"))
        compose.onNodeWithText("Set up").performScrollTo()
        compose.onNodeWithText("Details").performScrollTo().performClick()
        compose.onNodeWithText("Service: OpenAI. Model: demo-model.").performScrollTo().assertTextFits()
        compose.onNodeWithText("platform.openai.com", substring = true).performScrollTo()
        compose.onNodeWithText("groq", substring = true, ignoreCase = true).assertDoesNotExist()
        compose.onNodeWithText("Copy details").performScrollTo().performClick()
        val copied = (RuntimeEnvironment.getApplication().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .primaryClip!!.getItemAt(0).text.toString()
        for (line in listOf("Service: OpenAI", "Model: demo-model", "Status: 403")) assertTrue(copied, copied.contains(line))
        assertFalse(copied, copied.contains(secret))
        assertFalse(copied, copied.contains("sundial"))
    }

    @Test fun onlyFailuresThatNeedAChangeSendPeopleToSetup() {
        fun setup(status: Int, body: String = "{}", service: String? = "OpenAI") =
            needsProviderSetup(RelayErrorClassifier.classifyHttpError(status, body, serviceName = service))
        for (status in listOf(401, 402, 403, 404)) assertTrue("$status", setup(status))
        assertTrue("wrong address", setup(404, "<html>", service = null))
        for (status in listOf(429, 500, 503, 529)) assertFalse("$status", setup(status))
        assertFalse(needsProviderSetup(ProviderError(ProviderErrorCategory.NETWORK_TIMEOUT, userMessage = "Offline")))
    }

    @Test fun olderRepliesFallBackToTheCurrentService() {
        val current = FailedRequest("Groq", "https://console.groq.com/keys", ownServer = false)
        assertEquals(current, failedRequest(null, current))
        val local = ReplyRequestProfile.from(RelayConfig(baseUrl = "http://127.0.0.1:1234", modelId = "demo"))
        assertEquals(FailedRequest(null, null, ownServer = true), failedRequest(local, current))
    }
}
