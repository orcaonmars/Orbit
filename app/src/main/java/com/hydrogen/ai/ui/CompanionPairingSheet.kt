package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitFilterChip
import com.hydrogen.ai.ui.components.OrbitSheet
import com.hydrogen.ai.ui.components.OrbitTextField
import android.content.res.Resources
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Icon
import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.companion.CompanionApproval
import com.hydrogen.ai.companion.CompanionDefaults
import com.hydrogen.ai.companion.CompanionPairingInputParser
import com.hydrogen.ai.companion.CompanionPathHelper
import com.hydrogen.ai.companion.CompanionStatusText
import com.hydrogen.ai.companion.CompanionUrlSafety
import com.hydrogen.ai.companion.WorkActionType
import com.hydrogen.ai.companion.WorkTask
import com.hydrogen.ai.companion.WorkTaskResult
import com.hydrogen.ai.ui.theme.OrbitFonts
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.theme.OrbitTheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CompanionPairingSheet(
    companionState: CompanionUiState,
    onDismiss: () -> Unit,
    onCheckHealth: (baseUrl: String, deviceName: String) -> Unit,
    onPair: (baseUrl: String, deviceName: String, pairingId: String, pairingCode: String) -> Unit,
    onRevoke: () -> Unit,
    onClearLocalSession: () -> Unit,
    onRequestApproval: (actionType: WorkActionType, targetPath: String, summary: String) -> Unit = { _, _, _ -> },
    onRefreshApproval: () -> Unit = {},
    onWaitForApproval: () -> Unit = {},
    onStopWaitingForApproval: () -> Unit = {},
    onStartWorkTask: () -> Unit = {},
    onRefreshWorkTask: () -> Unit = {},
    onCancelWorkTask: () -> Unit = {},
    onStageWorkTarget: (actionType: WorkActionType, targetPath: String, offsetBytes: Int?) -> Unit = { _, _, _ -> },
    onClearWorkState: () -> Unit = {},
    onInsertResultIntoDraft: () -> Unit = {}
) {
    val uiResources = LocalResources.current
    if (!companionState.canManagePcFiles) return
    val savedLink = companionState.session
    var replacing by remember(savedLink) { mutableStateOf(false) }
    val editing = replacing || savedLink == null
    var baseUrl by remember(savedLink, editing) { mutableStateOf(savedLink?.baseUrl ?: companionState.config.baseUrl) }
    var deviceName by remember(savedLink, editing) { mutableStateOf(savedLink?.deviceName ?: companionState.config.deviceName) }
    var pairingId by remember(savedLink, editing) { mutableStateOf("") }
    var pairingCode by remember(savedLink, editing) { mutableStateOf("") }
    var submitted by remember(savedLink, editing, baseUrl, pairingId, pairingCode) { mutableStateOf(false) }
    val pairingBusy = companionState.isCheckingHealth || companionState.isPairing || companionState.isRevoking
    val busy = pairingBusy || companionState.isWorkBusy
    val context = LocalContext.current
    val addressCopy = remember(context, uiResources.configuration) { ProviderCopy(context, uiResources) }
    val baseUrlError = CompanionPairingSheetHelper.validateBaseUrl(baseUrl)

    LaunchedEffect(Unit) {
        if (savedLink != null && !busy && baseUrlError == null) {
            onCheckHealth(
                CompanionPairingSheetHelper.normalizeBaseUrl(baseUrl),
                CompanionPairingSheetHelper.normalizeDeviceName(deviceName)
            )
        }
    }

    OrbitSheet(
        onDismiss = onDismiss,
        properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = OrbitTheme.space.xl, vertical = OrbitTheme.space.m),
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
        ) {
            Text(uiResources.getString(R.string.ui_pc_files), Modifier.fillMaxWidth().semantics { heading() }, style = OrbitTheme.type.titleLarge)
            if (!editing) {
                Text(uiResources.getString(R.string.ui_your_pc_approves_each_read),
                    style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.muted)
                CompanionStatusCard(CompanionPairingSheetHelper.statusForAddress(companionState, baseUrl))
                OrbitButton(
                    if (companionState.isCheckingHealth) uiResources.getString(R.string.ui_checking) else uiResources.getString(R.string.ui_check_connection),
                    onClick = {
                        onCheckHealth(
                            CompanionPairingSheetHelper.normalizeBaseUrl(baseUrl),
                            CompanionPairingSheetHelper.normalizeDeviceName(deviceName)
                        )
                    },
                    enabled = !busy && baseUrlError == null,
                    style = OrbitButtonStyle.Secondary
                )
                OrbitButton(uiResources.getString(R.string.ui_pair_again), { replacing = true }, Modifier.fillMaxWidth(),
                    style = OrbitButtonStyle.Secondary, enabled = !busy)
            } else {
                if (savedLink != null) {
                    DeskFileHint(uiResources.getString(R.string.ui_the_current_link_stays_until_a_new_code_works))
                    OrbitButton(uiResources.getString(R.string.ui_keep_current_pairing), { replacing = false }, Modifier.fillMaxWidth(),
                        style = OrbitButtonStyle.Secondary, enabled = !busy)
                }
                companionState.errorMessage?.takeIf { submitted || savedLink == null }?.let { error ->
                    OrbitProblem(companionNotice(uiResources, error, companionState))
                }
                Text(
                    text = uiResources.getString(R.string.ui_on_wi_fi_turn_on_wi_fi_mode_on, CompanionDefaults.defaultUrl()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OrbitTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = uiResources.getString(R.string.ui_pc_address),
                    placeholder = CompanionDefaults.defaultUrl(),
                    isError = baseUrlError != null,
                    supportingText = baseUrlError?.let(addressCopy::message),
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                )
                OrbitTextField(
                    value = deviceName,
                    onValueChange = { deviceName = it },
                    label = uiResources.getString(R.string.ui_name_for_this_phone),
                    placeholder = CompanionDefaults.DEFAULT_DEVICE_NAME,
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            HorizontalDivider()
            CompanionPairingActions(
                companionState = companionState,
                editing = editing,
                pairingBusy = if (editing) busy else pairingBusy,
                baseUrl = baseUrl,
                pairingId = pairingId,
                pairingCode = pairingCode,
                onPairingIdChange = { raw ->
                    val parsed = CompanionPairingInputParser.normalize(raw, pairingCode)
                    if (parsed.pairingCode != pairingCode && pairingCode.isBlank()) {
                        pairingId = parsed.pairingId
                        pairingCode = parsed.pairingCode
                    } else {
                        pairingId = raw
                    }
                },
                onPairingCodeChange = { raw ->
                    val parsed = CompanionPairingInputParser.normalize(pairingId, raw)
                    if (parsed.pairingId != pairingId && pairingId.isBlank() && parsed.pairingId.isNotBlank()) {
                        pairingId = parsed.pairingId
                    }
                    if (parsed.pairingCode != raw && parsed.pairingCode.isNotBlank()) {
                        pairingCode = parsed.pairingCode
                    } else {
                        pairingCode = raw
                    }
                },
                onPair = {
                    val normalized = CompanionPairingInputParser.normalize(pairingId, pairingCode)
                    submitted = true
                    onPair(
                        CompanionPairingSheetHelper.normalizeBaseUrl(baseUrl),
                        CompanionPairingSheetHelper.normalizeDeviceName(deviceName),
                        normalized.pairingId,
                        normalized.pairingCode
                    )
                },
                onRevoke = onRevoke,
                onClearLocalSession = onClearLocalSession
            )
            if (!editing && companionState.allowFileRequests) {
                HorizontalDivider()
                CompanionWorkSection(
                    companionState = companionState,
                    pairingBusy = pairingBusy,
                    busy = busy,
                    onRequestApproval = onRequestApproval,
                    onRefreshApproval = onRefreshApproval,
                    onWaitForApproval = onWaitForApproval,
                    onStopWaitingForApproval = onStopWaitingForApproval,
                    onStartWorkTask = onStartWorkTask,
                    onRefreshWorkTask = onRefreshWorkTask,
                    onCancelWorkTask = onCancelWorkTask,
                    onStageWorkTarget = onStageWorkTarget,
                    onClearWorkState = onClearWorkState,
                    onInsertResultIntoDraft = onInsertResultIntoDraft
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(if (companionState.isPairing) uiResources.getString(R.string.ui_cancel_pairing) else uiResources.getString(R.string.ui_close)) }
            }
            Spacer(Modifier.height(OrbitTheme.space.m))
        }
    }
}

private enum class FilePairRemoval { REVOKE, LOCAL }

@Composable
private fun DeskFileHint(text: String) {
    Text(text, Modifier.fillMaxWidth(), color = OrbitTheme.colors.muted, style = OrbitTheme.type.bodySmall)
}

@Composable
private fun CompanionStatusCard(companionState: CompanionUiState) {
    val uiResources = LocalResources.current
    Surface(
        color = OrbitTheme.colors.surface2,
        shape = OrbitTheme.shapes.xl,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(OrbitTheme.space.m),
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
        ) {
            val session = companionState.session
            val health = companionState.health
            val paired = session != null
            Row(
                Modifier.semantics(mergeDescendants = true) { heading() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
            ) {
                Icon(if (paired) OrbitIcons.Lock else OrbitIcons.Computer, null,
                    tint = if (paired) OrbitTheme.colors.positive else OrbitTheme.colors.accent)
                Text(if (health?.status.equals("unpaired", ignoreCase = true)) uiResources.getString(R.string.ui_reconnect_pc_files)
                    else CompanionStatusText.headline(paired, uiResources), style = OrbitTheme.type.titleMedium)
            }
            if (companionState.isCheckingHealth) {
                Text(uiResources.getString(R.string.ui_checking_your_connection), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
            }
            if (health != null || (!companionState.isCheckingHealth && companionState.errorMessage == null)) {
                CompanionStatusText.summary(paired, health, uiResources).forEach { line ->
                    Text(line, style = MaterialTheme.typography.bodyMedium)
                }
            }
            CompanionStatusText.safetyNote(health, uiResources)?.let { note ->
                Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            CompanionStatusText.safetyWarning(health, uiResources)?.let { warning ->
                OrbitProblem(warning, style = MaterialTheme.typography.bodySmall)
            }
            companionState.statusMessage?.let { msg ->
                Text(companionNotice(uiResources, msg, companionState), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.accent)
            }
            companionState.errorMessage?.let { err ->
                OrbitProblem(companionNotice(uiResources, err, companionState), style = OrbitTheme.type.bodySmall)
            }
            CompanionPairingSheetHelper.connectionStatusHint(companionState)?.let { hint ->
                Text(
                    text = companionNotice(uiResources, hint, companionState),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val details = CompanionStatusText.technicalLines(session, health)
            if (details.isNotEmpty()) {
                var showDetails by rememberSaveable { mutableStateOf(false) }
                TextButton(
                    onClick = { showDetails = !showDetails },
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = OrbitTheme.space.xs)
                ) {
                    Text(if (showDetails) uiResources.getString(R.string.ui_hide_technical_details) else uiResources.getString(R.string.ui_technical_details))
                }
                if (showDetails) {
                    details.forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = OrbitFonts.Mono,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompanionPairingActions(
    companionState: CompanionUiState,
    editing: Boolean,
    pairingBusy: Boolean,
    baseUrl: String,
    pairingId: String,
    pairingCode: String,
    onPairingIdChange: (String) -> Unit,
    onPairingCodeChange: (String) -> Unit,
    onPair: () -> Unit,
    onRevoke: () -> Unit,
    onClearLocalSession: () -> Unit
) {
    val uiResources = LocalResources.current
    if (editing) {
        var revealCode by remember { mutableStateOf(false) }
        Text(
            text = uiResources.getString(R.string.ui_pair_with_your_pc),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = uiResources.getString(R.string.ui_on_your_pc_open_file_sharing_and_click_generate),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OrbitTextField(
            value = pairingId,
            onValueChange = onPairingIdChange,
            label = uiResources.getString(R.string.ui_pairing_id),
            placeholder = uiResources.getString(R.string.ui_paste_the_id_or_the_whole_pairing_text),
            singleLine = true,
            enabled = !pairingBusy,
            modifier = Modifier.fillMaxWidth()
        )
        OrbitTextField(
            value = pairingCode,
            onValueChange = onPairingCodeChange,
            label = uiResources.getString(R.string.ui_pairing_code),
            singleLine = true,
            enabled = !pairingBusy,
            visualTransformation = if (revealCode) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(onClick = { revealCode = !revealCode }, enabled = !pairingBusy) {
                    Text(if (revealCode) uiResources.getString(R.string.ui_hide) else uiResources.getString(R.string.ui_show))
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        // The recovery label is also used by the PC pairing checks.
        OrbitButton(
            text = if (companionState.isPairing) uiResources.getString(R.string.ui_pairing) else uiResources.getString(R.string.ui_pair_pc_files),
            onClick = onPair,
            enabled = CompanionPairingSheetHelper.canSubmitPairing(
                pairingBusy = pairingBusy,
                baseUrl = baseUrl,
                pairingId = pairingId,
                pairingCode = pairingCode
            ),
            modifier = Modifier.fillMaxWidth()
        )
    } else {
        var removal by remember(companionState.session) { mutableStateOf<FilePairRemoval?>(null) }
        removal?.let { choice ->
            OrbitDialog(
                visible = true,
                title = if (choice == FilePairRemoval.REVOKE) uiResources.getString(R.string.ui_unpair_pc_files) else uiResources.getString(R.string.ui_remove_pc_files_from_this_phone),
                message = if (choice == FilePairRemoval.REVOKE) {
                    uiResources.getString(R.string.ui_this_ends_file_access_here_and_on_the_pc)
                } else {
                    uiResources.getString(R.string.ui_this_phone_will_forget_file_access_revoke_it_separately)
                },
                confirmLabel = if (choice == FilePairRemoval.REVOKE) uiResources.getString(R.string.ui_unpair) else uiResources.getString(R.string.ui_remove),
                dismissLabel = uiResources.getString(R.string.saved_prompts_cancel),
                destructive = true,
                onDismiss = { removal = null },
                onConfirm = {
                    removal = null
                    if (choice == FilePairRemoval.REVOKE) onRevoke() else onClearLocalSession()
                }
            )
        }
        var showRemoval by remember(companionState.session) { mutableStateOf(false) }
        OrbitButton(if (showRemoval) uiResources.getString(R.string.ui_keep_file_access) else uiResources.getString(R.string.ui_end_file_access),
            { showRemoval = !showRemoval }, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Ghost, enabled = !pairingBusy)
        if (showRemoval) {
            OrbitButton(if (companionState.isRevoking) uiResources.getString(R.string.ui_unpairing) else uiResources.getString(R.string.ui_unpair),
                { removal = FilePairRemoval.REVOKE }, Modifier.fillMaxWidth(),
                style = OrbitButtonStyle.Danger, enabled = !pairingBusy)
            OrbitButton(uiResources.getString(R.string.ui_remove_from_phone), { removal = FilePairRemoval.LOCAL }, Modifier.fillMaxWidth(),
                style = OrbitButtonStyle.Secondary, enabled = !pairingBusy)
        }
    }
}

@Composable
private fun CompanionWorkSection(
    companionState: CompanionUiState,
    pairingBusy: Boolean,
    busy: Boolean,
    onRequestApproval: (actionType: WorkActionType, targetPath: String, summary: String) -> Unit,
    onRefreshApproval: () -> Unit,
    onWaitForApproval: () -> Unit,
    onStopWaitingForApproval: () -> Unit,
    onStartWorkTask: () -> Unit,
    onRefreshWorkTask: () -> Unit,
    onCancelWorkTask: () -> Unit,
    onStageWorkTarget: (actionType: WorkActionType, targetPath: String, offsetBytes: Int?) -> Unit,
    onClearWorkState: () -> Unit,
    onInsertResultIntoDraft: () -> Unit
) {
    val uiResources = LocalResources.current
    var selectedAction by remember(
        companionState.activeApprovalAction,
        companionState.activeApprovalTargetPath,
        companionState.pendingWorkOffsetBytes
    ) {
        mutableStateOf(companionState.activeApprovalAction)
    }
    var targetPath by remember(
        companionState.activeApprovalTargetPath,
        companionState.activeApprovalAction,
        companionState.pendingWorkOffsetBytes
    ) {
        mutableStateOf(companionState.activeApprovalTargetPath)
    }
    var summary by remember { mutableStateOf("") }

    Text(
        text = uiResources.getString(R.string.ui_look_at_files_on_your_pc),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold
    )
    Text(
        text = uiResources.getString(R.string.ui_list_a_shared_folder_or_preview_a_text_file),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (companionState.activeApproval != null || companionState.activeTask != null) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(
                onClick = onClearWorkState,
                enabled = !pairingBusy && !companionState.isRequestingApproval && !companionState.isCancellingWorkTask
            ) {
                Text(uiResources.getString(R.string.ui_clear_work))
            }
        }
    }

    companionState.activeApproval?.let { approval ->
        val consumedByVisibleTask = approval.status == "CONSUMED" &&
            companionState.activeTask?.approvalId == approval.approvalId
        if (!consumedByVisibleTask) {
            CompanionApprovalCard(
                approval = approval,
                targetPath = companionState.activeApprovalTargetPath,
                requestedOffsetBytes = companionState.pendingWorkOffsetBytes,
                isPollingApproval = companionState.isPollingApproval,
                isRunningWorkTask = companionState.isRunningWorkTask,
                pairingBusy = pairingBusy,
                busy = busy,
                onRefreshApproval = onRefreshApproval,
                onWaitForApproval = onWaitForApproval,
                onStopWaitingForApproval = onStopWaitingForApproval,
                onStartWorkTask = onStartWorkTask
            )
        }
    }

    companionState.activeTask?.let { task ->
        CompanionWorkTaskCard(
            task = task,
            currentTargetPath = companionState.activeApprovalTargetPath,
            isRunningWorkTask = companionState.isRunningWorkTask,
            isCancellingWorkTask = companionState.isCancellingWorkTask,
            pairingBusy = pairingBusy,
            busy = busy,
            onRefreshWorkTask = onRefreshWorkTask,
            onCancelWorkTask = onCancelWorkTask,
            onStageWorkTarget = onStageWorkTarget,
            onInsertResultIntoDraft = onInsertResultIntoDraft
        )
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
    ) {
        WorkActionType.entries.forEach { action ->
            OrbitFilterChip(
                selected = selectedAction == action,
                onClick = { if (!busy) selectedAction = action },
                enabled = !busy,
                label = { Text(action.label(uiResources)) }
            )
        }
    }

    OrbitTextField(
        value = targetPath,
        onValueChange = { targetPath = it },
        label = uiResources.getString(R.string.ui_path_on_your_pc),
        placeholder = if (selectedAction == WorkActionType.LIST_DIRECTORY) uiResources.getString(R.string.ui_e_g_c_projects_orbit_shared)
                else uiResources.getString(R.string.ui_e_g_c_projects_orbit_shared_notes_txt),
        supportingText = uiResources.getString(R.string.ui_the_full_path_starting_with_the_drive_letter_inside),
        singleLine = true,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth()
    )

    OrbitTextField(
        value = summary,
        onValueChange = { summary = it },
        label = uiResources.getString(R.string.ui_note_for_your_pc_optional),
        placeholder = uiResources.getString(R.string.ui_shown_on_your_pc_when_you_approve),
        singleLine = true,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth()
    )

    if (companionState.pendingWorkOffsetBytes != null && selectedAction == WorkActionType.READ_FILE_PREVIEW) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
        ) {
            Text(
                text = uiResources.getString(R.string.ui_next_part_starts_at_byte, companionState.pendingWorkOffsetBytes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
            TextButton(
                onClick = { onStageWorkTarget(selectedAction, targetPath, null) },
                enabled = !busy
            ) {
                Text(uiResources.getString(R.string.ui_start_from_the_beginning))
            }
        }
    }

    companionState.errorMessage?.let { err ->
        OrbitProblem(text = companionNotice(uiResources, err, companionState), style = MaterialTheme.typography.bodySmall)
    } ?: companionState.statusMessage?.let { msg ->
        Text(
            text = companionNotice(uiResources, msg, companionState),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )
    }

    OrbitButton(
        if (companionState.isRequestingApproval) uiResources.getString(R.string.ui_requesting_approval) else uiResources.getString(R.string.ui_request_approval_on_pc),
        onClick = {
            val cleanSummary = summary.trim().ifEmpty {
                "${selectedAction.displayName}: ${targetPath.trim()}"
            }
            onRequestApproval(selectedAction, targetPath, cleanSummary)
        },
        enabled = !busy && targetPath.isNotBlank(),
        modifier = Modifier.fillMaxWidth()
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompanionApprovalCard(
    approval: CompanionApproval,
    targetPath: String,
    requestedOffsetBytes: Int?,
    isPollingApproval: Boolean,
    isRunningWorkTask: Boolean,
    pairingBusy: Boolean,
    busy: Boolean,
    onRefreshApproval: () -> Unit,
    onWaitForApproval: () -> Unit,
    onStopWaitingForApproval: () -> Unit,
    onStartWorkTask: () -> Unit
) {
    val uiResources = LocalResources.current
    val scopeDisplay = targetPath.trim().ifBlank { approval.targetName }
    Surface(
        color = OrbitTheme.colors.surface2,
        shape = OrbitTheme.shapes.xl,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(OrbitTheme.space.m),
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
        ) {
            // "Approval " stays at the start: QA scripts match it on screen.
            Text(
                text = LocalResources.current.getString(R.string.companion_approval_request,
                    WorkActionType.values().firstOrNull { it.wireName == approval.actionType }?.label(uiResources) ?: approval.actionType),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = scopeDisplay,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = OrbitFonts.Mono
            )
            if (approval.isAssistantProposed) {
                Text(
                    text = approval.reason?.let { uiResources.getString(R.string.companion_suggested_reason, it) }
                        ?: uiResources.getString(R.string.companion_suggested),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (requestedOffsetBytes != null && approval.actionType == WorkActionType.READ_FILE_PREVIEW.wireName) {
                Text(
                    text = uiResources.getString(R.string.ui_starting_at_byte, requestedOffsetBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = CompanionStatusText.approvalLine(approval.status, waiting = isPollingApproval, resources = uiResources),
                style = MaterialTheme.typography.bodySmall,
                color = when (approval.status) {
                    "APPROVED" -> MaterialTheme.colorScheme.primary
                    "DENIED", "EXPIRED", "REVOKED" -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            // The ID matches the request shown in PC file sharing on the PC.
            Text(
                text = uiResources.getString(R.string.ui_request, approval.approvalId, approval.status),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // FlowRow, not a weighted Row: at large font sizes a button moves to its own line instead of squeezing.
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s),
                verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
            ) {
                if (approval.status == "PENDING" && isPollingApproval) {
                    OrbitButton(
                        uiResources.getString(R.string.ui_stop_waiting),
                        onClick = onStopWaitingForApproval,
                        enabled = !pairingBusy,
                        style = OrbitButtonStyle.Secondary
                    )
                } else if (approval.status == "PENDING") {
                    OrbitButton(
                        uiResources.getString(R.string.ui_check_once),
                        onClick = onRefreshApproval,
                        enabled = !busy,
                        style = OrbitButtonStyle.Secondary
                    )
                    OrbitButton(
                        uiResources.getString(R.string.ui_wait_for_pc),
                        onClick = onWaitForApproval,
                        enabled = !busy,
                        style = OrbitButtonStyle.Secondary
                    )
                }
                if (approval.status == "APPROVED") {
                    OrbitButton(
                        if (isRunningWorkTask) uiResources.getString(R.string.ui_running) else uiResources.getString(R.string.ui_run_task),
                        onClick = onStartWorkTask,
                        enabled = !busy
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompanionWorkTaskCard(
    task: WorkTask,
    currentTargetPath: String,
    isRunningWorkTask: Boolean,
    isCancellingWorkTask: Boolean,
    pairingBusy: Boolean,
    busy: Boolean,
    onRefreshWorkTask: () -> Unit,
    onCancelWorkTask: () -> Unit,
    onStageWorkTarget: (actionType: WorkActionType, targetPath: String, offsetBytes: Int?) -> Unit,
    onInsertResultIntoDraft: () -> Unit
) {
    val uiResources = LocalResources.current
    val active = task.status == "QUEUED" || task.status == "RUNNING"
    Surface(
        color = OrbitTheme.colors.surface2,
        shape = OrbitTheme.shapes.xl,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(OrbitTheme.space.m),
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
        ) {
            Text(
                text = CompanionStatusText.taskLine(task.status, task.progressPercent, uiResources),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = when (task.status) {
                    "COMPLETED" -> MaterialTheme.colorScheme.primary
                    "FAILED", "CANCELLED" -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Text(
                text = (WorkActionType.values().firstOrNull { it.wireName == task.actionType }?.label(uiResources) ?: task.actionType) +
                    ", ${task.targetName}",
                style = MaterialTheme.typography.bodySmall
            )
            task.error?.takeIf { it.isNotBlank() }?.let { err ->
                OrbitProblem(text = err, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                text = uiResources.getString(R.string.ui_task, task.taskId, task.status),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (active) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s),
                    verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
                ) {
                    OrbitButton(
                        if (isRunningWorkTask) uiResources.getString(R.string.ui_checking) else uiResources.getString(R.string.ui_refresh_task),
                        onClick = onRefreshWorkTask,
                        enabled = !busy,
                        style = OrbitButtonStyle.Secondary
                    )
                    OrbitButton(
                        if (isCancellingWorkTask) uiResources.getString(R.string.ui_cancelling) else uiResources.getString(R.string.ui_cancel_task),
                        onClick = onCancelWorkTask,
                        enabled = !pairingBusy && !isCancellingWorkTask,
                        style = OrbitButtonStyle.Secondary
                    )
                }
            }
            task.result?.let { result ->
                WorkTaskResultPreview(
                    task = task,
                    result = result,
                    currentTargetPath = currentTargetPath,
                    busy = busy,
                    onStageWorkTarget = onStageWorkTarget,
                    onInsertResultIntoDraft = onInsertResultIntoDraft
                )
            }
        }
    }
}

@Composable
private fun WorkTaskResultPreview(
    task: WorkTask,
    result: WorkTaskResult,
    currentTargetPath: String,
    busy: Boolean,
    onStageWorkTarget: (actionType: WorkActionType, targetPath: String, offsetBytes: Int?) -> Unit,
    onInsertResultIntoDraft: () -> Unit
) {
    val uiResources = LocalResources.current
    val canInsertIntoDraft = CompanionPathHelper.formatWorkResultForDraft(task) != null
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(OrbitTheme.space.s),
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
        ) {
            if (result.actionType == WorkActionType.LIST_DIRECTORY.wireName || result.entries.isNotEmpty()) {
                val parent = CompanionPathHelper.parentPath(currentTargetPath)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = companionFolderSummary(
                            uiResources,
                            result.directoryName,
                            result.entryCount ?: result.entries.size,
                            result.truncated
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    if (parent != null) {
                        TextButton(
                            onClick = { onStageWorkTarget(WorkActionType.LIST_DIRECTORY, parent, null) },
                            enabled = !busy
                        ) {
                            Text(uiResources.getString(R.string.ui_up))
                        }
                    }
                }
                if (result.entries.isEmpty()) {
                    Text(
                        text = companionEmptyFolderHint(uiResources, result, hasParent = parent != null),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = uiResources.getString(R.string.ui_tap_a_folder_or_file_to_set_it_up),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    result.entries.take(50).forEach { entry ->
                        val sizeSuffix = entry.sizeBytes?.let { " ($it B)" }.orEmpty()
                        val nextAction = when (entry.kind) {
                            "dir" -> WorkActionType.LIST_DIRECTORY
                            "file" -> WorkActionType.READ_FILE_PREVIEW
                            else -> null
                        }
                        val nextPath = CompanionPathHelper.joinPath(currentTargetPath, entry.name)
                        val rowModifier = if (nextAction != null && !busy) {
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = OrbitTheme.space.touch)
                                .clickable(role = Role.Button, onClickLabel = uiResources.getString(R.string.ui_use_for_next_request)) {
                                    onStageWorkTarget(nextAction, nextPath, null)
                                }
                                .padding(vertical = OrbitTheme.space.xs)
                        } else {
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = OrbitTheme.space.xs)
                        }
                        Text(
                            text = when (entry.kind) {
                                "dir" -> uiResources.getString(R.string.ui_folder, entry.name)
                                "file" -> entry.name + sizeSuffix
                                "symlink" -> uiResources.getString(R.string.ui_link_blocked, entry.name)
                                else -> uiResources.getString(R.string.ui_preview_unavailable, entry.name)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = OrbitFonts.Mono,
                            color = if (nextAction != null) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = rowModifier
                        )
                    }
                }
            } else {
                val startOffset = result.offsetBytes ?: 0
                val bytesRead = result.bytesRead ?: 0
                val totalBytes = result.totalSizeBytes ?: 0L
                val endOffset = startOffset + bytesRead
                val encodingLabel = result.encoding?.takeIf { it.isNotBlank() }?.let { ", $it" }.orEmpty()
                Text(
                    text = uiResources.getString(if (result.truncated) R.string.companion_file_part_cut else R.string.companion_file_part,
                        result.fileName ?: uiResources.getString(R.string.companion_shared_file),
                        "$startOffset..$endOffset/$totalBytes B$encodingLabel"),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                result.sha256?.takeIf { it.isNotBlank() }?.let { digest ->
                    Text(
                        text = uiResources.getString(R.string.companion_sha256, digest.take(16)),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = OrbitFonts.Mono,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (result.isBinary == true) {
                    Text(
                        text = uiResources.getString(R.string.ui_this_isn_t_a_text_file_so_there_s),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = result.previewText.orEmpty().ifEmpty { if (startOffset > 0) uiResources.getString(R.string.ui_you_ve_reached_the_end_of_the_file) else uiResources.getString(R.string.ui_this_file_is_empty) },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = OrbitFonts.Mono,
                        modifier = Modifier
                            .fillMaxWidth()
                    )
                    if (result.truncated && bytesRead > 0 && currentTargetPath.isNotBlank()) {
                        val nextOffset = startOffset + bytesRead
                        OrbitButton(
                            uiResources.getString(R.string.ui_set_up_the_next_part_from_byte, nextOffset),
                            onClick = {
                                onStageWorkTarget(WorkActionType.READ_FILE_PREVIEW, currentTargetPath, nextOffset)
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                            style = OrbitButtonStyle.Secondary
                        )
                    }
                }
            }
            if (canInsertIntoDraft) {
                OrbitButton(
                    uiResources.getString(R.string.ui_add_to_message),
                    onClick = onInsertResultIntoDraft,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    style = OrbitButtonStyle.Secondary
                )
            }
        }
    }
}

/** Maps only the phone's own messages. Keep genuine remote diagnostics and identifiers unchanged. */
private fun companionNotice(resources: Resources, text: String, state: CompanionUiState): String {
    val fixed = when (text) {
        "Checking your PC…" -> R.string.locale_checking_connection_to_your_pc
        "Completing encrypted pairing with your PC…" -> R.string.locale_completing_encrypted_pairing_with_your_pc
        "Unpairing from your PC…" -> R.string.locale_unpairing_from_your_pc
        "Couldn't save the PC pairing. Try pairing again." -> R.string.locale_couldn_t_save_the_pc_pairing_try_pairing
        "Update file sharing on your PC and pair again with a new code. Nothing was saved." -> R.string.companion_pc_proof_missing
        "This PC couldn't prove it showed you that code. Nothing was saved. Check the address and pair again with a new code." -> R.string.companion_pc_proof_failed
        "This phone is unpaired on your PC. Choose Pair again to use a new code." -> R.string.companion_unpaired_on_pc
        "Pairing checked." -> R.string.companion_pairing_checked
        "PC files paired." -> R.string.locale_pc_files_paired
        "PC files removed from this phone." -> R.string.locale_pc_files_removed_from_this_phone
        "Already unpaired on your PC; cleared on this phone." -> R.string.locale_already_unpaired_on_your_pc_cleared_on_this
        "PC files cleared on this phone." -> R.string.locale_pc_files_cleared_on_this_phone
        "Cleared active PC Work approval/result." -> R.string.locale_cleared_active_pc_work_approval_result
        "Only completed directory listings or UTF-8 text previews can be inserted into chat." -> R.string.locale_only_completed_directory_listings_or_utf_8_text
        "Inserted PC Work result into chat draft." -> R.string.locale_inserted_pc_work_result_into_chat_draft
        "Target path on Windows PC is required." -> R.string.locale_target_path_on_windows_pc_is_required
        "Sent to your PC. Approve or deny it there." -> R.string.locale_sent_to_your_pc_approve_or_deny_it
        "Target path is missing for approved request." -> R.string.locale_target_path_is_missing_for_approved_request
        CompanionStatusText.unreachable(loopback = true) -> R.string.locale_can_t_reach_your_pc_this_address_only
        CompanionStatusText.unreachable(loopback = false) -> R.string.locale_can_t_reach_your_pc_check_that_your
        else -> null
    }
    if (fixed != null) return resources.getString(fixed)
    val approval = state.activeApproval
    val task = state.activeTask
    return when {
        approval != null && text == "Approval ${approval.approvalId} requested. Approve it on your PC." ->
            resources.getString(R.string.locale_approval_requested_approve_it_on_your_pc, approval.approvalId)
        approval != null && text == "Waiting for explicit Windows owner approval (${approval.approvalId})..." ->
            resources.getString(R.string.locale_waiting_for_explicit_windows_owner_approval, approval.approvalId)
        approval != null && text == "Approval ${approval.approvalId} is still PENDING. Tap Wait or Check Once to continue checking." ->
            resources.getString(R.string.locale_approval_is_still_pending_tap_wait_or_check, approval.approvalId)
        approval != null && text == "Explicit Windows owner approval is required (current state: ${approval.status})." ->
            resources.getString(R.string.locale_explicit_windows_owner_approval_is_required_current_state, approval.status)
        task != null && text == "Work task ${task.taskId}: ${task.status} (${task.progressPercent}%)." ->
            resources.getString(R.string.locale_work_task, task.taskId, task.status, task.progressPercent)
        else -> companionDetail(resources, text) ?: pcErrorCopy(text).text(resources)
    }
}

internal fun WorkActionType.label(resources: Resources): String = resources.getString(when (this) {
    WorkActionType.LIST_DIRECTORY -> R.string.companion_list_directory
    WorkActionType.READ_FILE_PREVIEW -> R.string.companion_read_preview
})

/** The phone's own sentences with an address, request or file in them. */
private val companionDetails = listOf(
    """Can't reach your PC at ([0-9.]+)\. Check that Wi-Fi mode is on .*""" to R.string.companion_wifi_unreachable,
    """Your PC stopped accepting file requests from this phone \((.+)\)\. Use a new code .*""" to R.string.companion_access_stopped,
    """Waiting for explicit approval on your PC \((.+)\)…""" to R.string.companion_waiting_approval,
    """Approval (\S+) was ([A-Z]+) on your PC\. Request it again .*""" to R.string.companion_approval_ended,
    """Approval (\S+) APPROVED on Windows PC\. Ready to run\.""" to R.string.companion_approval_ready,
    """Approval (\S+): ([A-Z]+)\.""" to R.string.companion_approval_status,
    """Stopped waiting for approval (\S+)\. Tap .*""" to R.string.companion_stopped_waiting,
    """Work task (\S+) is still active; tap .*""" to R.string.companion_task_still_active,
    """Work task (\S+): ([A-Z]+)\.""" to R.string.companion_task_status,
    """Starting approved (.+) task\.\.\.""" to R.string.companion_task_starting,
    """(Staged .+\.) Approval (\S+) \(([A-Z]+)\) was for a different target and no longer applies\.""" to R.string.companion_staged_detached,
    """Staged next chunk for (.+) from byte (\d+)\. Request .*""" to R.string.companion_staged_next,
    """Staged (.+?) for '(.+)'\. Request .*""" to R.string.companion_staged,
).map { (english, id) -> Regex(english) to id }

private fun companionDetail(resources: Resources, text: String): String? {
    for ((english, id) in companionDetails) {
        val words = english.matchEntire(text)?.groupValues?.drop(1) ?: continue
        val shown = words.map { word ->
            WorkActionType.values().firstOrNull { it.displayName == word }?.label(resources)
                ?: if (word.startsWith("Staged ")) companionDetail(resources, word) ?: word else word
        }
        return resources.getString(id, *shown.toTypedArray())
    }
    return null
}

internal object CompanionPairingSheetHelper {

    fun validateBaseUrl(rawUrl: String): String? {
        val input = rawUrl.trim()
        if (input.isEmpty()) {
            return "Enter your PC's address."
        }
        if (input.any { it.isWhitespace() }) {
            return "Address cannot contain spaces."
        }
        // Validate an explicit port before normalization can supply the default one.
        val trimmed = if ("://" in input) input else "http://$input"
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) {
            return "Address must start with http:// or https://."
        }
        val scheme = trimmed.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") {
            return "Address must start with http:// or https://."
        }
        val rest = trimmed.substring(schemeEnd + 3)
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.isEmpty()) {
            return "Address must include a host or IP address."
        }
        val hostPart: String
        val portPart: String?
        if (authority.startsWith("[")) {
            val closeBracket = authority.indexOf(']')
            if (closeBracket <= 1) {
                return "That IPv6 address isn't valid."
            }
            hostPart = authority.substring(1, closeBracket)
            val afterBracket = authority.substring(closeBracket + 1)
            portPart = when {
                afterBracket.isEmpty() -> null
                afterBracket.startsWith(":") -> afterBracket.substring(1)
                else -> return "That port isn't valid."
            }
        } else {
            val colonIndex = authority.indexOf(':')
            if (colonIndex >= 0) {
                hostPart = authority.substring(0, colonIndex)
                portPart = authority.substring(colonIndex + 1)
            } else {
                hostPart = authority
                portPart = null
            }
        }
        if (hostPart.isBlank()) {
            return "Address must include a host or IP address."
        }
        if (portPart != null) {
            val port = portPart.toIntOrNull()
            if (port == null || port !in 1..65535) {
                return "Port must be a number between 1 and 65535."
            }
        }
        return CompanionUrlSafety.validate(trimmed)
    }

    fun normalizeBaseUrl(rawUrl: String): String = CompanionUrlSafety.normalize(rawUrl)

    fun normalizeDeviceName(rawName: String): String =
        rawName.trim().ifBlank { CompanionDefaults.DEFAULT_DEVICE_NAME }

    fun statusForAddress(state: CompanionUiState, address: String): CompanionUiState =
        if (normalizeBaseUrl(address) == normalizeBaseUrl(state.config.baseUrl)) state
        else state.copy(health = null, statusMessage = null, errorMessage = null)

    fun connectionStatusHint(state: CompanionUiState): String? = when {
        state.isCheckingHealth -> "Checking your PC…"
        state.isPairing -> "Completing encrypted pairing with your PC…"
        state.isRevoking -> "Unpairing from your PC…"
        // The operation already supplies a specific error. A wrong code doesn't mean the PC is offline.
        else -> null
    }

    fun canSubmitPairing(
        pairingBusy: Boolean,
        baseUrl: String,
        pairingId: String,
        pairingCode: String
    ): Boolean {
        if (pairingBusy) return false
        if (validateBaseUrl(baseUrl) != null) return false
        val normalized = CompanionPairingInputParser.normalize(pairingId, pairingCode)
        return normalized.pairingId.isNotBlank() && normalized.pairingCode.isNotBlank()
    }
}

internal fun companionEmptyFolderHint(resources: Resources, result: WorkTaskResult, hasParent: Boolean): String = when {
    result.truncated || (result.entryCount ?: 0) > 0 -> resources.getString(R.string.companion_folder_names_missing)
    hasParent -> resources.getString(R.string.companion_empty_folder_up, resources.getString(R.string.ui_up))
    else -> resources.getString(R.string.ui_this_folder_is_empty)
}

internal fun companionFolderSummary(
    resources: Resources,
    directoryName: String?,
    entryCount: Int,
    truncated: Boolean
): String {
    val name = directoryName ?: resources.getString(R.string.ui_shared_folder)
    val summary = resources.getQuantityString(R.plurals.companion_folder_entries, entryCount, name, entryCount)
    return if (truncated) resources.getString(R.string.companion_folder_entries_truncated, summary) else summary
}
