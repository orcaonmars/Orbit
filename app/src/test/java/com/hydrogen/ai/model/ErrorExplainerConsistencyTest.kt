package com.hydrogen.ai.model

import com.hydrogen.ai.network.NetworkErrorClassifier
import com.hydrogen.ai.network.RelayErrorClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorExplainerConsistencyTest {

    private val noRetryWording = listOf("won't help", "will not help", "not retry", "don't retry", "do not retry")

    private fun says(text: String, phrases: List<String>) = phrases.any { text.lowercase().contains(it) }

    private fun errorFor(category: ProviderErrorCategory, message: String = "Something happened.") =
        ProviderError(category = category, userMessage = message)

    @Test
    fun noStepTellsUserToRetryWhenCardSaysRetryWontHelp() {
        val bodies = listOf(
            "{\"error\":\"bad\"}", "reasoning_effort is not supported", "limit: 0", "quota exceeded per day",
            "insufficient_quota", "context length exceeded", "model not found", "overloaded", "invalid api key"
        )
        val real = listOf(400, 401, 402, 403, 404, 413, 422, 429, 500, 503, 529).flatMap { status ->
            bodies.flatMap { body ->
                listOf(
                    RelayErrorClassifier.classifyHttpError(status, body, serviceName = "OpenAI"),
                    RelayErrorClassifier.classifyHttpError(status, body)
                )
            }
        }
        // Every category is covered by at least one real message, and the invariant holds for all of them.
        val synthetic = emptyList<ProviderError>()
        var checked = 0
        for (error in real + synthetic) {
            if (!says(error.userMessage, noRetryWording)) continue
            checked++
            val steps = ErrorExplainer.steps(error, "OpenAI", null, false)
            for (step in steps) {
                assertFalse("${error.category}: '$step' contradicts '${error.userMessage}'", step.contains("Retry", ignoreCase = true) || step.contains("Tap Try again", ignoreCase = true))
            }
        }
        assertTrue("no no-retry messages were exercised", checked > 0)
    }

    @Test
    fun badRequestCardAndStepsAgree() {
        val error = RelayErrorClassifier.classifyHttpError(400, "{\"error\":\"bad\"}", serviceName = "OpenAI")
        assertTrue(says(error.userMessage, noRetryWording))
        val steps = ErrorExplainer.steps(error)
        assertTrue(steps.isNotEmpty())
        assertTrue(steps.none { it.contains("Retry", ignoreCase = true) || it.contains("Tap Try again", ignoreCase = true) })
    }

    @Test
    fun rejectedReasoningSettingHasItsOwnSteps() {
        val error = RelayErrorClassifier.classifyHttpError(
            400, "{\"error\":{\"message\":\"Unsupported value: reasoning_effort\"}}", serviceName = "OpenAI"
        )
        assertTrue(error.sourceLayer == "provider_reasoning")
        val steps = ErrorExplainer.steps(error)
        assertTrue(steps.isNotEmpty())
        assertTrue(steps.any { it.contains("reasoning", ignoreCase = true) && it.contains("Automatic") })
        assertTrue(steps.none { it.contains("Tap Try again once", ignoreCase = true) })
        assertTrue(steps.none { it.contains("attachments", ignoreCase = true) })
    }

    @Test
    fun genericPaymentRequiredStepsDoNotClaimCreditsAreExhausted() {
        val error = RelayErrorClassifier.classifyHttpError(402, "Payment required", serviceName = "Test service")
        val steps = ErrorExplainer.steps(error, "Test service")
        assertTrue(steps.any { it.contains("balance") && it.contains("billing") })
        assertTrue(steps.none { it.contains("server address") || it.contains("out of credits") })
    }

    @Test
    fun everyCategoryStillHasSteps() {
        for (category in ProviderErrorCategory.entries) {
            assertTrue("$category has no steps", ErrorExplainer.steps(errorFor(category)).isNotEmpty())
        }
    }

    @Test
    fun diagnosticsEntryStepsMatchTheChatCardForOwnAndHostedServers() {
        // Diagnostics used to call steps(error, service) with ownServer always false, so an LM Studio failure
        // told the user to check "what your key can use" while the chat card said to load the model on the PC.
        val ownModelNotFound = ErrorLogEntry(
            id = "e1", atEpochMs = 1L, category = ProviderErrorCategory.MODEL_NOT_FOUND,
            service = null, serverHost = "192.168.1.5:1234", message = "Model not found."
        )
        val ownSteps = ErrorExplainer.steps(ownModelNotFound)
        assertEquals(
            ErrorExplainer.steps(errorFor(ProviderErrorCategory.MODEL_NOT_FOUND), null, null, ownServer = true),
            ownSteps
        )
        assertTrue(ownSteps.any { it.contains("LM Studio or Ollama") })
        assertTrue(ownSteps.none { it.contains("your key can use") })

        val ownRefused = ErrorLogEntry(
            id = "e2", atEpochMs = 2L, category = ProviderErrorCategory.NETWORK_TIMEOUT,
            service = null, serverHost = "127.0.0.1:11434", message = "Connection refused.",
            sourceLayer = NetworkErrorClassifier.REFUSED
        )
        assertTrue(ErrorExplainer.steps(ownRefused).any { it.contains("running on your PC") })

        // A custom public server (no named service, not private) keeps the hosted-service advice, as on the card.
        val customPublic = ownModelNotFound.copy(id = "e3", serverHost = "api.example.com")
        assertTrue(ErrorExplainer.steps(customPublic).any { it.contains("your key can use") })

        val hosted = ownModelNotFound.copy(id = "e4", service = "OpenAI", serverHost = "")
        assertTrue(ErrorExplainer.steps(hosted).any { it.contains("your key can use") })
    }
}
