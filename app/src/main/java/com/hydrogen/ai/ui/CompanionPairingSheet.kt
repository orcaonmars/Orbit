package com.hydrogen.ai.ui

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
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
    if (!companionState.canManagePcFiles) return
    val savedLink = companionState.session
    var replacing by remember(savedLink) { mutableStateOf(false) }
    val editing = replacing || savedLink == null
    var baseUrl by remember(savedLink, editing) { mutableStateOf(savedLink?.baseUrl ?: companionState.config.baseUrl) }
    var deviceName by remember(savedLink, editing) { mutableStateOf(savedLink?.deviceName ?: companionState.config.deviceName) }
    var pairingId by remember(savedLink, editing) { mutableStateOf("") }
    var pairingCode by remember(savedLink, editing) { mutableStateOf("") }
    var submitted by remember(savedLink, editing, baseUrl, pairingId, pairingCode) { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pairingBusy = companionState.isCheckingHealth || companionState.isPairing || companionState.isRevoking
    val busy = pairingBusy || companionState.isWorkBusy
    val baseUrlError = CompanionPairingSheetHelper.validateBaseUrl(baseUrl)

    LaunchedEffect(Unit) {
        if (savedLink != null && !busy && baseUrlError == null) {
            onCheckHealth(
                CompanionPairingSheetHelper.normalizeBaseUrl(baseUrl),
                CompanionPairingSheetHelper.normalizeDeviceName(deviceName)
            )
        }
    }

    ModalBottomSheet(
        modifier = Modifier.orbitLift(),
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = OrbitTheme.space.xl, vertical = OrbitTheme.space.m),
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
        ) {
            Text("PC files", Modifier.fillMaxWidth().semantics { heading() }, style = OrbitTheme.type.titleLarge)
            if (!editing) {
                Text("Using your saved Companion pairing. Each read needs approval on that PC.",
                    style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.muted)
                CompanionStatusCard(CompanionPairingSheetHelper.statusForAddress(companionState, baseUrl))
                OutlinedButton(
                    shape = com.hydrogen.ai.ui.OrbitButtonShape,
                    onClick = {
                        onCheckHealth(
                            CompanionPairingSheetHelper.normalizeBaseUrl(baseUrl),
                            CompanionPairingSheetHelper.normalizeDeviceName(deviceName)
                        )
                    },
                    enabled = !busy && baseUrlError == null
                ) {
                    Text(if (companionState.isCheckingHealth) "Checking…" else "Check connection")
                }
                OrbitButton("Replace file pairing", { replacing = true }, Modifier.fillMaxWidth(),
                    style = OrbitButtonStyle.Secondary, enabled = !busy)
            } else {
                if (savedLink != null) {
                    DeskFileHint("Your saved file pairing stays until a new code works. Replacing it clears earlier file requests and previews, not your Desktop tasks.")
                    OrbitButton("Keep current pairing", { replacing = false }, Modifier.fillMaxWidth(),
                        style = OrbitButtonStyle.Secondary, enabled = !busy)
                }
                companionState.errorMessage?.takeIf { submitted || savedLink == null }?.let { error ->
                    Text(error, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                        color = OrbitTheme.colors.negative, style = OrbitTheme.type.bodyMedium)
                }
                Text(
                    text = "On Wi-Fi, turn on Wi-Fi mode in Orbit PC Companion and enter the address it shows, " +
                        "like 192.168.1.20. The default address on this phone is ${CompanionDefaults.defaultUrl()}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Orbit PC Companion address") },
                    placeholder = { Text(CompanionDefaults.defaultUrl()) },
                    isError = baseUrlError != null,
                    supportingText = baseUrlError?.let { err -> { Text(err) } },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = deviceName,
                    onValueChange = { deviceName = it },
                    label = { Text("Name for this phone") },
                    placeholder = { Text(CompanionDefaults.DEFAULT_DEVICE_NAME) },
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
                TextButton(onClick = onDismiss) { Text(if (companionState.isPairing) "Cancel pairing" else "Close") }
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
                Text(if (health?.status.equals("unpaired", ignoreCase = true)) "Reconnect PC files"
                    else CompanionStatusText.headline(paired), style = OrbitTheme.type.titleMedium)
            }
            if (companionState.isCheckingHealth) {
                Text("Checking your connection…", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
            }
            if (health != null || (!companionState.isCheckingHealth && companionState.errorMessage == null)) {
                CompanionStatusText.summary(paired, health).forEach { line ->
                    Text(line, style = MaterialTheme.typography.bodyMedium)
                }
            }
            CompanionStatusText.safetyNote(health)?.let { note ->
                Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            CompanionStatusText.safetyWarning(health)?.let { warning ->
                Text(warning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            companionState.statusMessage?.let { msg ->
                Text(msg, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.accent)
            }
            companionState.errorMessage?.let { err ->
                Text(err, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.negative)
            }
            CompanionPairingSheetHelper.connectionStatusHint(companionState)?.let { hint ->
                Text(
                    text = hint,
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
                    Text(if (showDetails) "Hide technical details" else "Technical details")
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
    if (editing) {
        var revealCode by remember { mutableStateOf(false) }
        Text(
            text = "Pair with your PC",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "On your PC, open Orbit PC Companion and click Generate pairing code. Type the pairing ID and " +
                "code it shows. Each code works once and expires quickly.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = pairingId,
            onValueChange = onPairingIdChange,
            label = { Text("Pairing ID") },
            placeholder = { Text("Paste the ID, or the whole pairing text") },
            singleLine = true,
            enabled = !pairingBusy,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = pairingCode,
            onValueChange = onPairingCodeChange,
            label = { Text("Pairing code") },
            singleLine = true,
            enabled = !pairingBusy,
            visualTransformation = if (revealCode) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(onClick = { revealCode = !revealCode }, enabled = !pairingBusy) {
                    Text(if (revealCode) "Hide" else "Show")
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        // The recovery label is also used by the PC pairing checks.
        OrbitButton(
            text = if (companionState.isPairing) "Pairing…" else "Pair Orbit PC Companion",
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
                title = if (choice == FilePairRemoval.REVOKE) "Unpair PC files?" else "Remove file pairing?",
                message = if (choice == FilePairRemoval.REVOKE) {
                    "This ends file access here and on the PC. Desktop tasks stay paired."
                } else {
                    "This phone will forget file access. Revoke it separately on the PC. Desktop tasks stay paired."
                },
                confirmLabel = if (choice == FilePairRemoval.REVOKE) "Unpair" else "Remove",
                dismissLabel = "Cancel",
                destructive = true,
                onDismiss = { removal = null },
                onConfirm = {
                    removal = null
                    if (choice == FilePairRemoval.REVOKE) onRevoke() else onClearLocalSession()
                }
            )
        }
        var showRemoval by remember(companionState.session) { mutableStateOf(false) }
        OrbitButton(if (showRemoval) "Keep file access" else "End file access",
            { showRemoval = !showRemoval }, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Ghost, enabled = !pairingBusy)
        if (showRemoval) {
            OrbitButton(if (companionState.isRevoking) "Unpairing…" else "Unpair",
                { removal = FilePairRemoval.REVOKE }, Modifier.fillMaxWidth(),
                style = OrbitButtonStyle.Danger, enabled = !pairingBusy)
            OrbitButton("Remove from phone", { removal = FilePairRemoval.LOCAL }, Modifier.fillMaxWidth(),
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
        text = "Look at files on your PC",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold
    )
    Text(
        text = "List a shared folder or preview a text file, read-only. Orbit only sees folders you shared in Orbit PC Companion, " +
            "and you approve each request on your PC.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (companionState.activeApproval != null || companionState.activeTask != null) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(
                onClick = onClearWorkState,
                enabled = !pairingBusy && !companionState.isRequestingApproval && !companionState.isCancellingWorkTask
            ) {
                Text("Clear work")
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
            FilterChip(
                selected = selectedAction == action,
                onClick = { if (!busy) selectedAction = action },
                enabled = !busy,
                label = { Text(action.displayName) }
            )
        }
    }

    OutlinedTextField(
        value = targetPath,
        onValueChange = { targetPath = it },
        label = { Text("Path on your PC") },
        placeholder = {
            Text(
                if (selectedAction == WorkActionType.LIST_DIRECTORY) "e.g. C:\\Projects\\Orbit-Shared"
                else "e.g. C:\\Projects\\Orbit-Shared\\notes.txt"
            )
        },
        supportingText = {
            Text("The full path, starting with the drive letter, inside a folder you shared on your PC.")
        },
        singleLine = true,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth()
    )

    OutlinedTextField(
        value = summary,
        onValueChange = { summary = it },
        label = { Text("Note for your PC (optional)") },
        placeholder = { Text("Shown on your PC when you approve") },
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
                text = "Next part starts at byte ${companionState.pendingWorkOffsetBytes}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
            TextButton(
                onClick = { onStageWorkTarget(selectedAction, targetPath, null) },
                enabled = !busy
            ) {
                Text("Start from the beginning")
            }
        }
    }

    companionState.errorMessage?.let { err ->
        Text(
            text = err,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    } ?: companionState.statusMessage?.let { msg ->
        Text(
            text = msg,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )
    }

    Button(
        shape = com.hydrogen.ai.ui.OrbitButtonShape,
        onClick = {
            val cleanSummary = summary.trim().ifEmpty {
                "${selectedAction.displayName}: ${targetPath.trim()}"
            }
            onRequestApproval(selectedAction, targetPath, cleanSummary)
        },
        enabled = !busy && targetPath.isNotBlank(),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(if (companionState.isRequestingApproval) "Requesting approval…" else "Request approval on PC")
    }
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
                text = "Approval request: " +
                    (WorkActionType.values().firstOrNull { it.wireName == approval.actionType }?.displayName ?: approval.actionType),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = scopeDisplay,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = OrbitFonts.Mono
            )
            if (approval.isAssistantProposed) {
                Text(
                    text = approval.reason?.let { "Suggested by Orbit in chat: “$it”" } ?: "Suggested by Orbit in chat.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (requestedOffsetBytes != null && approval.actionType == WorkActionType.READ_FILE_PREVIEW.wireName) {
                Text(
                    text = "Starting at byte $requestedOffsetBytes",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = CompanionStatusText.approvalLine(approval.status, waiting = isPollingApproval),
                style = MaterialTheme.typography.bodySmall,
                color = when (approval.status) {
                    "APPROVED" -> MaterialTheme.colorScheme.primary
                    "DENIED", "EXPIRED", "REVOKED" -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            // The ID matches the request shown in Orbit PC Companion on the PC.
            Text(
                text = "Request ${approval.approvalId}, ${approval.status}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // FlowRow, not a weighted Row: at large font sizes a button moves to its own line instead of squeezing.
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s),
                verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
            ) {
                if (approval.status == "PENDING" && isPollingApproval) {
                    OutlinedButton(
                        shape = com.hydrogen.ai.ui.OrbitButtonShape,
                        onClick = onStopWaitingForApproval,
                        enabled = !pairingBusy
                    ) {
                        Text("Stop waiting")
                    }
                } else if (approval.status == "PENDING") {
                    OutlinedButton(
                        shape = com.hydrogen.ai.ui.OrbitButtonShape,
                        onClick = onRefreshApproval,
                        enabled = !busy
                    ) {
                        Text("Check once")
                    }
                    OutlinedButton(
                        shape = com.hydrogen.ai.ui.OrbitButtonShape,
                        onClick = onWaitForApproval,
                        enabled = !busy
                    ) {
                        Text("Wait for PC")
                    }
                }
                if (approval.status == "APPROVED") {
                    Button(
                        shape = com.hydrogen.ai.ui.OrbitButtonShape,
                        onClick = onStartWorkTask,
                        enabled = !busy
                    ) {
                        Text(if (isRunningWorkTask) "Running…" else "Run task")
                    }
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
                text = CompanionStatusText.taskLine(task.status, task.progressPercent),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = when (task.status) {
                    "COMPLETED" -> MaterialTheme.colorScheme.primary
                    "FAILED", "CANCELLED" -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Text(
                text = (WorkActionType.values().firstOrNull { it.wireName == task.actionType }?.displayName ?: task.actionType) +
                    ", ${task.targetName}",
                style = MaterialTheme.typography.bodySmall
            )
            task.error?.takeIf { it.isNotBlank() }?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Text(
                text = "Task ${task.taskId}, ${task.status}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (active) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s),
                    verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
                ) {
                    OutlinedButton(
                        shape = com.hydrogen.ai.ui.OrbitButtonShape,
                        onClick = onRefreshWorkTask,
                        enabled = !busy
                    ) {
                        Text(if (isRunningWorkTask) "Checking…" else "Refresh task")
                    }
                    OutlinedButton(
                        shape = com.hydrogen.ai.ui.OrbitButtonShape,
                        onClick = onCancelWorkTask,
                        enabled = !pairingBusy && !isCancellingWorkTask
                    ) {
                        Text(if (isCancellingWorkTask) "Cancelling…" else "Cancel task")
                    }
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
                        text = "Folder: ${result.directoryName ?: "Shared folder"}, ${result.entryCount ?: result.entries.size} entries" +
                            if (result.truncated) " (truncated)" else "",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    if (parent != null) {
                        TextButton(
                            onClick = { onStageWorkTarget(WorkActionType.LIST_DIRECTORY, parent, null) },
                            enabled = !busy
                        ) {
                            Text("Up")
                        }
                    }
                }
                if (result.entries.isEmpty()) {
                    Text(
                        text = "This folder is empty.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = "Tap a folder or file to set it up as your next request.",
                        style = MaterialTheme.typography.labelSmall,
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
                                .clickable(role = Role.Button, onClickLabel = "Use for next request") {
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
                                "dir" -> "Folder: ${entry.name}"
                                "file" -> entry.name + sizeSuffix
                                "symlink" -> "${entry.name}, link blocked"
                                else -> "${entry.name}, preview unavailable"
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
                    text = "File: ${result.fileName ?: "Shared file"}, $startOffset..$endOffset/$totalBytes B$encodingLabel" +
                        if (result.truncated) " (truncated)" else "",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                result.sha256?.takeIf { it.isNotBlank() }?.let { digest ->
                    Text(
                        text = "SHA-256: ${digest.take(16)}...",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = OrbitFonts.Mono,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (result.isBinary == true) {
                    Text(
                        text = "This isn't a text file, so there's no preview.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = result.previewText.orEmpty().ifEmpty { if (startOffset > 0) "You’ve reached the end of the file." else "This file is empty." },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = OrbitFonts.Mono,
                        modifier = Modifier
                            .fillMaxWidth()
                    )
                    if (result.truncated && bytesRead > 0 && currentTargetPath.isNotBlank()) {
                        val nextOffset = startOffset + bytesRead
                        OutlinedButton(
                            shape = com.hydrogen.ai.ui.OrbitButtonShape,
                            onClick = {
                                onStageWorkTarget(WorkActionType.READ_FILE_PREVIEW, currentTargetPath, nextOffset)
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Set up the next part (from byte $nextOffset)")
                        }
                    }
                }
            }
            if (canInsertIntoDraft) {
                OutlinedButton(
                    shape = com.hydrogen.ai.ui.OrbitButtonShape,
                    onClick = onInsertResultIntoDraft,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Add to message")
                }
            }
        }
    }
}

internal object CompanionPairingSheetHelper {

    fun validateBaseUrl(rawUrl: String): String? {
        val input = rawUrl.trim()
        if (input.isEmpty()) {
            return "Enter an Orbit PC Companion address."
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
        state.isCheckingHealth -> "Checking connection to your PC…"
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
