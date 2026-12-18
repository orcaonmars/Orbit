package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.RelayConfig
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/** No saved credentials, LAN discovery or chat request. A USB forward can answer on phone loopback. */
internal object FirstRunLocalModels {
    suspend fun detect(
        list: suspend (RelayConfig, String?) -> ModelListResult =
            HttpGeminiHydrogenRelayBackend(connectTimeoutMs = 700, readTimeoutMs = 700)::listModels
    ): ProviderPreset? = coroutineScope {
        listOf(ProviderPreset.LM_STUDIO to 1234, ProviderPreset.OLLAMA to 11434).map { (preset, port) ->
            async {
                val result = withTimeoutOrNull(1000L) { list(RelayConfig(baseUrl = "http://127.0.0.1:$port", modelId = ""), null) }
                preset.takeIf { result is ModelListResult.Success && result.modelIds.isNotEmpty() }
            }
        }.awaitAll().filterNotNull().firstOrNull()
    }
}
