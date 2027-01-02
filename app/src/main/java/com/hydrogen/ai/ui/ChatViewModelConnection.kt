package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.CompositeRelayCredentialStore
import com.hydrogen.ai.data.CredentialBinding
import com.hydrogen.ai.data.cleanBackupTokens
import com.hydrogen.ai.data.maskSecretToken
import com.hydrogen.ai.model.HydrogenDefaults
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderPresets
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.VerificationState
import com.hydrogen.ai.model.WebSearch
import com.hydrogen.ai.network.HttpGeminiHydrogenRelayBackend
import com.hydrogen.ai.network.ModelTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// The service and model in use, its keys, and how ready it is.

/** Saves the person's backup order. Any edit replaces the plan, so a review shown for the old order can't be used. */
fun ChatViewModel.setRelayOrder(order: com.hydrogen.ai.data.RelayOrder) {
    val cleaned = order.copy(backups = order.backups.distinct().take(com.hydrogen.ai.data.RelayOrder.MAX_BACKUPS))
    relayOrder = cleaned
    relayPlanCache = null
    runCatching { relayOrderStore.save(cleaned) }
    _uiState.update { it.copy(relayOrder = cleaned) }
}

/** The hosted service the current connection talks to ("Anthropic"), or null for your own server. */
fun ChatViewModel.currentServiceName(config: RelayConfig = _uiState.value.relayConfig): String? =
    ProviderPresets.serviceNameFor(config.route, config.effectiveBaseUrl)

fun ChatViewModel.setWebSearch(enabled: Boolean) {
    val state = _uiState.value
    if (state.isSending || state.isDeletingLocalData || (enabled && WebSearch.supportedBy(state.relayConfig) == null)) return
    val updated = state.relayConfig.copy(webSearchEnabled = enabled)
    configStore.saveConfig(updated)
    _uiState.update { it.copy(relayConfig = updated) }
    // Search isn't a choice of service, so a chat still waiting for that choice keeps waiting.
    if (!state.needsConnectionChoice) rememberChatConnection(updated)
}

fun ChatViewModel.setReasoningMode(mode: com.hydrogen.ai.model.ReasoningMode) {
    if (_uiState.value.isSending) return
    val config = _uiState.value.relayConfig
    if (mode !in reasoningOptions(config.route, config.effectiveBaseUrl, config.modelId, config.openRouterReasoningModels)) return
    val updated = config.copy(reasoningMode = mode)
    configStore.saveConfig(updated)
    _uiState.update { it.copy(relayConfig = updated) }
    if (!_uiState.value.needsConnectionChoice) rememberChatConnection(updated)
}

fun ChatViewModel.saveRelaySettings(
    route: ProviderRoute,
    baseUrl: String,
    modelId: String,
    token: String?,
    maxContextTokens: Int,
    maxImages: Int,
    streamingEnabled: Boolean,
    rememberTokenInKeystore: Boolean,
    webSearchEnabled: Boolean,
    /** Null keeps the saved backup keys; a list replaces them. */
    backupTokens: List<String>? = null,
    reasoningMode: com.hydrogen.ai.model.ReasoningMode = _uiState.value.relayConfig.reasoningMode,
    discoveredReasoningModels: Set<String>? = null,
    /** Only the OpenAI-compatible route uses it; other routes always store Chat Completions. */
    openAiProtocol: com.hydrogen.ai.model.OpenAiProtocol = _uiState.value.relayConfig.openAiProtocol
) {
    val defaultModel = when (route) {
        ProviderRoute.GEMINI_HYDROGEN_RELAY -> HydrogenDefaults.PRIMARY_MODEL_ID
        ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> HydrogenDefaults.GOOGLE_AI_STUDIO_DEFAULT_MODEL
        ProviderRoute.ANTHROPIC_MESSAGES -> "claude-opus-5-5"
        ProviderRoute.LOCAL_OFFLINE, ProviderRoute.PC_MODEL -> ""
    }
    val previous = _uiState.value.relayConfig
    // A phone or PC model has no key to ask about. Starting with one leaves the choice for the first key unmade.
    val noKeyYet = token == null && !previous.isConfigured &&
        (route == ProviderRoute.LOCAL_OFFLINE || route == ProviderRoute.PC_MODEL)
    val rememberKeys = rememberTokenInKeystore || noKeyYet
    // Keys are looked up by service/origin; switching retains each provider's own key.
    val draft = previous.copy(
        route = route,
        baseUrl = when (route) {
            ProviderRoute.GEMINI_HYDROGEN_RELAY -> ProviderPresets.normalizeBaseUrl(baseUrl)
            ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> HydrogenDefaults.GOOGLE_AI_STUDIO_BASE_URL
            ProviderRoute.ANTHROPIC_MESSAGES -> baseUrl.trim().trimEnd('/').ifEmpty { HydrogenDefaults.ANTHROPIC_BASE_URL }
            ProviderRoute.LOCAL_OFFLINE -> ""
            ProviderRoute.PC_MODEL -> com.hydrogen.ai.model.PcServer.ofUrl(baseUrl)?.url.orEmpty()
        },
        modelId = modelId.trim().ifBlank { defaultModel },
        maxContextTokensBudget = maxContextTokens.coerceAtLeast(HydrogenDefaults.MIN_CONTEXT_BUDGET_TOKENS),
        maxImagesPerRequest = maxImages.coerceIn(0, com.hydrogen.ai.model.ImageLimits.MAX_SETTING),
        streamingEnabled = streamingEnabled,
        rememberTokenInKeystore = rememberKeys,
        webSearchEnabled = webSearchEnabled,
        reasoningMode = reasoningMode,
        openAiProtocol = if (route == ProviderRoute.GEMINI_HYDROGEN_RELAY) {
            openAiProtocol
        } else {
            com.hydrogen.ai.model.OpenAiProtocol.CHAT_COMPLETIONS
        }
    )
    val scoped = draft.copy(
        webSearchEnabled = WebSearch.enabled(draft),
        openRouterReasoningModels = if (draft.route == previous.route && draft.effectiveBaseUrl == previous.effectiveBaseUrl)
            draft.openRouterReasoningModels else emptySet()
    )
    val cleaned = normalizeReasoning(
        if (discoveredReasoningModels != null && com.hydrogen.ai.model.ReasoningPolicy.isOpenRouter(scoped.effectiveBaseUrl))
            scoped.copy(openRouterReasoningModels = discoveredReasoningModels)
        else scoped
    )
    val sameConnection = cleaned.route == previous.route && cleaned.effectiveBaseUrl == previous.effectiveBaseUrl && token == null
    if (!sameConnection) modelListGeneration++
    val compositeStore = credentialStore as? CompositeRelayCredentialStore
    compositeStore?.persistEnabled = rememberKeys
    if (!rememberKeys) {
        credentialStore.clearPersistedTokens()
    }
    configStore.saveConfig(cleaned)
    // A paste may hold several keys: the first becomes the main key and the rest are added as backup keys.
    val pastedKeys = token?.let { ProviderPresets.splitPastedKeys(it) }.orEmpty()
    if (token != null) credentialStore.setToken(cleaned, pastedKeys.firstOrNull() ?: token.trim())
    val selectedToken = credentialStore.getToken(cleaned)
    val hasToken = !selectedToken.isNullOrBlank()
    val extraKeys = pastedKeys.drop(1)
    val newBackups = when {
        backupTokens != null -> backupTokens + extraKeys
        extraKeys.isNotEmpty() -> credentialStore.getBackupTokens(cleaned) + extraKeys
        else -> null
    }
    if (newBackups != null) {
        credentialStore.setBackupTokens(cleaned, cleanBackupTokens(newBackups, selectedToken))
    }
    _uiState.update {
        it.copy(
            relayConfig = cleaned,
            photoJobPrompt = null,
            modelList = if (!sameConnection)
                ModelListUiState() else it.modelList,
            hasToken = hasToken,
            maskedTokenLabel = maskSecretToken(selectedToken),
            backupKeyLabels = backupLabels(cleaned),
            backupKeysEnabled = credentialStore.backupKeysEnabled(cleaned),
            capabilities = cleaned.capabilities(),
            // Text and streaming checks are only known for the API format that answered them.
            readiness = if (sameConnection && cleaned.modelId == previous.modelId && hasToken == it.hasToken &&
                cleaned.openAiProtocol == previous.openAiProtocol) it.readiness
                else buildBaselineReadiness(cleaned, hasToken, computeWorkMode(it.companion)),
            notice = if (extraKeys.isEmpty()) it.notice
            else "The first key is your main key. The others (${backupLabels(cleaned).size}) are backup keys. " +
                "Turn on Use backup keys to try them."
        )
    }
    rememberChatConnection(cleaned)
}

/**
 * Tests the saved connection. With a key, the chosen model gets one real message with room for one token, because a
 * key can pass a list check and still not chat. A server without a key is only asked for its models: a message could
 * make it load one. [tell] shows a problem as a notice, for when the page that started the test has closed.
 */
fun ChatViewModel.testConnection(tell: Boolean = false) {
    val config = _uiState.value.relayConfig
    val key = credentialStore.getToken(config)
    if (key.isNullOrBlank() || HttpGeminiHydrogenRelayBackend.isWifiModelHost(config.effectiveBaseUrl)) return checkRelayHealth()
    if (_uiState.value.isCheckingHealth) return
    _uiState.update { it.copy(isCheckingHealth = true) }
    viewModelScope.launch {
        val problem = ModelTest.run(backend, config, key, clock())
        // Another connection or key was saved meanwhile. This answer isn't about it.
        val stale = _uiState.value.relayConfig != config || credentialStore.getToken(config) != key
        if (stale) {
            _uiState.update { it.copy(isCheckingHealth = false) }
            return@launch
        }
        val now = clock()
        val baseline = buildBaselineReadiness(config, true, computeWorkMode(_uiState.value.companion))
        val readiness = if (problem == null) baseline.copy(
            relayReachable = VerificationState.PASS,
            authenticated = VerificationState.PASS,
            textGeneration = VerificationState.PASS,
            lastVerifiedAtEpochMs = now,
            statusDetail = ModelTest.ANSWERED
        ) else updateReadinessForError(baseline, config, hasToken = true, error = problem, now = now).let {
            // Busy or over a limit says nothing about the model. Anything else means this model won't chat.
            if (it.authenticated == VerificationState.PASS || problem.category == ProviderErrorCategory.SERVER_5XX) it
            else it.copy(textGeneration = VerificationState.FAIL)
        }
        _uiState.update {
            it.copy(isCheckingHealth = false, readiness = readiness, notice = if (tell && problem != null) problem.userMessage else it.notice)
        }
    }
}

/**
 * Adds backup keys for the active service. A paste may hold several keys, one per line. It needs a saved main
 * key, and repeats are ignored.
 */
fun ChatViewModel.addBackupKey(key: String) {
    val config = _uiState.value.relayConfig
    val main = credentialStore.getToken(config)
    val pasted = ProviderPresets.splitPastedKeys(key)
    if (main.isNullOrBlank() || pasted.isEmpty()) return
    credentialStore.setBackupTokens(config, cleanBackupTokens(credentialStore.getBackupTokens(config) + pasted, main))
    _uiState.update { it.copy(backupKeyLabels = backupLabels(config), backupKeysEnabled = credentialStore.backupKeysEnabled(config)) }
}

/** Turns backup keys on or off for the active service. Off by default, so a new key is never tried unasked. */
fun ChatViewModel.setBackupKeysEnabled(enabled: Boolean) {
    val config = _uiState.value.relayConfig
    credentialStore.setBackupKeysEnabled(config, enabled)
    _uiState.update { it.copy(backupKeysEnabled = credentialStore.backupKeysEnabled(config)) }
}

fun ChatViewModel.removeBackupKey(index: Int) {
    val config = _uiState.value.relayConfig
    val current = credentialStore.getBackupTokens(config)
    if (index !in current.indices) return
    credentialStore.setBackupTokens(config, current.filterIndexed { i, _ -> i != index })
    _uiState.update { it.copy(backupKeyLabels = backupLabels(config), backupKeysEnabled = credentialStore.backupKeysEnabled(config)) }
}

/** Remove only the active service's key, leaving other providers and their credentials untouched. */
fun ChatViewModel.deleteActiveProviderCredential() {
    val config = _uiState.value.relayConfig
    credentialStore.setToken(config, null)
    credentialStore.setBackupTokens(config, emptyList())
    credentialStore.setBackupKeysEnabled(config, false)
    _uiState.update {
        it.copy(
            hasToken = false,
            maskedTokenLabel = maskSecretToken(null),
            backupKeyLabels = emptyList(),
            backupKeysEnabled = false,
            readiness = buildBaselineReadiness(config, false, computeWorkMode(it.companion))
        )
    }
}

/**
 * Removes the key and backup keys saved for one service the owner deleted from the model menu. Keys for every
 * other service stay. The active service is never touched here; the menu switches away from it first.
 */
fun ChatViewModel.deleteProviderCredential(route: ProviderRoute, url: String) {
    val target = providerDraft(route, url)
    val binding = CredentialBinding.forConfig(target) ?: return
    if (binding == CredentialBinding.forConfig(_uiState.value.relayConfig)) return
    credentialStore.setToken(target, null)
    credentialStore.setBackupTokens(target, emptyList())
    credentialStore.setBackupKeysEnabled(target, false)
}

/** Discovery never changes the active chat connection or saves the pasted key. */
private fun ChatViewModel.providerDraft(route: ProviderRoute, url: String, model: String = ""): RelayConfig =
    _uiState.value.relayConfig.copy(route = route, baseUrl = url, modelId = model)

fun ChatViewModel.savedDraftKeyLabel(route: ProviderRoute, url: String): String? =
    credentialStore.getToken(providerDraft(route, url))?.takeIf { it.isNotBlank() }?.let(::maskSecretToken)

suspend fun ChatViewModel.browseDraftModels(route: ProviderRoute, url: String, model: String, pasted: String?): ModelListUiState {
    val config = providerDraft(route, url, model)
    val token = pasted?.let { ProviderPresets.splitPastedKeys(it).firstOrNull() }
        ?: credentialStore.getToken(config)
    return loadCatalog(url) { backend.listModels(config, token) }
}

fun ChatViewModel.loadModelList() {
    val state = _uiState.value
    if (state.modelList.isLoading) return
    val config = state.relayConfig
    val generation = ++modelListGeneration
    val token = credentialStore.getToken(config)
    _uiState.update { it.copy(modelList = ModelListUiState(isLoading = true, baseUrl = config.baseUrl)) }
    viewModelScope.launch {
        val listed = loadCatalog(config.baseUrl) { backend.listModels(config, token) }
        if (generation != modelListGeneration) return@launch
        val current = _uiState.value.relayConfig
        if (current.route != config.route || current.effectiveBaseUrl != config.effectiveBaseUrl ||
            credentialStore.getToken(config) != token) {
            _uiState.update { it.copy(modelList = ModelListUiState()) }
            return@launch
        }
        val catalog = listed.reasoningModelIds
        val updated = if (catalog != null && com.hydrogen.ai.model.ReasoningPolicy.isOpenRouter(current.effectiveBaseUrl))
            normalizeReasoning(current.copy(openRouterReasoningModels = catalog)) else current
        if (updated != current) configStore.saveConfig(updated)
        _uiState.update { it.copy(modelList = listed, relayConfig = updated) }
    }
}

internal fun ChatViewModel.backupLabels(config: RelayConfig): List<String> =
    runCatching { credentialStore.getBackupTokens(config) }.getOrDefault(emptyList()).map(::maskSecretToken)

internal fun ChatViewModel.updateReadinessForError(
    current: ProviderReadiness,
    config: RelayConfig,
    hasToken: Boolean,
    error: ProviderError,
    now: Long
): ProviderReadiness {
    val configured = config.isConfigured && credentialReady(config, hasToken)
    return when (error.category) {
        com.hydrogen.ai.model.ProviderErrorCategory.UNCONFIGURED -> current.copy(
            configured = false,
            relayReachable = VerificationState.UNKNOWN,
            authenticated = VerificationState.UNKNOWN,
            lastVerifiedAtEpochMs = now,
            // The chat error says "tap Set up"; this text is also shown inside Set up, so use the
            // neutral setup status rather than repeating that instruction there.
            statusDetail = buildBaselineReadiness(config, hasToken).statusDetail
        )
        com.hydrogen.ai.model.ProviderErrorCategory.NETWORK_TIMEOUT -> current.copy(
            configured = configured,
            relayReachable = VerificationState.FAIL,
            lastVerifiedAtEpochMs = now,
            statusDetail = error.userMessage
        )
        com.hydrogen.ai.model.ProviderErrorCategory.UNAUTHORIZED_RELAY_401,
        com.hydrogen.ai.model.ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401,
        com.hydrogen.ai.model.ProviderErrorCategory.FORBIDDEN_403 -> current.copy(
            configured = configured,
            relayReachable = VerificationState.PASS,
            authenticated = VerificationState.FAIL,
            lastVerifiedAtEpochMs = now,
            statusDetail = error.userMessage
        )
        com.hydrogen.ai.model.ProviderErrorCategory.QUOTA_DAILY_429,
        com.hydrogen.ai.model.ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429 -> current.copy(
            configured = configured,
            relayReachable = VerificationState.PASS,
            authenticated = VerificationState.PASS,
            lastVerifiedAtEpochMs = now,
            statusDetail = error.userMessage
        )
        com.hydrogen.ai.model.ProviderErrorCategory.SERVER_5XX -> current.copy(
            configured = configured,
            relayReachable = VerificationState.PASS,
            lastVerifiedAtEpochMs = now,
            statusDetail = error.userMessage
        )
        else -> current.copy(
            configured = configured,
            lastVerifiedAtEpochMs = now,
            statusDetail = error.userMessage
        )
    }
}

/**
 * Relay route pointed at the user's own model server (e.g. LM Studio), where a token is optional: on this PC
 * (loopback/emulator) or on the home Wi-Fi, where a token is never sent at all.
 */
internal fun isLocalRelay(config: RelayConfig): Boolean =
    config.route == ProviderRoute.GEMINI_HYDROGEN_RELAY &&
        (HttpGeminiHydrogenRelayBackend.isLoopbackOrEmulatorHost(config.effectiveBaseUrl) ||
            HttpGeminiHydrogenRelayBackend.isWifiModelHost(config.effectiveBaseUrl))

/** True when a token is set, or the route is a local relay that does not need one. Never true for remote hosts without a token. */
internal fun credentialReady(config: RelayConfig, hasToken: Boolean): Boolean =
    hasToken || isLocalRelay(config) || ((config.route == ProviderRoute.LOCAL_OFFLINE || config.route == ProviderRoute.PC_MODEL) && config.isConfigured)

internal fun buildBaselineReadiness(
    config: RelayConfig,
    hasToken: Boolean,
    workMode: VerificationState = VerificationState.UNAVAILABLE
): ProviderReadiness {
    val configured = config.isConfigured && credentialReady(config, hasToken)
    val detail = when (config.route) {
        ProviderRoute.LOCAL_OFFLINE ->
            if (configured) "" else "The on-device model isn't installed yet. Pick another way to run your AI."
        ProviderRoute.PC_MODEL ->
            if (configured) "Set to ${config.modelId} on your paired PC. Not tested yet." else "Choose a model on your PC to start chatting."
        ProviderRoute.ANTHROPIC_MESSAGES -> when {
            !hasToken -> "Add your Anthropic-compatible API key to start chatting."
            else -> "Set to ${config.modelId} with the Anthropic format. Not tested yet."
        }
        ProviderRoute.GOOGLE_AI_STUDIO_DIRECT -> when {
            !hasToken -> "Add your Google AI Studio API key to start chatting."
            else -> "Set to ${config.modelId} with Google AI Studio. Not tested yet."
        }
        ProviderRoute.GEMINI_HYDROGEN_RELAY -> when {
            config.baseUrl.isBlank() -> "Orbit isn't connected to a model yet. Choose a model to start chatting."
            !hasToken && isLocalRelay(config) ->
                "Set to ${config.modelId} on your own computer. Not tested yet."
            !hasToken -> "Server address saved. Add its access token to start chatting."
            else -> "Set to ${config.modelId}. Not tested yet."
        }
    }
    return ProviderReadiness(
        configured = configured,
        workMode = workMode,
        statusDetail = detail
    )
}
