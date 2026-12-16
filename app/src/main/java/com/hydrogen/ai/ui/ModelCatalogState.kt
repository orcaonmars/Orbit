package com.hydrogen.ai.ui

import com.hydrogen.ai.network.ModelListResult
import kotlinx.coroutines.CancellationException

/** An empty catalog is a successful response. Do not show a broken-connection warning for one. */
internal suspend fun loadCatalog(url: String, request: suspend () -> ModelListResult): ModelListUiState {
    val fallback = "Couldn’t load models. Check your connection and try again."
    val result = try {
        request()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // Transport details may contain the request URL or headers. Never surface or log them.
        return ModelListUiState(baseUrl = url, failed = true, message = fallback)
    }
    return when (result) {
        is ModelListResult.Failure -> ModelListUiState(
            baseUrl = url, failed = true, message = result.message.ifBlank { fallback }
        )
        is ModelListResult.Success -> ModelListUiState(
            baseUrl = url,
            modelIds = result.modelIds,
            reasoningModelIds = result.reasoningModelIds,
            message = when (val count = result.modelIds.size) {
                0 -> "This service didn’t list any models. You can still enter a model name."
                1 -> "1 model available."
                else -> "$count models available."
            }
        )
    }
}
