package com.hydrogen.ai.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.hydrogen.ai.R
import com.hydrogen.ai.desktop.rememberDeskCamera
import com.hydrogen.ai.desktop.rememberDeskPicker
import com.hydrogen.ai.model.LocalServerPresets
import com.hydrogen.ai.model.OpenAiProtocol
import com.hydrogen.ai.model.ProviderCode
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderPresets
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.theme.OrbitTheme

/** "Scan a provider code" in the list of services. [onUse] fills in the setup page; nothing is saved or sent here. */
@Composable
internal fun ProviderCodeImport(onUse: (ProviderCode, model: String, key: String?) -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }
    // Kept in memory only: it can hold a key.
    var code by remember { mutableStateOf<ProviderCode?>(null) }
    val onText = { text: String ->
        when (val reading = ProviderCode.read(text)) {
            is ProviderCode.Reading.Read -> { problem = null; asking = false; code = reading.code }
            is ProviderCode.Reading.Refused -> problem = when (reading.problem) {
                ProviderCode.Problem.NOT_A_CODE -> R.string.provider_code_not_one
                ProviderCode.Problem.NEWER -> R.string.provider_code_newer
                ProviderCode.Problem.ADDRESS -> R.string.provider_code_address
            }
        }
    }
    val camera = rememberDeskCamera(onText) { problem = R.string.provider_code_unreadable }
    val picture = rememberDeskPicker(onText) { problem = R.string.provider_code_unreadable }
    @Suppress("DEPRECATION")
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    OrbitButton(stringResource(R.string.provider_code_scan), { problem = null; asking = true }, Modifier.fillMaxWidth(),
        style = OrbitButtonStyle.Secondary)
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.provider_code_scan)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                Text(stringResource(R.string.provider_code_note))
                OrbitButton(stringResource(R.string.provider_code_camera), camera, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Tonal)
                OrbitButton(stringResource(R.string.provider_code_picture), picture, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Tonal)
                OrbitButton(stringResource(R.string.provider_code_paste), { onText(clipboard.getText()?.text.orEmpty()) },
                    Modifier.fillMaxWidth(), style = OrbitButtonStyle.Tonal)
                problem?.let {
                    Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = OrbitTheme.colors.negative)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.saved_prompts_cancel)) } }
    )
    code?.let { found ->
        ProviderCodeReview(found, onDismiss = { code = null }) { model, key ->
            code = null
            onUse(found, model, key)
        }
    }
}

/** What the code says, before any of it is used. The address leads, because the name can say anything. */
@Composable
internal fun ProviderCodeReview(code: ProviderCode, onDismiss: () -> Unit, onUse: (model: String, key: String?) -> Unit) {
    var model by remember(code) { mutableStateOf(code.models.firstOrNull().orEmpty()) }
    var ownKey by remember(code) { mutableStateOf(false) }
    val service = ProviderPresets.serviceNameFor(code.route, code.baseUrl)
    val muted = OrbitTheme.colors.muted
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = if (code.key != null) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit),
        title = { Text(stringResource(R.string.provider_code_review)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                Text(stringResource(R.string.provider_code_goes_to))
                Text(code.address, style = OrbitTheme.type.titleMedium, color = OrbitTheme.colors.text)
                Text(when {
                    service != null -> stringResource(R.string.provider_code_known, service)
                    LocalServerPresets.isWifiServer(code.baseUrl) -> stringResource(R.string.provider_code_wifi)
                    else -> stringResource(R.string.provider_code_trust)
                })
                if (code.name.isNotEmpty()) Text(stringResource(R.string.provider_code_name, code.name), color = muted)
                if (code.models.isNotEmpty()) {
                    Text(stringResource(R.string.provider_code_model), style = OrbitTheme.type.titleSmall)
                    Column(Modifier.selectableGroup()) {
                        code.models.forEach { id ->
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = OrbitTheme.space.touch)
                                    .selectable(id == model, role = Role.RadioButton, onClick = { model = id }),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
                            ) {
                                RadioButton(selected = id == model, onClick = null)
                                Text(id)
                            }
                        }
                    }
                }
                if (code.key != null) {
                    Text(stringResource(R.string.provider_code_has_key), color = muted)
                    SwitchRow(stringResource(R.string.provider_code_own_key), ownKey) { ownKey = it }
                }
                Text(stringResource(R.string.provider_code_nothing_yet), color = muted)
            }
        },
        confirmButton = {
            TextButton(onClick = { onUse(model, code.key.takeIf { ownKey }) }) { Text(stringResource(R.string.provider_code_use)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.saved_prompts_cancel)) } }
    )
}

/** What "Show as QR code" shares about the saved service: the address and the models used with it. Never the key. */
internal fun sharedProviderCode(config: RelayConfig, saved: List<SavedConnection>, name: String): ProviderCode.Companion.Shared? {
    if (!config.isConfigured || config.route == ProviderRoute.GOOGLE_AI_STUDIO_DIRECT || config.route == ProviderRoute.LOCAL_OFFLINE) return null
    val here = ProviderPresets.endpointIdentity(config.effectiveBaseUrl)
    val models = listOf(config.modelId) + saved.filter {
        it.route == config.route && !it.hidden && ProviderPresets.endpointIdentity(it.baseUrl) == here
    }.map { it.modelId }
    val format = when {
        config.route == ProviderRoute.ANTHROPIC_MESSAGES -> ProviderCode.Format.MESSAGES
        config.openAiProtocol == OpenAiProtocol.RESPONSES -> ProviderCode.Format.RESPONSES
        else -> ProviderCode.Format.CHAT
    }
    return ProviderCode.write(name, config.effectiveBaseUrl, format, models)
}

@Composable
internal fun ProviderCodeShare(config: RelayConfig, saved: List<SavedConnection>, preset: ProviderPreset) {
    val resources = LocalResources.current
    val shared = remember(config, saved, preset, resources) {
        val name = if (preset.showsBaseUrl) runCatching { java.net.URI(config.effectiveBaseUrl).host }.getOrNull().orEmpty() else preset.title
        sharedProviderCode(config, saved, name)
    } ?: return
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.provider_code_show)) }
    if (!open) return
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val picture = remember(shared.text) { qrPicture(shared.text).asImageBitmap() }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.provider_code_show)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s),
                horizontalAlignment = Alignment.CenterHorizontally) {
                // White around the squares in the dark theme too, or cameras can't find the code.
                Image(picture, stringResource(R.string.provider_code_picture_of, config.effectiveBaseUrl),
                    Modifier.background(Color.White, OrbitTheme.shapes.s).padding(OrbitTheme.space.m).size(232.dp), filterQuality = FilterQuality.None)
                Text(resources.getQuantityString(R.plurals.provider_code_contains, shared.models, shared.models), Modifier.fillMaxWidth())
                Text(stringResource(R.string.provider_code_how), Modifier.fillMaxWidth(), color = OrbitTheme.colors.muted)
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.provider_code_done)) } },
        dismissButton = {
            TextButton(onClick = { copyOrbitText(context, "Orbit provider code", shared.text, haptics) }) { Text(stringResource(R.string.provider_code_copy)) }
        }
    )
}

/** One pixel per square; the screen scales it up without blur. */
internal fun qrPicture(text: String): Bitmap {
    val grid = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 1))
    val pixels = IntArray(grid.width * grid.height) {
        if (grid[it % grid.width, it / grid.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, grid.width, grid.height, Bitmap.Config.ARGB_8888)
}
