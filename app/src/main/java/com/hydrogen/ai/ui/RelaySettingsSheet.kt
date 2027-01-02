package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitSwitch
import com.hydrogen.ai.ui.components.OrbitNote
import com.hydrogen.ai.ui.components.OrbitFilterChip
import com.hydrogen.ai.ui.components.orbitToggle
import com.hydrogen.ai.ui.components.OrbitSheet
import com.hydrogen.ai.ui.components.OrbitListRow
import com.hydrogen.ai.ui.components.OrbitTextField
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent

import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.heightIn
import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hydrogen.ai.desktop.DeskModelDraft
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitSearchField
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.data.MAX_BACKUP_KEYS
import com.hydrogen.ai.data.CredentialBinding
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.model.GoogleModelCatalog
import com.hydrogen.ai.model.HydrogenDefaults
import com.hydrogen.ai.model.LocalServerPresets
import com.hydrogen.ai.model.ProviderCapabilities
import com.hydrogen.ai.model.ProviderCatalog
import com.hydrogen.ai.model.ProviderCode
import com.hydrogen.ai.model.PresetGroup
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ConnectionProblem
import com.hydrogen.ai.model.ConnectionInput
import com.hydrogen.ai.model.ProviderPresets
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.OpenAiProtocol
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.WebSearch
import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.model.SavedConnections
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.model.VerificationState

private const val GOOGLE_KEY_PAGE = "https://aistudio.google.com/apikey"

/** Display endpoint identity without exposing URL credentials, query parameters, or fragments. */
internal fun savedProviderEndpoint(target: SavedConnection): String {
    if (target.route == ProviderRoute.GOOGLE_AI_STUDIO_DIRECT) return SavedConnections.serverLabel(target)
    val uri = runCatching { java.net.URI(target.baseUrl) }.getOrNull() ?: return "Saved server"
    val host = uri.host?.lowercase(java.util.Locale.ROOT) ?: return "Saved server"
    return host + (if (uri.port >= 0) ":" + uri.port else "") +
        uri.rawPath.orEmpty().trimEnd('/')
}

/** Where each service hands out keys, so "Get a key" opens the right page. Services not listed show no link. */
internal fun keyPageFor(preset: ProviderPreset): String? = when (preset) {
    ProviderPreset.GOOGLE_GEMINI -> GOOGLE_KEY_PAGE
    ProviderPreset.ANTHROPIC -> "https://console.anthropic.com/settings/keys"
    ProviderPreset.OPENAI -> "https://platform.openai.com/api-keys"
    ProviderPreset.OPENROUTER -> "https://openrouter.ai/keys"
    ProviderPreset.GROQ -> "https://console.groq.com/keys"
    ProviderPreset.MISTRAL -> "https://console.mistral.ai/api-keys"
    ProviderPreset.DEEPSEEK -> "https://platform.deepseek.com/api_keys"
    ProviderPreset.XAI -> "https://console.x.ai"
    else -> null
}
private const val MAX_MODEL_CHOICES = 8

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun RelaySettingsSheet(
    relayConfig: RelayConfig,
    hasToken: Boolean,
    maskedTokenLabel: String,
    capabilities: ProviderCapabilities,
    readiness: ProviderReadiness,
    isCheckingHealth: Boolean,
    onDismiss: () -> Unit,
    onSave: (
        route: ProviderRoute,
        baseUrl: String,
        modelId: String,
        token: String?,
        maxContextTokens: Int,
        maxImages: Int,
        streamingEnabled: Boolean,
        rememberTokenInKeystore: Boolean,
        webSearchEnabled: Boolean,
        reasoningMode: ReasoningMode,
        discoveredReasoningModels: Set<String>?,
        openAiProtocol: com.hydrogen.ai.model.OpenAiProtocol
    ) -> Unit,
    /** Tests what was just saved. True when the sheet closes at once, so a problem has to show in the chat. */
    onCheckHealth: (closing: Boolean) -> Unit,
    onDeleteCredential: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    onBrowseModels: suspend (ProviderRoute, String, String, String?) -> ModelListUiState = { _, _, _, _ -> ModelListUiState() },
    savedKeyFor: (ProviderRoute, String) -> String? = { _, _ -> null },
    /** Opens the sheet on this provider card (first-run setup); null keeps the saved provider. */
    initialPreset: ProviderPreset? = null,
    /** The person asked for a key from [initialPreset]: open its key page once, unless a key is already saved. */
    keyPageOnOpen: Boolean = false,
    startWithCatalog: Boolean = false,
    /** A deliberate choice from a live Desktop connection. Never written into SavedState. */
    initialPcServer: DeskModelDraft? = null,
    /** Private host for one-tap Wi-Fi choices. Never infer it from an unverified pairing draft. */
    pcWifiHost: String? = null,
    /** Masked backup keys for the saved service, in the order they are tried. */
    backupKeyLabels: List<String> = emptyList(),
    onAddBackupKey: (String) -> Unit = {},
    onRemoveBackupKey: (Int) -> Unit = {},
    backupKeysEnabled: Boolean = false,
    onBackupKeysEnabled: (Boolean) -> Unit = {},
    savedConnections: List<SavedConnection> = emptyList(),
    onSwitchSaved: (SavedConnection) -> Unit = {},
    phoneReplyBusy: Boolean = false
) {
    val uiResources = LocalResources.current
    val chooseRegistered: (String) -> Unit = { id ->
        if (!isCheckingHealth) {
            onSave(ProviderRoute.LOCAL_OFFLINE, "", id, null, relayConfig.maxContextTokensBudget,
                relayConfig.maxImagesPerRequest, relayConfig.streamingEnabled, relayConfig.rememberTokenInKeystore,
                false, ReasoningMode.AUTO, null, OpenAiProtocol.CHAT_COMPLETIONS)
            onDismiss()
        }
    }
    // "Find models" saves the draft first, which changes relayConfig. A blank model is stored as the relay
    // placeholder, so detect() alone would flip the sheet from Custom/LM Studio to "Self-hosted relay" and put
    // the placeholder back in the model box. While the sheet is open, the card the user saved with wins.
    var savedWith by remember { mutableStateOf<ProviderPreset?>(null) }
    var savedWithUrl by remember { mutableStateOf<String?>(null) }
    val savedPreset = remember(relayConfig, savedWith, savedWithUrl) {
        savedWith?.takeIf {
            it.route == relayConfig.route && savedWithUrl == relayConfig.effectiveBaseUrl
        } ?: ProviderPresets.detect(relayConfig)
    }
    // Seed on the first frame, even when the previous connection used the same provider.
    // Explicit saves below own subsequent recompositions; a server suggestion is not a verified model.
    val seed = initialPcServer.takeIf { savedWith == null }
    var preset by remember(relayConfig) { mutableStateOf(seed?.preset ?: savedPreset) }
    var baseUrl by remember(relayConfig) { mutableStateOf(seed?.baseUrl ?: relayConfig.baseUrl.takeUnless { relayConfig.route == ProviderRoute.PC_MODEL }.orEmpty()) }
    // A blank model is stored as the relay placeholder; don't show that for LM Studio/Ollama/Custom.
    var modelId by remember(relayConfig) {
        mutableStateOf(
            if (seed != null) "" else if (savedPreset.defaultModelId.isEmpty() &&
                relayConfig.modelId.trim() == com.hydrogen.ai.model.HydrogenDefaults.PRIMARY_MODEL_ID
            ) "" else relayConfig.modelId
        )
    }
    var maxContextText by remember(relayConfig) { mutableStateOf(relayConfig.maxContextTokensBudget.toString()) }
    var maxImagesText by remember(relayConfig) { mutableStateOf(
        relayConfig.maxImagesPerRequest.takeIf { it > 0 }?.toString().orEmpty()
    ) }
    var streamingEnabled by remember(relayConfig) { mutableStateOf(relayConfig.streamingEnabled) }
    var rememberKey by remember(relayConfig) { mutableStateOf(relayConfig.rememberTokenInKeystore || !relayConfig.isConfigured) }
    var reasoningMode by remember(relayConfig) { mutableStateOf(if (seed != null) ReasoningMode.AUTO else relayConfig.reasoningMode) }
    var openAiProtocol by remember(relayConfig) {
        mutableStateOf(if (seed != null) OpenAiProtocol.CHAT_COMPLETIONS else relayConfig.openAiProtocol)
    }
    var openRouterFreeOnly by rememberSaveable { mutableStateOf(savedPreset != ProviderPreset.OPENROUTER || ProviderPresets.isOpenRouterFreeModel(relayConfig.modelId)) }
    val effectiveUrl = if (preset.showsBaseUrl) ProviderPresets.normalizeBaseUrl(baseUrl) else preset.defaultBaseUrl
    val searchProvider = WebSearch.supportedBy(preset.route, effectiveUrl, modelId, openAiProtocol)
    var webSearch by remember(relayConfig, preset, effectiveUrl, modelId, openAiProtocol) {
        mutableStateOf(searchProvider != null && searchProvider == WebSearch.supportedBy(relayConfig) &&
            relayConfig.webSearchEnabled && relayConfig.modelId == modelId.trim())
    }
    val credentialDraftKey = CredentialBinding.forConfig(relayConfig.copy(route = preset.route, baseUrl = effectiveUrl))
        ?: "${preset.route.name}|$effectiveUrl"
    // A sheet can stay composed while a saved connection replaces relayConfig. Keep unsaved keys
    // in memory only, and discard them whenever their destination changes, including URL edits.
    // Scanned models belong to the reviewed address. Only the separate key field supplies credentials.
    var scanned by remember { mutableStateOf<ProviderCode?>(null) }
    var tokenInput by remember(credentialDraftKey) { mutableStateOf("") }
    var validationError by remember(credentialDraftKey) { mutableStateOf<ConnectionProblem?>(null) }
    var showAdvanced by remember { mutableStateOf(false) }
    var providerSearch by rememberSaveable { mutableStateOf("") }
    var modelSearch by rememberSaveable(preset) { mutableStateOf("") }
    var showAllHosted by rememberSaveable { mutableStateOf(false) }
    var showMoreProviders by rememberSaveable { mutableStateOf(false) }
    var showAllSaved by rememberSaveable { mutableStateOf(false) }
    var showCatalog by rememberSaveable { mutableStateOf(startWithCatalog || !relayConfig.isConfigured) }
    var confirmDeleteCredential by remember(credentialDraftKey) { mutableStateOf(false) }
    var showBackups by remember(credentialDraftKey) { mutableStateOf(false) }
    var backupInput by remember(credentialDraftKey) { mutableStateOf("") }
    var browseRequest by remember { mutableIntStateOf(0) }
    val onWifi = preset.showsBaseUrl && LocalServerPresets.isWifiServer(effectiveUrl)
    val storedKeyLabel = if (onWifi) null else savedKeyFor(preset.route, effectiveUrl)
    var modelList by remember(preset, effectiveUrl, tokenInput, scanned) {
        val known = scanned?.takeIf { it.preset == preset && it.address == effectiveUrl }?.models.orEmpty()
        mutableStateOf(if (known.isEmpty()) ModelListUiState() else ModelListUiState(baseUrl = effectiveUrl, modelIds = known))
    }
    val catalogContext = LocalContext.current
    val catalogCopy = remember(catalogContext, uiResources.configuration) { ProviderCopy(catalogContext, uiResources) }
    LaunchedEffect(preset, effectiveUrl, tokenInput, browseRequest) {
        if (browseRequest == 0 || !modelList.isLoading) return@LaunchedEffect
        modelList = onBrowseModels(preset.route, effectiveUrl, modelId, if (onWifi) null else tokenInput.ifBlank { null })
    }
    val focusManager = LocalFocusManager.current
    @Suppress("DEPRECATION")
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current

    fun choose(next: ProviderPreset) {
        showCatalog = false
        focusManager.clearFocus()
        if (next == preset) return
        preset = next
        validationError = null
        tokenInput = ""
        confirmDeleteCredential = false
        showBackups = false
        backupInput = ""
        modelSearch = ""
        showAdvanced = false
        openRouterFreeOnly = true
        val isSaved = next == savedPreset
        baseUrl = if (isSaved) relayConfig.baseUrl else next.defaultBaseUrl
        modelId = if (isSaved) relayConfig.modelId else next.defaultModelId
        reasoningMode = if (isSaved) relayConfig.reasoningMode else ReasoningMode.AUTO
        openAiProtocol = if (isSaved) relayConfig.openAiProtocol else com.hydrogen.ai.model.OpenAiProtocol.CHAT_COMPLETIONS
    }

    /** Fills in the page from a code the person has just looked over. Saving and testing stay their own taps. */
    fun useCode(code: ProviderCode, model: String) {
        choose(code.preset)
        showCatalog = false
        scanned = code
        tokenInput = ""
        validationError = null
        if (code.preset.showsBaseUrl) baseUrl = code.address
        modelId = model
        openAiProtocol = code.protocol
        reasoningMode = ReasoningMode.AUTO
        openRouterFreeOnly = model.isBlank() || ProviderPresets.isOpenRouterFreeModel(model)
    }

    // Survives a trip to the browser, but never holds the key itself.
    var keyPageFrom by rememberSaveable { mutableStateOf<ProviderPreset?>(null) }
    var keyPageFailed by rememberSaveable { mutableStateOf(false) }
    var pasteNote by remember(credentialDraftKey) { mutableStateOf<Int?>(null) }
    var pasteBottom by remember { mutableIntStateOf(0) }
    fun openKeyPage(from: ProviderPreset) {
        val page = keyPageFor(from) ?: return
        keyPageFailed = !openWebPage(catalogContext, page)
        keyPageFrom = from
        pasteNote = null
    }
    // Reads the clipboard only from a tap on Paste key.
    fun pasteKey() {
        val copied = clipboard.getText()?.text?.trim().orEmpty()
        val keys = copiedKeys(copied)
        if (keys != null) { tokenInput = keys; validationError = null }
        pasteNote = when {
            keys != null -> R.string.setup_paste_done
            copied.isEmpty() -> R.string.setup_paste_empty
            else -> R.string.setup_paste_not_a_key
        }
    }

    LaunchedEffect(initialPreset) {
        initialPreset?.let {
            choose(it)
            // Only the first-run free-key offer starts on Flash-Lite. Never replace a saved choice.
            // The auto-open flag is transient; the non-secret page marker survives Android reclaiming the app.
            if (it == ProviderPreset.GOOGLE_GEMINI && !relayConfig.isConfigured && (keyPageOnOpen || keyPageFrom == it)) {
                modelId = GoogleModelCatalog.FREE_SETUP_MODEL
            }
            if (keyPageOnOpen && keyPageFrom == null && savedKeyFor(it.route, it.defaultBaseUrl) == null) openKeyPage(it)
        }
    }

    fun persistDraftIfValid(requireModel: Boolean = true): Boolean {
        if (preset == ProviderPreset.OPENROUTER && openRouterFreeOnly &&
            modelId.isNotBlank() && !ProviderPresets.isOpenRouterFreeModel(modelId)
        ) {
            validationError = ConnectionProblem.FREE_ONLY
            return false
        }
        ProviderPresets.validate(preset, baseUrl, modelId, requireModel)?.let {
            validationError = it
            return false
        }
        val targetUrl = if (preset.showsBaseUrl) ProviderPresets.normalizeBaseUrl(baseUrl) else preset.defaultBaseUrl
        val needsKey = preset.keyRequired && !LocalServerPresets.isLocalServer(targetUrl) &&
            !LocalServerPresets.isWifiServer(targetUrl)
        if (needsKey && ProviderPresets.splitPastedKeys(tokenInput).isEmpty() &&
            savedKeyFor(preset.route, targetUrl) == null) {
            validationError = ConnectionProblem.MISSING_KEY
            return false
        }
        val contextTokens = maxContextText.toIntOrNull()
        // Empty means automatic: the provider's own image limit.
        val imageLimit = if (maxImagesText.isBlank()) com.hydrogen.ai.model.ImageLimits.AUTOMATIC else maxImagesText.toIntOrNull()
        if (contextTokens == null || !contextTokensAllowed(contextTokens) || imageLimit == null || imageLimit < 0 ||
            imageLimit > com.hydrogen.ai.model.ImageLimits.MAX_SETTING
        ) {
            validationError = ConnectionProblem.NUMERIC_LIMIT
            showAdvanced = true
            return false
        }
        validationError = null
        savedWith = preset
        val chosenUrl = if (preset.showsBaseUrl) ProviderPresets.normalizeBaseUrl(baseUrl) else preset.defaultBaseUrl
        savedWithUrl = chosenUrl
        onSave(
            preset.route,
            chosenUrl,
            modelId,
            if (LocalServerPresets.isWifiServer(chosenUrl)) null else tokenInput.ifBlank { null },
            contextTokens,
            imageLimit,
            streamingEnabled,
            rememberKey,
            webSearch && searchProvider != null,
            reasoningMode.takeIf { it in reasoningOptions(preset.route, chosenUrl, modelId,
                modelList.reasoningModelIds ?: relayConfig.openRouterReasoningModels) } ?: ReasoningMode.AUTO,
            modelList.reasoningModelIds,
            if (preset.route == ProviderRoute.GEMINI_HYDROGEN_RELAY) openAiProtocol
            else com.hydrogen.ai.model.OpenAiProtocol.CHAT_COMPLETIONS
        )
        tokenInput = ""
        return true
    }

    val space = OrbitTheme.space
    val catalogScroll = rememberScrollState()
    val detailsScroll = rememberScrollState()
    val resultRequester = remember { BringIntoViewRequester() }
    var awaitingTestResult by remember { mutableStateOf(false) }
    // After "Save and test" the result lands below the button, often off screen: scroll to it.
    LaunchedEffect(isCheckingHealth, readiness.lastVerifiedAtEpochMs) {
        if (awaitingTestResult && !isCheckingHealth && readiness.lastVerifiedAtEpochMs != null) {
            awaitingTestResult = false
            kotlinx.coroutines.yield()
            runCatching { resultRequester.bringIntoView() }
        }
    }
    LaunchedEffect(preset, showCatalog, keyPageFrom) {
        if (showCatalog) return@LaunchedEffect
        detailsScroll.scrollTo(0)
        // Back from the key page, Paste key is what comes next.
        if (keyPageFrom == preset) {
            // The sheet may still be opening: wait until the button has a place.
            androidx.compose.runtime.withFrameNanos { }
            val hidden = snapshotFlow { if (detailsScroll.viewportSize == 0 || pasteBottom == 0) null else pasteBottom - detailsScroll.viewportSize }
                .filterNotNull().first()
            detailsScroll.scrollTo(hidden.coerceAtLeast(0))
        }
    }
    OrbitSheet(
        onDismiss = onDismiss,
        properties = ModalBottomSheetProperties(securePolicy =
            if (initialPcServer != null) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(if (showCatalog) catalogScroll else detailsScroll)
                .padding(horizontal = space.xxl)
                .padding(bottom = space.xxxl),
            verticalArrangement = Arrangement.spacedBy(space.l)
        ) {
            Text(
                if (showCatalog) uiResources.getString(R.string.ui_choose_a_provider) else preset.displayTitle(uiResources),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = when {
                    showCatalog -> uiResources.getString(R.string.ui_connect_a_hosted_service_or_a_model_on_your)
                    !preset.keyRequired -> uiResources.getString(R.string.ui_enter_the_server_address_and_choose_a_model)
                    else -> uiResources.getString(R.string.ui_choose_a_model_and_add_your_key_orbit_saves)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // Keep deep-linked provider setup, key return and the paired-server review on their own task.
            if (initialPreset == null && initialPcServer == null && !keyPageOnOpen && providerSearch.isBlank()) {
                PhoneModelComparison(selected = relayConfig.modelId.takeIf { relayConfig.route == ProviderRoute.LOCAL_OFFLINE }.orEmpty(),
                    busy = phoneReplyBusy || isCheckingHealth) { id ->
                    onSave(ProviderRoute.LOCAL_OFFLINE, "", id, null, relayConfig.maxContextTokensBudget,
                        relayConfig.maxImagesPerRequest, relayConfig.streamingEnabled, relayConfig.rememberTokenInKeystore,
                        false, ReasoningMode.AUTO, null, OpenAiProtocol.CHAT_COMPLETIONS)
                    onDismiss()
                }
            }
            val draft = matchConnectionDraft(
                relayConfig, savedPreset, preset, effectiveUrl, modelId, openAiProtocol, tokenInput.isNotBlank()
            )
            val sameEndpoint = draft != ConnectionMatch.DIFFERENT
            val currentConnection = draft == ConnectionMatch.CURRENT
            val checked = verifiedConnection(readiness, currentConnection)
            val fieldStates = connectionFieldStates(validationError)
            if (showCatalog) {
            OrbitSearchField(
                value = providerSearch,
                onValueChange = { providerSearch = it },
                label = uiResources.getString(R.string.ui_find_a_provider),
                clearDescription = uiResources.getString(R.string.ui_clear_provider_search)
            )
            PcModelChoices(rememberPcModels(), providerSearch, relayConfig, enabled = !isCheckingHealth && !phoneReplyBusy) { target ->
                onSave(ProviderRoute.PC_MODEL, target.server.url, target.model, null, relayConfig.maxContextTokensBudget,
                    relayConfig.maxImagesPerRequest, relayConfig.streamingEnabled, relayConfig.rememberTokenInKeystore,
                    false, ReasoningMode.AUTO, null, OpenAiProtocol.CHAT_COMPLETIONS)
                onDismiss()
            }
            if (providerSearch.isBlank()) PhoneModelSettingsGroup(chooseRegistered.takeUnless { isCheckingHealth })
            val savedMatches = searchConnections(SavedConnections.favoritesFirst(savedConnections), providerSearch)
            if (savedMatches.isNotEmpty()) {
                SectionLabel(uiResources.getString(R.string.ui_saved_connections))
                val visibleSaved = if (showAllSaved || providerSearch.isNotBlank()) savedMatches else savedMatches.take(6)
                visibleSaved.forEach { target ->
                    OrbitListRow(
                        title = target.label.ifBlank { target.modelId },
                        subtitle = if (target.label.isBlank()) savedProviderEndpoint(target)
                            else "${target.modelId}, ${savedProviderEndpoint(target)}",
                        onClick = {
                            focusManager.clearFocus()
                            tokenInput = ""
                            backupInput = ""
                            validationError = null
                            confirmDeleteCredential = false
                            showBackups = false
                            showCatalog = false
                            onSwitchSaved(target)
                        }
                    )
                }
                if (providerSearch.isBlank() && savedMatches.size > 6) {
                    TextButton(onClick = { showAllSaved = !showAllSaved }, contentPadding = CatalogLinkPadding) {
                        Text(if (showAllSaved) uiResources.getString(R.string.ui_show_fewer_saved_connections) else uiResources.getString(R.string.ui_show_all_saved_connections))
                    }
                }
            }
            if (providerSearch.isBlank()) ProviderCodeImport(::useCode)
            val matching = ProviderCatalog.search(providerSearch).toSet()
            val groups = ProviderPreset.entries.filter { item ->
                item in matching || listOf(item.displayTitle(uiResources), uiResources.getString(item.descriptionRes()),
                    uiResources.getString(item.group.heading())).any { it.contains(providerSearch.trim(), ignoreCase = true) }
            }.groupBy { it.group }
            val showOthers = showMoreProviders || providerSearch.isNotBlank()
            if (groups.isEmpty() && savedMatches.isEmpty()) {
                Text(
                    uiResources.getString(R.string.ui_no_providers_match_try_another_name_or_add_a),
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = { providerSearch = ""; choose(ProviderPreset.CUSTOM) }, contentPadding = CatalogLinkPadding) {
                    Text(uiResources.getString(R.string.ui_choose_custom))
                }
            }
            groups.forEach { (group, options) ->
                if (group != PresetGroup.HOSTED && !showOthers) return@forEach
                val shown = if (group == PresetGroup.HOSTED && providerSearch.isBlank() && !showAllHosted) {
                    options.filter { it in ProviderPresets.FEATURED_HOSTED || it == preset }
                } else options
                val collapsedHosted = group == PresetGroup.HOSTED && providerSearch.isBlank() && !showAllHosted
                Text(
                    if (collapsedHosted) uiResources.getString(R.string.ui_main_services) else uiResources.getString(R.string.ui_2_d, uiResources.getString(group.heading()), options.size),
                    modifier = Modifier.semantics { heading() },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium
                )
                Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
                    shown.forEach { option ->
                        ProviderOptionRow(
                            preset = option,
                            selected = relayConfig.isConfigured && option == savedPreset,
                            onClick = { choose(option) }
                        )
                    }
                }
                if (group == PresetGroup.HOSTED && providerSearch.isBlank() &&
                    options.size > ProviderPresets.FEATURED_HOSTED.size) {
                    TextButton(onClick = { showAllHosted = !showAllHosted }, contentPadding = CatalogLinkPadding) {
                        Text(if (showAllHosted) uiResources.getString(R.string.ui_show_fewer_services) else uiResources.getString(R.string.ui_see_all_hosted_services))
                    }
                }
            }
                if (providerSearch.isBlank()) {
                    TextButton(onClick = { showMoreProviders = !showMoreProviders }, contentPadding = CatalogLinkPadding) {
                        Text(if (showMoreProviders) uiResources.getString(R.string.ui_hide_local_servers_and_custom) else uiResources.getString(R.string.ui_more_local_servers_and_custom))
                    }
                }
                if (showOthers) {
                    TextButton(onClick = {
                        choose(ProviderPreset.CUSTOM)
                        baseUrl = ""
                        modelId = ""
                        tokenInput = ""
                        openAiProtocol = com.hydrogen.ai.model.OpenAiProtocol.CHAT_COMPLETIONS
                        reasoningMode = ReasoningMode.AUTO
                        validationError = null
                    }, contentPadding = CatalogLinkPadding) { Text(uiResources.getString(R.string.ui_add_a_custom_service)) }
                }
            } else {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { showCatalog = true; focusManager.clearFocus() }, contentPadding = CatalogLinkPadding) {
                        Text(uiResources.getString(R.string.ui_all_providers))
                    }
                    if (!preset.showsBaseUrl) Text(
                        preset.hostLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }


            SectionLabel(if (preset.showsBaseUrl) uiResources.getString(R.string.ui_1_server_address) else uiResources.getString(R.string.ui_1_api_key))
            if (preset.showsBaseUrl) {
                val hint = urlHint(preset, baseUrl)
                OrbitTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it; validationError = null },
                    label = uiResources.getString(R.string.ui_server_url),
                    placeholder = if (preset == ProviderPreset.CUSTOM) "https://api.provider.com/v1" else preset.defaultBaseUrl,
                    supportingText = hint?.text(uiResources).orEmpty(),
                    isError = fieldStates.urlHasError,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                hint?.details?.let { OrbitNote(null, uiResources.getString(it)) }
                val pcServers = pcServerChoices(preset, pcWifiHost)
                if (pcServers.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                        pcServers.forEach { (label, url) ->
                            val chosen = ProviderPresets.normalizeBaseUrl(baseUrl).equals(url, ignoreCase = true)
                            OrbitFilterChip(
                                selected = chosen,
                                onClick = { baseUrl = url; validationError = null },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }
            // A custom server on this PC (or the emulator's host) may run without a key, and chat works without one.
            val customOnPc = preset == ProviderPreset.CUSTOM &&
                LocalServerPresets.isLocalServer(ProviderPresets.normalizeBaseUrl(baseUrl))
            val keyStatus = when {
                onWifi -> uiResources.getString(R.string.ui_not_sent_over_wi_fi_use_a_server_with)
                storedKeyLabel != null -> uiResources.getString(R.string.ui_saved_key_leave_blank_to_keep_it, storedKeyLabel)
                preset.keyRequired && !customOnPc -> uiResources.getString(R.string.ui_paste_the_api_key_from_this_provider_you_only)
                else -> uiResources.getString(R.string.ui_optional_for_a_server_on_your_computer)
            }
            val keyPage = keyPageFor(preset)
            // A service with a key page and no saved key gets one clear Paste key instead of the small one in the field.
            val offerPaste = keyPage != null && storedKeyLabel == null
            if (offerPaste) {
                when {
                    preset == ProviderPreset.GOOGLE_GEMINI -> R.string.setup_google_data to R.string.setup_google_data_details
                    preset == ProviderPreset.OPENROUTER && openRouterFreeOnly -> R.string.setup_openrouter_data to R.string.setup_openrouter_data_details
                    else -> null
                }?.let { (text, details) -> OrbitNote(uiResources.getString(text), uiResources.getString(details)) }
                Column(
                    Modifier.fillMaxWidth().onPlaced { pasteBottom = it.positionInParent().y.toInt() + it.size.height },
                    verticalArrangement = Arrangement.spacedBy(space.s)
                ) {
                    if (keyPageFrom == preset) Text(
                        if (keyPageFailed) uiResources.getString(R.string.setup_no_browser, keyPage.removePrefix("https://"))
                        else uiResources.getString(R.string.setup_come_back),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.text
                    )
                    OrbitButton(uiResources.getString(R.string.setup_paste_key), { pasteKey() }, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Tonal)
                    pasteNote?.let {
                        Text(uiResources.getString(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
                    }
                }
            }
            val pastedKeyCount = if (onWifi) 0 else ProviderPresets.splitPastedKeys(tokenInput).size
            if (onWifi) Text(keyStatus, style = MaterialTheme.typography.bodySmall)
            else OrbitTextField(
                value = tokenInput,
                onValueChange = { tokenInput = it; validationError = null; pasteNote = null },
                label = if (storedKeyLabel != null) uiResources.getString(R.string.ui_replace_api_key_optional) else uiResources.getString(preset.keyLabelRes()),
                supportingText = if (pastedKeyCount > 1) uiResources.getString(R.string.ui_1_d_keys_found_the_first_is_your_main, pastedKeyCount)
                        else keyStatus,
                isError = fieldStates.keyHasError,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                singleLine = false,
                maxLines = 3,
                trailingIcon = if (offerPaste) null else ({
                    TextButton(onClick = {
                        clipboard.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let { tokenInput = it; validationError = null }
                    }) { Text(uiResources.getString(R.string.ui_paste)) }
                }),
                modifier = Modifier.fillMaxWidth()
            )
            if (keyPage != null) {
                OrbitButton(
                    uiResources.getString(R.string.ui_get_a_key_from, preset.displayTitle(uiResources)),
                    onClick = { openKeyPage(preset) },
                    modifier = Modifier.fillMaxWidth(),
                    style = OrbitButtonStyle.Secondary
                )
                if (storedKeyLabel == null) Text(
                    uiResources.getString(if (preset == ProviderPreset.GOOGLE_GEMINI) R.string.setup_google_cost else R.string.provider_key_billing),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!onWifi && (preset.keyRequired || storedKeyLabel != null || tokenInput.isNotBlank())) {
                SwitchRow(uiResources.getString(R.string.ui_remember_api_key_on_this_phone), rememberKey) { rememberKey = it }
            }
            if (sameEndpoint && hasToken && !onWifi) {
                if (confirmDeleteCredential) {
                    OrbitProblem(if (backupKeyLabels.isEmpty()) uiResources.getString(R.string.ui_remove_this_service_s_saved_key_other_service_keys) else uiResources.getString(R.string.ui_remove_this_service_s_saved_key_and_its_backup), warning = true, style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(onClick = { confirmDeleteCredential = false }) { Text(uiResources.getString(R.string.saved_prompts_cancel)) }
                        TextButton(onClick = {
                            onDeleteCredential()
                            tokenInput = ""
                            confirmDeleteCredential = false
                        }) { Text(uiResources.getString(R.string.ui_remove_key)) }
                    }
                } else {
                    TextButton(onClick = { confirmDeleteCredential = true }) {
                        Text(uiResources.getString(R.string.ui_remove_saved_api_key))
                    }
                }
            }
            if (sameEndpoint && hasToken && !onWifi) {
                TextButton(onClick = { showBackups = !showBackups }) {
                    Text(
                        if (backupKeyLabels.isEmpty()) uiResources.getString(R.string.ui_add_backup_keys)
                        else uiResources.getString(R.string.ui_backup_keys_65660e, backupKeyLabels.size)
                    )
                }
                if (showBackups) {
                    SwitchRow(uiResources.getString(R.string.backup_keys_use), backupKeysEnabled, onBackupKeysEnabled)
                    OrbitNote(
                        uiResources.getString(R.string.backup_keys_explain),
                        uiResources.getString(R.string.backup_keys_explain_details),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        uiResources.getString(R.string.backup_keys_terms),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    backupKeyLabels.forEachIndexed { index, label ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                uiResources.getString(R.string.ui_backup, index + 1, label),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { onRemoveBackupKey(index) }) { Text(uiResources.getString(R.string.ui_remove)) }
                        }
                    }
                    if (backupKeyLabels.size < MAX_BACKUP_KEYS) {
                        Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
                            OrbitTextField(
                                value = backupInput,
                                onValueChange = { backupInput = it },
                                label = uiResources.getString(R.string.ui_backup_keys),
                                supportingText = uiResources.getString(R.string.ui_paste_one_key_or_several_one_per_line),
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                                singleLine = false,
                                maxLines = 3,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OrbitButton(
                                uiResources.getString(R.string.ui_add),
                                onClick = {
                                    onAddBackupKey(backupInput)
                                    backupInput = ""
                                },
                                enabled = backupInput.isNotBlank(),
                                style = OrbitButtonStyle.Secondary
                            )
                        }
                    }
                }
            }

            SectionLabel(uiResources.getString(R.string.ui_2_choose_a_model))
            if (preset == ProviderPreset.OPENROUTER) {
                OrbitFilterChip(
                    selected = openRouterFreeOnly,
                    onClick = {
                        openRouterFreeOnly = !openRouterFreeOnly
                        if (openRouterFreeOnly && !ProviderPresets.isOpenRouterFreeModel(modelId)) {
                            modelId = ProviderPreset.OPENROUTER.defaultModelId
                        }
                        validationError = null
                    },
                    label = { Text(uiResources.getString(R.string.ui_free_models_only)) }
                )
                Text(
                    text = if (openRouterFreeOnly) {
                        uiResources.getString(R.string.provider_openrouter_free)
                    } else {
                        uiResources.getString(R.string.provider_openrouter_paid)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OrbitTextField(
                value = modelId,
                onValueChange = { modelId = it; validationError = null },
                label = uiResources.getString(R.string.ui_model_id),
                supportingText = uiResources.getString(R.string.ui_select_a_model_below_or_paste_its_exact_api),
                isError = fieldStates.modelHasError,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (preset == ProviderPreset.OPENROUTER && modelList.modelIds.isEmpty()) {
                ModelChoiceList(
                    ids = ProviderPreset.OPENROUTER.suggestedModels,
                    selectedId = modelId.trim(),
                    onPick = { modelId = it; validationError = null }
                )
            }
            val isGoogle = preset == ProviderPreset.GOOGLE_GEMINI
            val listUrl = effectiveUrl
            val listedForThisUrl = modelList.baseUrl == listUrl && !modelList.isLoading
            if (isGoogle && !(listedForThisUrl && modelList.modelIds.isNotEmpty())) {
                ModelChoiceList(ids = GoogleModelCatalog.suggestions, selectedId = modelId.trim(), onPick = { modelId = it })
            }
            run {
                OrbitButton(
                    when {
                        modelList.isLoading -> uiResources.getString(R.string.ui_loading_models)
                        modelList.failed -> uiResources.getString(R.string.ui_try_finding_models_again)
                        preset == ProviderPreset.OPENROUTER -> uiResources.getString(R.string.ui_find_free_and_available_models)
                        isGoogle -> uiResources.getString(R.string.ui_find_models_for_this_key)
                        else -> uiResources.getString(R.string.ui_find_models)
                    },
                    onClick = {
                        val problem = ProviderPresets.validate(preset, baseUrl, modelId, requireModel = false)
                        val needsKey = preset.keyRequired && !LocalServerPresets.isLocalServer(effectiveUrl) &&
                            !LocalServerPresets.isWifiServer(effectiveUrl) && preset != ProviderPreset.OPENROUTER
                        validationError = problem ?: if (needsKey && storedKeyLabel == null &&
                            ProviderPresets.splitPastedKeys(tokenInput).isEmpty()) ConnectionProblem.KEY_FIRST else null
                        if (validationError == null) {
                            focusManager.clearFocus()
                            modelList = ModelListUiState(isLoading = true, baseUrl = effectiveUrl)
                            browseRequest++
                        }
                    },
                    enabled = !modelList.isLoading && effectiveUrl.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    style = OrbitButtonStyle.Secondary
                )
                modelDiscoveryGuidance(
                    preset = preset,
                    effectiveUrl = effectiveUrl,
                    hasKeyAvailable = storedKeyLabel != null || ProviderPresets.splitPastedKeys(tokenInput).isNotEmpty(),
                    isLoading = modelList.isLoading,
                    listedForThisUrl = listedForThisUrl,
                    discoveredCount = modelList.modelIds.size,
                    selectedModelId = modelId.trim()
                )?.takeUnless {
                    // A result-specific message below takes priority over a generic empty hint.
                    listedForThisUrl && modelList.message != null && modelList.modelIds.isEmpty()
                }?.let { guidance ->
                    Text(
                        text = guidance.text(uiResources),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (listedForThisUrl) {
                    modelList.localizedMessage(uiResources, catalogCopy)?.let { message ->
                        Text(
                            text = if (preset == ProviderPreset.OPENROUTER && modelList.modelIds.isNotEmpty()) uiResources.getString(R.string.ui_public_catalog_actual_access_depends_on_your_key_and, message) else message,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                            color = if (modelList.failed) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // Suggestions already appear above the button; don’t duplicate them as server results.
                    val displayedModelIds = when {
                        modelList.failed || modelList.modelIds.isEmpty() -> emptyList()
                        preset == ProviderPreset.OPENROUTER ->
                            ProviderPresets.openRouterModels(modelList.modelIds, openRouterFreeOnly)
                        else -> modelList.modelIds
                    }
                    if (preset == ProviderPreset.OPENROUTER && openRouterFreeOnly && modelList.modelIds.isNotEmpty()) {
                        Text(uiResources.getString(R.string.ui_free_options_shown_other_models_are_hidden, displayedModelIds.size),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (displayedModelIds.isNotEmpty() &&
                        com.hydrogen.ai.model.ModelCatalogSearch.shouldShowSearch(displayedModelIds.size, MAX_MODEL_CHOICES, modelSearch)) {
                        OrbitSearchField(
                            value = modelSearch, onValueChange = { modelSearch = it },
                            label = stringResource(R.string.model_catalog_search),
                            clearDescription = stringResource(R.string.switcher_clear_search)
                        )
                    }
                    val matches = com.hydrogen.ai.model.ModelCatalogSearch.filter(displayedModelIds, modelSearch)
                    if (displayedModelIds.isNotEmpty() && matches.isEmpty() && modelSearch.isNotBlank()) {
                        Text(
                            uiResources.getString(R.string.ui_no_matching_models_try_a_shorter_name),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    ModelChoiceList(
                        ids = matches.take(MAX_MODEL_CHOICES),
                        selectedId = modelId.trim(),
                        onPick = { modelId = it; validationError = null }
                    )
                    if (matches.size > MAX_MODEL_CHOICES) {
                        Text(
                            text = uiResources.getString(R.string.ui_showing_of_matching_models_search_to_narrow_the_list, MAX_MODEL_CHOICES, matches.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            validationError?.let { problem ->
                val text = when (problem) {
                    ConnectionProblem.ENTER_URL -> uiResources.getString(R.string.ui_enter_the_server_url)
                    ConnectionProblem.URL_SCHEME -> uiResources.getString(R.string.ui_the_url_must_start_with_https_or_http_for)
                    ConnectionProblem.HTTPS_REQUIRED -> uiResources.getString(R.string.ui_use_https_for_servers_that_are_not_on_this)
                    ConnectionProblem.INVALID_URL -> uiResources.getString(R.string.ui_enter_a_valid_server_url)
                    ConnectionProblem.MODEL_NAME -> uiResources.getString(R.string.ui_enter_a_model_name)
                    ConnectionProblem.PICK_MODEL -> uiResources.getString(R.string.ui_pick_a_model_tap_find_models_or_type_its)
                    ConnectionProblem.FREE_ONLY -> uiResources.getString(R.string.ui_choose_openrouter_free_or_a_model_ending_in_free)
                    ConnectionProblem.MISSING_KEY -> uiResources.getString(R.string.ui_paste_an_api_key_for_first, preset.displayTitle(uiResources))
                    ConnectionProblem.NUMERIC_LIMIT -> uiResources.getString(R.string.ui_advanced_context_tokens_at_least_and_images,
                        java.text.NumberFormat.getIntegerInstance().format(HydrogenDefaults.MIN_CONTEXT_BUDGET_TOKENS), com.hydrogen.ai.model.ImageLimits.MAX_SETTING)
                    ConnectionProblem.KEY_FIRST -> uiResources.getString(R.string.ui_paste_your_api_key_first)
                }
                OrbitProblem(text = text, style = OrbitTheme.type.bodySmall)
            }
            SectionLabel(uiResources.getString(R.string.ui_3_save_and_test))
            Text(
                text = uiResources.getString(testVsActivateGuidance(currentConnection, isCheckingHealth)),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OrbitButton(
                if (isCheckingHealth) uiResources.getString(R.string.ui_checking_connection) else uiResources.getString(R.string.ui_save_and_test_connection),
                onClick = { if (persistDraftIfValid()) { awaitingTestResult = true; onCheckHealth(false) } },
                enabled = !isCheckingHealth && !modelList.isLoading,
                modifier = Modifier.fillMaxWidth().heightIn(min = OrbitTheme.space.touch)
            )
            OrbitButton(
                uiResources.getString(R.string.ui_save_and_close),
                onClick = {
                    val newKey = tokenInput.isNotBlank()
                    if (persistDraftIfValid()) {
                        if (newKey) onCheckHealth(true)
                        onDismiss()
                    }
                },
                enabled = !isCheckingHealth && !modelList.isLoading,
                modifier = Modifier.fillMaxWidth(),
                style = OrbitButtonStyle.Secondary
            )
            if (checked != null) {
                Column(
                    modifier = Modifier.bringIntoViewRequester(resultRequester),
                    verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
                ) {
                    ConnectionStatusRow(readiness = checked, isCurrent = true)
                    com.hydrogen.ai.model.ConnectionResultNotes.of(checked).forEach { note ->
                        Text(catalogCopy.message(note), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else if (!currentConnection && sameEndpoint) {
                ConnectionStatusRow(readiness = readiness, isCurrent = false)
            }
            if (currentConnection) ProviderCodeShare(relayConfig, savedConnections, preset)
            TextButton(onClick = { showAdvanced = !showAdvanced }) {
                Text(if (showAdvanced) uiResources.getString(R.string.ui_hide_advanced_settings) else uiResources.getString(R.string.ui_advanced_settings))
                Icon(if (showAdvanced) OrbitIcons.ChevronUp else OrbitIcons.ChevronDown, null)
            }
            if (showAdvanced) {
            if (preset.route == ProviderRoute.GEMINI_HYDROGEN_RELAY) {
                Text(uiResources.getString(R.string.ui_api_format), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                    com.hydrogen.ai.model.OpenAiProtocol.entries.forEach { protocol ->
                        OrbitFilterChip(
                            selected = openAiProtocol == protocol,
                            onClick = { openAiProtocol = protocol },
                            label = { Text(protocol.label) },
                            modifier = Modifier.heightIn(min = OrbitTheme.space.touch)
                        )
                    }
                }
                Text(
                    if (openAiProtocol == com.hydrogen.ai.model.OpenAiProtocol.RESPONSES) {
                        uiResources.getString(R.string.locale_sends_chats_to_v1_responses_use_this_only)
                    } else {
                        uiResources.getString(R.string.locale_sends_chats_to_v1_chat_completions_this_is)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (searchProvider != null) {
                Column {
                    SwitchRow(uiResources.getString(R.string.ui_search_the_web), webSearch) { webSearch = it }
                    OrbitNote(searchDisclosure(searchProvider, uiResources), uiResources.getString(R.string.locale_can_use_this_chat_s_text_including_pasted_details))
                }
            } else if (preset == ProviderPreset.OPENAI || preset.route == ProviderRoute.GOOGLE_AI_STUDIO_DIRECT) {
                Text(
                    if (preset == ProviderPreset.OPENAI && openAiProtocol != com.hydrogen.ai.model.OpenAiProtocol.RESPONSES)
                        uiResources.getString(R.string.ui_for_web_search_select_responses_api_and_a_supported)
                    else uiResources.getString(R.string.ui_web_search_is_unavailable_for_this_model),
                    style = MaterialTheme.typography.bodySmall, color = OrbitTheme.colors.muted
                )
            }
            val availableModes = reasoningOptions(preset.route, effectiveUrl, modelId, modelList.reasoningModelIds ?: relayConfig.openRouterReasoningModels)
            val supportsEffort = availableModes.size > 1
            val effectiveMode = reasoningMode.takeIf { it in availableModes } ?: ReasoningMode.AUTO
            val cleanApisBudget = com.hydrogen.ai.model.ReasoningPolicy.isCleanApis(if (preset.showsBaseUrl) baseUrl else preset.defaultBaseUrl)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(if (cleanApisBudget) uiResources.getString(R.string.ui_reply_length_limit) else uiResources.getString(R.string.ui_reasoning_effort),
                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (supportsEffort && !cleanApisBudget) EffortOrbit(effectiveMode, Modifier.size(88.dp, 34.dp))
            }
            if (!supportsEffort) {
                Text(uiResources.getString(R.string.ui_orbit_can_t_set_how_hard_this_model_thinks),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else FlowRow(horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                ReasoningMode.entries.forEach { mode ->
                    val budget = if (cleanApisBudget && mode != ReasoningMode.AUTO) {
                        com.hydrogen.ai.model.ReasoningPolicy.cleanApisBudget(effectiveUrl, mode)
                    } else null
                    OrbitFilterChip(
                        selected = effectiveMode == mode,
                        enabled = mode in availableModes,
                        onClick = { reasoningMode = mode },
                        label = {
                            val name = reasoningLabel(uiResources, mode)
                            Text(if (budget == null) name else uiResources.getString(R.string.locale_, name, budget))
                        },
                        modifier = Modifier.heightIn(min = OrbitTheme.space.touch)
                    )
                }
            }
            if (supportsEffort && cleanApisBudget) OrbitNote(uiResources.getString(R.string.ui_this_caps_how_long_each_reply_can_be_hidden), uiResources.getString(R.string.ui_this_caps_how_long_each_reply_can_be_hidden_details))
            if (supportsEffort && !cleanApisBudget) OrbitNote(uiResources.getString(R.string.ui_automatic_uses_the_model_s_default_higher_effort_is), uiResources.getString(R.string.ui_automatic_uses_the_model_s_default_higher_effort_is_details))
            OrbitButton(
                uiResources.getString(R.string.ui_connection_diagnostics),
                onClick = onOpenDiagnostics,
                modifier = Modifier.fillMaxWidth(),
                style = OrbitButtonStyle.Secondary
            )
                OrbitTextField(
                    value = maxContextText,
                    onValueChange = { maxContextText = it.filter(Char::isDigit) },
                    label = uiResources.getString(R.string.ui_maximum_context_tokens),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OrbitTextField(
                    value = maxImagesText,
                    onValueChange = { maxImagesText = it.filter(Char::isDigit) },
                    label = uiResources.getString(R.string.ui_maximum_images_per_request),
                    placeholder = uiResources.getString(R.string.ui_automatic),
                    supportingText = uiResources.getString(R.string.ui_leave_empty_to_use_the_provider_s_own_limit),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                SwitchRow(uiResources.getString(R.string.ui_stream_responses), streamingEnabled) { streamingEnabled = it }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (checked != null) {
                    Text(uiResources.getString(R.string.ui_connection_checks), style = MaterialTheme.typography.titleSmall)
                    CapabilityRow(uiResources.getString(R.string.ui_server_reachable), checked.relayReachable)
                    CapabilityRow(uiResources.getString(R.string.ui_key_accepted), checked.authenticated)
                    CapabilityRow(uiResources.getString(R.string.ui_text_generation), checked.textGeneration)
                    CapabilityRow(uiResources.getString(R.string.ui_streaming), checked.streaming)
                    CapabilityRow(uiResources.getString(R.string.ui_images_and_files), checked.vision)
                    CapabilityRow(uiResources.getString(R.string.ui_tools), checked.tools)
                    if (checked.workMode != VerificationState.UNAVAILABLE) {
                        CapabilityRow(uiResources.getString(R.string.ui_pc_work_mode), checked.workMode)
                    }
                    Text(
                        text = capabilities.sharedQuotaNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = uiResources.getString(R.string.ui_save_and_test_this_connection_to_see_which_features),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
                PhoneModelSettingsGroup(chooseRegistered.takeUnless { isCheckingHealth })
            }
            Spacer(modifier = Modifier.height(OrbitTheme.space.s))
        }
    }
}

internal data class ConnectionFieldStates(
    val urlHasError: Boolean = false,
    val keyHasError: Boolean = false,
    val modelHasError: Boolean = false
)

internal fun connectionFieldStates(validationError: ConnectionProblem?): ConnectionFieldStates =
    ConnectionFieldStates(
        urlHasError = validationError?.field == ConnectionInput.URL,
        keyHasError = validationError?.field == ConnectionInput.KEY,
        modelHasError = validationError?.field == ConnectionInput.MODEL
    )

internal data class ConnectionGuidance(val label: Int, val service: ProviderPreset? = null) {
    fun text(resources: Resources): String = if (service == null) resources.getString(label)
        else resources.getString(label, service.displayTitle(resources))
}

internal fun modelDiscoveryGuidance(
    preset: ProviderPreset,
    effectiveUrl: String,
    hasKeyAvailable: Boolean,
    isLoading: Boolean,
    listedForThisUrl: Boolean,
    discoveredCount: Int,
    selectedModelId: String
): ConnectionGuidance? {
    if (isLoading) return ConnectionGuidance(R.string.ui_checking_available_models_from_this_server)
    if (effectiveUrl.isBlank()) return ConnectionGuidance(R.string.ui_enter_a_server_url_above_to_discover_available_models)
    val needsKey = preset.keyRequired &&
        !LocalServerPresets.isLocalServer(effectiveUrl) &&
        !LocalServerPresets.isWifiServer(effectiveUrl) &&
        preset != ProviderPreset.OPENROUTER
    if (needsKey && !hasKeyAvailable) {
        return ConnectionGuidance(R.string.ui_add_your_api_key_above_to_discover_models_for, preset)
    }
    if (listedForThisUrl && discoveredCount > 0 && selectedModelId.isBlank()) {
        return ConnectionGuidance(R.string.ui_tap_a_model_below_to_select_it_or_type)
    }
    if (listedForThisUrl && discoveredCount == 0) {
        return ConnectionGuidance(R.string.ui_no_models_were_returned_you_can_still_enter_a)
    }
    return null
}

/** Pagoda stores at least [HydrogenDefaults.MIN_CONTEXT_BUDGET_TOKENS], so a smaller entry is refused, not raised. */
internal fun contextTokensAllowed(value: Int?): Boolean = value != null && value >= HydrogenDefaults.MIN_CONTEXT_BUDGET_TOKENS

internal enum class ConnectionMatch { DIFFERENT, SAME_ENDPOINT, CURRENT }

/** Credentials may be shared by origin. A test result belongs to the precise endpoint and model. */
internal fun matchConnectionDraft(
    saved: RelayConfig,
    savedPreset: ProviderPreset,
    preset: ProviderPreset,
    url: String,
    model: String,
    protocol: OpenAiProtocol,
    replacingKey: Boolean
): ConnectionMatch {
    if (!saved.isConfigured || savedPreset != preset || saved.route != preset.route ||
        ProviderPresets.originOf(url) == null ||
        ProviderPresets.endpointIdentity(url) != ProviderPresets.endpointIdentity(saved.effectiveBaseUrl)
    ) return ConnectionMatch.DIFFERENT
    if (replacingKey || saved.modelId.trim() != model.trim() || saved.openAiProtocol != protocol) {
        return ConnectionMatch.SAME_ENDPOINT
    }
    return ConnectionMatch.CURRENT
}

internal fun verifiedConnection(readiness: ProviderReadiness, current: Boolean): ProviderReadiness? =
    readiness.takeIf { current && it.configured && it.lastVerifiedAtEpochMs != null }

internal fun testVsActivateGuidance(
    isCurrentConnection: Boolean,
    isCheckingHealth: Boolean
): Int = when {
    isCheckingHealth -> R.string.ui_testing_this_connection_now_wait_for_the_result_before
    isCurrentConnection -> R.string.ui_this_provider_is_already_active_test_it_again_or
    else -> R.string.ui_save_and_test_checks_the_connection_now_save_and
}

/**
 * "USB" and "Wi-Fi" one-tap addresses for LM Studio / Ollama. The Wi-Fi one appears only once the phone knows the
 * PC's home Wi-Fi address from a pairing; on the emulator there is nothing to choose.
 */
internal fun pcServerChoices(preset: ProviderPreset, pcWifiHost: String?): List<Pair<String, String>> {
    if (preset != ProviderPreset.LM_STUDIO && preset != ProviderPreset.OLLAMA) return emptyList()
    if (LocalServerPresets.pcHost == LocalServerPresets.EMULATOR_HOST) return emptyList()
    val port = preset.defaultBaseUrl.substringAfterLast(':')
    val wifi = LocalServerPresets.wifiPresets(pcWifiHost).firstOrNull { it.baseUrl.endsWith(":$port") }
        ?: return emptyList()
    return listOf("USB" to preset.defaultBaseUrl, "Wi-Fi" to wifi.baseUrl)
}

internal data class ProviderHint(val label: Int, val port: String? = null, val details: Int? = null) {
    fun text(resources: Resources): String = if (port == null) resources.getString(label) else resources.getString(label, port)
}
internal fun urlHint(preset: ProviderPreset, baseUrl: String = ""): ProviderHint? = when (preset) {
    ProviderPreset.LM_STUDIO, ProviderPreset.OLLAMA -> {
        // The USB forward must match the port the phone will contact, which may not be the default.
        val port = runCatching { java.net.URI(ProviderPresets.normalizeBaseUrl(baseUrl)).port }.getOrNull()
            ?.takeIf { it in 1..65535 }?.toString() ?: preset.defaultBaseUrl.substringAfterLast(':')
        when {
            LocalServerPresets.isWifiServer(ProviderPresets.normalizeBaseUrl(baseUrl)) -> if (preset == ProviderPreset.OLLAMA)
                ProviderHint(R.string.ui_your_pc_over_wi_fi_ollama_must_listen_on, details = R.string.ui_your_pc_over_wi_fi_ollama_must_listen_on_details) else ProviderHint(R.string.ui_your_pc_over_wi_fi_turn_on_serve_on)
            LocalServerPresets.pcHost == LocalServerPresets.EMULATOR_HOST -> ProviderHint(R.string.ui_emulator_address_for_the_pc_this_emulator_runs_on)
            else -> ProviderHint(R.string.ui_your_pc_over_usb_run_adb_reverse_tcp_tcp, port)
        }
    }
    ProviderPreset.HYDROGEN_RELAY -> ProviderHint(R.string.ui_your_relay_s_https_address_or_this_pc_s)
    ProviderPreset.CUSTOM -> ProviderHint(R.string.ui_paste_the_address_from_the_service_s_docs_like, details = R.string.ui_paste_the_address_from_the_service_s_docs_like_details)
    ProviderPreset.CUSTOM_ANTHROPIC -> ProviderHint(R.string.ui_the_service_s_https_anthropic_messages_api_address)
    else -> null
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = OrbitTheme.space.s).semantics { heading() }
    )
}

private fun PresetGroup.heading(): Int = when(this) {
    PresetGroup.HOSTED -> R.string.ui_online_services
    PresetGroup.PC -> R.string.ui_on_your_pc
    PresetGroup.OTHER -> R.string.ui_custom_providers
}

private fun ProviderPreset.descriptionRes(): Int = when(this) {
    ProviderPreset.GOOGLE_GEMINI -> R.string.ui_gemini_models_with_your_own_ai_studio_key
    ProviderPreset.ANTHROPIC -> R.string.ui_claude_models_with_your_own_api_key
    ProviderPreset.OPENAI -> R.string.ui_gpt_models_with_your_own_api_key
    ProviderPreset.OPENROUTER -> R.string.ui_many_models_some_free_without_credits
    ProviderPreset.GROQ -> R.string.ui_very_fast_open_models
    ProviderPreset.MISTRAL -> R.string.ui_mistral_models_with_your_own_api_key
    ProviderPreset.DEEPSEEK -> R.string.ui_deepseek_models_with_your_own_api_key
    ProviderPreset.XAI -> R.string.ui_grok_models_with_your_own_api_key
    ProviderPreset.LM_STUDIO -> R.string.ui_runs_on_your_pc_no_key_needed
    ProviderPreset.OLLAMA -> R.string.ui_runs_on_your_pc_no_key_needed
    ProviderPreset.HYDROGEN_RELAY -> R.string.ui_your_own_relay_server_and_api_key
    ProviderPreset.CUSTOM -> R.string.ui_any_openai_compatible_service_its_base_url_your_key
    ProviderPreset.CUSTOM_ANTHROPIC -> R.string.ui_any_api_that_speaks_the_anthropic_messages_format
}

private fun ProviderPreset.keyLabelRes(): Int = when(this) {
    ProviderPreset.GOOGLE_GEMINI -> R.string.ui_gemini_api_key
    ProviderPreset.ANTHROPIC -> R.string.ui_anthropic_api_key
    ProviderPreset.OPENAI -> R.string.ui_openai_api_key
    ProviderPreset.OPENROUTER -> R.string.ui_openrouter_api_key
    ProviderPreset.GROQ -> R.string.ui_groq_api_key
    ProviderPreset.MISTRAL -> R.string.ui_mistral_api_key
    ProviderPreset.DEEPSEEK -> R.string.ui_deepseek_api_key
    ProviderPreset.XAI -> R.string.ui_xai_api_key
    ProviderPreset.LM_STUDIO -> R.string.ui_api_key_optional
    ProviderPreset.OLLAMA -> R.string.ui_api_key_optional
    ProviderPreset.HYDROGEN_RELAY -> R.string.ui_relay_api_key
    ProviderPreset.CUSTOM -> R.string.ui_api_key
    ProviderPreset.CUSTOM_ANTHROPIC -> R.string.ui_api_key
}

private fun ProviderPreset.displayTitle(uiResources: Resources): String = when(this) {
    ProviderPreset.HYDROGEN_RELAY -> uiResources.getString(R.string.ui_self_hosted_relay)
    ProviderPreset.CUSTOM -> uiResources.getString(R.string.ui_custom_openai_compatible)
    ProviderPreset.CUSTOM_ANTHROPIC -> uiResources.getString(R.string.ui_custom_anthropic_compatible)
    else -> title
}

@Composable
private fun ProviderOptionRow(preset: ProviderPreset, selected: Boolean, onClick: () -> Unit) {
    val uiResources = LocalResources.current
    Surface(
        onClick = onClick,
        shape = OrbitTheme.shapes.m,
        color = if (selected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = OrbitTheme.space.touch)
            .semantics {
                role = Role.Button
                this.selected = selected
            }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.m),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(preset.displayTitle(uiResources), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(
                    text = uiResources.getString(preset.descriptionRes()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selected) {
                Icon(
                    imageVector = OrbitIcons.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun ModelChoiceList(ids: List<String>, selectedId: String, onPick: (String) -> Unit) {
    if (ids.isEmpty()) return
    Surface(
        shape = OrbitTheme.shapes.m,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.selectableGroup()) {
            ids.forEachIndexed { index, id ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Surface(
                    selected = id == selectedId,
                    onClick = { onPick(id) }, color = Color.Transparent,
                    modifier = Modifier.heightIn(min = OrbitTheme.space.touch).semantics { role = Role.RadioButton }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.m),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = id,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        if (id == selectedId) {
                            Icon(
                                imageVector = OrbitIcons.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(OrbitTheme.icon.m)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One-line connection summary at the top of the sheet: coloured dot + plain words, details on failure. */
@Composable
internal fun ConnectionStatusRow(readiness: ProviderReadiness, isCurrent: Boolean) {
    val uiResources = LocalResources.current
    val context = LocalContext.current
    val copy = remember(context, uiResources.configuration) { ProviderCopy(context, uiResources) }
    val failed = readiness.relayReachable == VerificationState.FAIL ||
        readiness.authenticated == VerificationState.FAIL ||
        readiness.textGeneration == VerificationState.FAIL
    val verified = readiness.relayReachable == VerificationState.PASS && !failed
    val (color, label) = when {
        !isCurrent -> MaterialTheme.colorScheme.onSurfaceVariant to uiResources.getString(R.string.locale_connection_changed_save_or_test_to_apply)
        !readiness.configured -> OrbitTheme.colors.warning to uiResources.getString(R.string.locale_not_set_up_yet)
        failed -> MaterialTheme.colorScheme.error to uiResources.getString(R.string.locale_connection_problem)
        verified && readiness.authenticated == VerificationState.PASS -> MaterialTheme.colorScheme.tertiary to uiResources.getString(R.string.ui_key_accepted)
        verified -> MaterialTheme.colorScheme.tertiary to uiResources.getString(R.string.ui_server_reachable)
        else -> MaterialTheme.colorScheme.onSurfaceVariant to uiResources.getString(R.string.locale_saved_not_tested_yet)
    }
    Surface(
        shape = OrbitTheme.shapes.m,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
        }
    ) {
        Column(modifier = Modifier.padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.s)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(color, CircleShape)
                )
                Spacer(Modifier.width(OrbitTheme.space.s))
                Text(label, style = MaterialTheme.typography.bodyMedium)
            }
            if (isCurrent && (failed || !readiness.configured) && readiness.statusDetail.isNotBlank()) {
                Text(
                    text = copy.message(readiness.statusDetail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = OrbitTheme.space.xs)
                )
            }
        }
    }
}

@Composable
internal fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = OrbitTheme.space.touch)
            .orbitToggle(
                value = checked,
                role = Role.Switch,
                onValueChange = onChange
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        OrbitSwitch(checked)
    }
}

@Composable
private fun CapabilityRow(label: String, state: VerificationState) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = state.label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = when (state) {
                VerificationState.PASS -> MaterialTheme.colorScheme.tertiary
                VerificationState.FAIL -> MaterialTheme.colorScheme.error
                VerificationState.UNKNOWN, VerificationState.UNAVAILABLE -> MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    }
}

// Catalog links line up with the provider cards above them.
private val CatalogLinkPadding = PaddingValues(horizontal = 0.dp)
