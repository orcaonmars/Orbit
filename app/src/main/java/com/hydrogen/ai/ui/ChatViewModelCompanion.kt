package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.companion.AskPcProposals
import com.hydrogen.ai.companion.CompanionConfig
import com.hydrogen.ai.companion.CompanionDefaults
import com.hydrogen.ai.companion.CompanionPairingInputParser
import com.hydrogen.ai.companion.CompanionPathHelper
import com.hydrogen.ai.companion.CompanionResult
import com.hydrogen.ai.companion.CompanionSession
import com.hydrogen.ai.companion.CompanionUrlSafety
import com.hydrogen.ai.companion.WorkActionType
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.VerificationState
import com.hydrogen.ai.model.allowsPcProposal
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

// Pairing with the PC file companion, its approvals and its work.

private fun ChatViewModel.companionOperationCurrent(epoch: Long): Boolean =
    epoch == companionSessionEpoch && !_uiState.value.isDeletingLocalData

internal fun ChatViewModel.cancelCompanionPollingJobs() {
    approvalPollJob?.cancel()
    approvalPollJob = null
    workTaskPollJob?.cancel()
    workTaskPollJob = null
}

internal fun ChatViewModel.invalidateCompanionConnection() {
    companionSessionEpoch++
    companionConnectionJob?.cancel()
    companionConnectionJob = null
}

/** Dismissing the sheet stops an unfinished connection, without revoking an established session. */
fun ChatViewModel.cancelCompanionConnection() {
    val current = _uiState.value.companion
    if (!current.isCheckingHealth && !current.isPairing) return
    invalidateCompanionConnection()
    _uiState.update { it.copy(companion = it.companion.copy(isCheckingHealth = false, isPairing = false)) }
}

fun ChatViewModel.checkCompanionHealth(baseUrl: String, deviceName: String) {
    val current = _uiState.value.companion
    if (_uiState.value.isDeletingLocalData || current.isCheckingHealth || current.isPairing || current.isRevoking) return
    val epoch = ++companionSessionEpoch
    val normalizedConfig = normalizeCompanionConfig(baseUrl, deviceName)
    companionSessionStore.saveConfig(normalizedConfig)
    beginCompanionConnection(normalizedConfig, pairing = false)
    companionConnectionJob = viewModelScope.launch {
        val result = companionClient.checkHealth(normalizedConfig.baseUrl)
        if (!companionOperationCurrent(epoch)) return@launch
        when (result) {
            is CompanionResult.Success -> {
                val h = result.value
                _uiState.update {
                    val staleLocalSession = it.companion.session != null &&
                        h.status.equals("unpaired", ignoreCase = true)
                    val updatedCompanion = it.companion.copy(
                        isCheckingHealth = false,
                        health = h,
                        statusMessage = if (staleLocalSession) {
                            null
                        } else {
                            // The status card describes the PC in plain words; this only confirms the tap.
                            "Connection checked."
                        },
                        errorMessage = if (staleLocalSession) {
                            "This phone is unpaired on your PC. Choose Pair again to use a new code."
                        } else {
                            null
                        }
                    )
                    it.copy(
                        companion = updatedCompanion,
                        readiness = it.readiness.copy(workMode = computeWorkMode(updatedCompanion))
                    )
                }
            }
            is CompanionResult.Failure -> {
                _uiState.update {
                    val updatedCompanion = it.companion.copy(
                        isCheckingHealth = false,
                        errorMessage = result.userMessage
                    )
                    it.copy(
                        companion = updatedCompanion,
                        readiness = it.readiness.copy(workMode = computeWorkMode(updatedCompanion))
                    )
                }
            }
        }
    }
}

private fun ChatViewModel.beginCompanionConnection(config: CompanionConfig, pairing: Boolean) {
    // Drop old capabilities, not a refusal on the saved link. A failed or cancelled
    // replacement is not evidence that the previous PC has turned file access back on.
    _uiState.update {
        val prior = it.companion
        val connecting = prior.copy(
            config = config,
            health = prior.health?.takeIf {
                prior.isPaired && !prior.allowFileRequests && (pairing || config.baseUrl == prior.session?.baseUrl)
            },
            isCheckingHealth = !pairing,
            isPairing = pairing,
            statusMessage = null,
            errorMessage = null
        )
        it.copy(
            companion = connecting,
            readiness = it.readiness.copy(workMode = computeWorkMode(connecting))
        )
    }
}

fun ChatViewModel.pairWithCompanion(
    baseUrl: String,
    deviceName: String,
    pairingId: String,
    pairingCode: String
) {
    val current = _uiState.value.companion
    if (_uiState.value.isDeletingLocalData || current.isCheckingHealth || current.isPairing ||
        current.isRevoking || current.isWorkBusy) return
    val epoch = ++companionSessionEpoch
    val parsedChallenge = CompanionPairingInputParser.normalize(pairingId, pairingCode)
    val normalizedConfig = normalizeCompanionConfig(baseUrl, deviceName)
    // During replacement the saved address belongs to the old link until the new proof is verified
    // and saved. A failed or cancelled attempt must not redirect its next health check.
    if (!current.isPaired) companionSessionStore.saveConfig(normalizedConfig)
    beginCompanionConnection(if (current.isPaired) current.config else normalizedConfig, pairing = true)
    companionConnectionJob = viewModelScope.launch {
        val result = companionClient.pairDevice(
            baseUrl = normalizedConfig.baseUrl,
            deviceName = normalizedConfig.deviceName,
            pairingId = parsedChallenge.pairingId,
            pairingCode = parsedChallenge.pairingCode
        )
        if (!companionOperationCurrent(epoch)) {
            (result as? CompanionResult.Success)?.value?.sessionKeyBytes?.fill(0)
            return@launch
        }
        when (result) {
            is CompanionResult.Success -> {
                val session = result.value
                val accepted = try {
                    companionSessionStore.replaceSession(session) {
                        if (!companionOperationCurrent(epoch)) return@replaceSession false
                        publishFilePairing(current, session)
                        true
                    }
                } catch (cancelled: CancellationException) {
                    session.sessionKeyBytes.fill(0)
                    throw cancelled
                } catch (_: Exception) {
                    if (companionOperationCurrent(epoch)) {
                        _uiState.update { it.copy(companion = it.companion.copy(
                            isPairing = false,
                            errorMessage = "Couldn't save the PC pairing. Try pairing again."
                        )) }
                    }
                    false
                }
                if (!accepted) {
                    session.sessionKeyBytes.fill(0)
                    return@launch
                }
                val refreshedHealth = (companionClient.checkHealth(normalizedConfig.baseUrl) as? CompanionResult.Success)?.value
                if (!companionOperationCurrent(epoch)) return@launch
                _uiState.update {
                    val refreshed = it.companion.copy(isCheckingHealth = false, health = refreshedHealth)
                    it.copy(companion = refreshed, readiness = it.readiness.copy(workMode = computeWorkMode(refreshed)))
                }
            }
            is CompanionResult.Failure -> {
                _uiState.update {
                    it.copy(
                        companion = it.companion.copy(
                            isPairing = false,
                            errorMessage = result.userMessage
                        )
                    )
                }
            }
        }
    }
}

private fun ChatViewModel.publishFilePairing(current: CompanionUiState, session: CompanionSession) {
    // An approval, file result or chat button from the previous PC cannot follow the new link.
    // Closing during the optional health check keeps the newly committed session.
    cancelCompanionPollingJobs()
    current.session?.sessionKeyBytes?.takeUnless { it === session.sessionKeyBytes }?.fill(0)
    _uiState.update {
        val updatedCompanion = CompanionUiState(
            config = normalizeCompanionConfig(session.baseUrl, session.deviceName),
            isCheckingHealth = true,
            session = session,
            statusMessage = "PC files paired."
        )
        it.copy(
            companion = updatedCompanion,
            readiness = it.readiness.copy(workMode = computeWorkMode(updatedCompanion))
        )
    }
}

fun ChatViewModel.revokeCompanionPairing() {
    val current = _uiState.value.companion
    val session = current.session ?: return
    if (_uiState.value.isDeletingLocalData || current.isCheckingHealth || current.isPairing || current.isRevoking) return
    val epoch = ++companionSessionEpoch
    cancelCompanionPollingJobs()
    _uiState.update {
        it.copy(
            companion = it.companion.copy(
                isRevoking = true,
                isPollingApproval = false,
                isRunningWorkTask = false,
                statusMessage = null,
                errorMessage = null
            )
        )
    }
    viewModelScope.launch {
        val result = companionClient.revokePairing(session)
        if (!companionOperationCurrent(epoch)) return@launch
        when (result) {
            is CompanionResult.Success -> {
                companionSessionStore.clearSession()
                val refreshedHealth = (companionClient.checkHealth(session.baseUrl) as? CompanionResult.Success)?.value
                if (!companionOperationCurrent(epoch)) return@launch
                _uiState.update {
                    val updatedCompanion = it.companion.copy(
                        isRevoking = false,
                        session = null,
                        health = refreshedHealth ?: it.companion.health,
                        activeApproval = null,
                        activeApprovalTargetPath = "",
                        pendingWorkOffsetBytes = null,
                        activeTask = null,
                        statusMessage = "PC files removed from this phone.",
                        errorMessage = null
                    )
                    it.copy(
                        companion = updatedCompanion,
                        readiness = it.readiness.copy(workMode = computeWorkMode(updatedCompanion))
                    )
                }
            }
            is CompanionResult.Failure -> {
                if (result.httpStatus == 401) {
                    companionSessionStore.clearSession()
                    _uiState.update {
                        val updatedCompanion = it.companion.copy(
                            isRevoking = false,
                            session = null,
                            activeApproval = null,
                            activeApprovalTargetPath = "",
                            pendingWorkOffsetBytes = null,
                            activeTask = null,
                            statusMessage = "Already unpaired on your PC; cleared on this phone.",
                            errorMessage = null
                        )
                        it.copy(
                            companion = updatedCompanion,
                            readiness = it.readiness.copy(workMode = computeWorkMode(updatedCompanion))
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            companion = it.companion.copy(
                                isRevoking = false,
                                errorMessage = result.userMessage
                            )
                        )
                    }
                }
            }
        }
    }
}

fun ChatViewModel.clearLocalCompanionSession() {
    invalidateCompanionConnection()
    cancelCompanionPollingJobs()
    companionSessionStore.clearSession()
    clearLocalCompanionState()
}

internal fun ChatViewModel.clearLocalCompanionState(resetConfig: Boolean = false) {
    _uiState.update {
        val updatedCompanion = it.companion.copy(
            config = if (resetConfig) CompanionConfig() else it.companion.config,
            filePairingRejected = false,
            session = null,
            health = null,
            isCheckingHealth = false,
            isPairing = false,
            isRevoking = false,
            isPollingApproval = false,
            isRunningWorkTask = false,
            isCancellingWorkTask = false,
            activeApproval = null,
            activeApprovalTargetPath = "",
            pendingWorkOffsetBytes = null,
            activeTask = null,
            statusMessage = "PC files cleared on this phone.",
            errorMessage = null
        )
        it.copy(
            companion = updatedCompanion,
            readiness = it.readiness.copy(workMode = computeWorkMode(updatedCompanion))
        )
    }
}

fun ChatViewModel.stageCompanionWorkTarget(
    actionType: WorkActionType,
    targetPath: String,
    offsetBytes: Int? = null
) {
    val cleanPath = targetPath.trim()
    val safeOffset = offsetBytes?.takeIf { it > 0 && actionType == WorkActionType.READ_FILE_PREVIEW }
    // A live (PENDING/APPROVED) approval is what the Windows owner sees/grants for the exact action+path it
    // was requested with. Staging a different action or path (e.g. editing the path, then Reset Offset)
    // must detach it; otherwise the card shows it as approved for the new path and Run would pair the old
    // approvalId with a target the owner never saw. Changing only the byte offset keeps the approval.
    val before = _uiState.value.companion
    val detachedApproval = before.activeApproval?.takeIf { approval ->
        (approval.status == "PENDING" || approval.status == "APPROVED") &&
            (actionType != before.activeApprovalAction || cleanPath != before.activeApprovalTargetPath)
    }
    if (detachedApproval != null) {
        // Cancel any wait/check-once for it so a late response cannot re-attach it to the new target.
        approvalPollJob?.cancel()
        approvalPollJob = null
    }
    _uiState.update { state ->
        val current = state.companion
        val hint = if (safeOffset != null) {
            "Staged next chunk for $cleanPath from byte $safeOffset. Request PC approval to read it."
        } else {
            "Staged ${actionType.displayName} for '$cleanPath'. Request PC approval when ready."
        }
        val detachNote = detachedApproval?.let {
            " Approval ${it.approvalId} (${it.status}) was for a different target and no longer applies."
        }.orEmpty()
        state.copy(
            companion = current.copy(
                isPollingApproval = if (detachedApproval != null) false else current.isPollingApproval,
                activeApproval = if (detachedApproval != null) null else current.activeApproval,
                activeApprovalAction = actionType,
                activeApprovalTargetPath = cleanPath,
                pendingWorkOffsetBytes = safeOffset,
                statusMessage = hint + detachNote,
                errorMessage = null
            )
        )
    }
}

fun ChatViewModel.clearCompanionWorkState() {
    cancelCompanionPollingJobs()
    _uiState.update { state ->
        state.copy(
            companion = state.companion.copy(
                isPollingApproval = false,
                isRunningWorkTask = false,
                isCancellingWorkTask = false,
                activeApproval = null,
                pendingWorkOffsetBytes = null,
                activeTask = null,
                statusMessage = "Cleared active PC Work approval/result.",
                errorMessage = null
            )
        )
    }
}

fun ChatViewModel.insertCompanionResultIntoDraft(): Boolean {
    val task = _uiState.value.companion.activeTask ?: return false
    val formatted = CompanionPathHelper.formatWorkResultForDraft(task) ?: run {
        _uiState.update { state ->
            state.copy(
                companion = state.companion.copy(
                    errorMessage = "Only completed directory listings or UTF-8 text previews can be inserted into chat."
                )
            )
        }
        return false
    }
    _uiState.update { state ->
        val nextDraft = if (state.draftText.isBlank()) {
            formatted
        } else {
            state.draftText.trimEnd() + "\n\n" + formatted
        }
        state.copy(
            draftText = nextDraft,
            companion = state.companion.copy(
                statusMessage = "Inserted PC Work result into chat draft.",
                errorMessage = null
            )
        )
    }
    return true
}

fun ChatViewModel.requestCompanionApproval(
    actionType: WorkActionType,
    targetPath: String,
    summary: String,
    autoWait: Boolean = false
) {
    val current = _uiState.value.companion
    val session = current.session ?: return
    if (!current.allowFileRequests || current.isCheckingHealth) return
    if (current.isPairing || current.isRevoking || current.isRequestingApproval || current.isRunningWorkTask) return
    val cleanPath = targetPath.trim()
    if (cleanPath.isEmpty()) {
        _uiState.update {
            it.copy(companion = it.companion.copy(errorMessage = "Target path on Windows PC is required."))
        }
        return
    }
    cancelCompanionPollingJobs()
    val keepOffset = current.pendingWorkOffsetBytes?.takeIf {
        actionType == WorkActionType.READ_FILE_PREVIEW && cleanPath == current.activeApprovalTargetPath
    }
    val idempotencyKey = "apr_${UUID.randomUUID().toString().replace("-", "").take(16)}"
    _uiState.update {
        it.copy(
            companion = it.companion.copy(
                isRequestingApproval = true,
                isPollingApproval = false,
                pendingWorkOffsetBytes = keepOffset,
                statusMessage = null,
                errorMessage = null
            )
        )
    }
    viewModelScope.launch {
        val result = companionClient.requestApproval(
            session = session,
            actionType = actionType,
            targetPath = cleanPath,
            summary = summary,
            idempotencyKey = idempotencyKey
        )
        // Revoke Pairing stays enabled while this request is in flight. If the pairing was revoked, cleared or
        // replaced meanwhile, drop the late reply: binding it would resurrect a PENDING approval for an unpaired
        // device, auto-wait would poll for it and leave isPollingApproval stuck true, and a late 401 for the old
        // session must not wipe a newer pairing.
        val companionNow = _uiState.value.companion
        if (companionNow.isRevoking || companionNow.session?.keyId != session.keyId) {
            _uiState.update { it.copy(companion = it.companion.copy(isRequestingApproval = false)) }
            return@launch
        }
        when (result) {
            is CompanionResult.Success -> {
                val approval = result.value
                _uiState.update {
                    it.copy(
                        companion = it.companion.copy(
                            isRequestingApproval = false,
                            activeApproval = approval,
                            activeApprovalTargetPath = cleanPath,
                            activeApprovalAction = actionType,
                            activeTask = null,
                            statusMessage = "Approval ${approval.approvalId} requested. Approve it on your PC.",
                            errorMessage = null
                        )
                    )
                }
                if (autoWait && approval.status == "PENDING") {
                    launchApprovalPollingLoop(session, approval.approvalId)
                }
            }
            is CompanionResult.Failure -> {
                applyAuthenticatedCompanionFailure(
                    failure = result,
                    transform = { it.copy(isRequestingApproval = false) }
                )
            }
        }
    }
}

/**
 * The user tapped Send on the "Ask your PC" card under assistant message [messageId]. Re-parses that reply,
 * sends it with origin "assistant-proposed" and waits for the Windows owner's decision.
 * Nothing here approves or runs anything: the owner decides on the PC, and the user taps Run afterwards.
 *
 * [newRequest] is "Send again" after the PC let the first request expire; it needs a new idempotency key,
 * because the old one would only return the same expired request.
 */
fun ChatViewModel.sendAskPcProposal(messageId: String, newRequest: Boolean = false) {
    val state = _uiState.value
    val current = state.companion
    val session = current.session ?: return
    if (!current.allowFileRequests || current.isCheckingHealth) return
    if (current.isPairing || current.isRevoking || current.isRequestingApproval || current.isRunningWorkTask) return
    val previous = current.askPcSends[messageId]
    if (previous?.sending == true) return
    if (previous?.approvalId != null) {
        val expired = current.activeApproval?.let {
            it.approvalId == previous.approvalId && it.status == "EXPIRED"
        } == true
        if (!newRequest || !expired) return
        askPcKeys.remove(messageId)
    }
    val message = state.activeConversation?.messages
        ?.firstOrNull { it.id == messageId && it.role == MessageRole.ASSISTANT } ?: return
    if (!message.allowsPcProposal) return
    val proposal = AskPcProposals.parse(message.content) ?: return
    cancelCompanionPollingJobs()
    val idempotencyKey = askPcKeys.getOrPut(messageId) {
        "pcp_${UUID.randomUUID().toString().replace("-", "").take(20)}"
    }
    _uiState.update {
        it.copy(
            companion = it.companion.copy(
                isRequestingApproval = true,
                isPollingApproval = false,
                statusMessage = null,
                errorMessage = null,
                askPcSends = it.companion.askPcSends + (messageId to AskPcSend(sending = true))
            )
        )
    }
    viewModelScope.launch {
        val result = companionClient.proposeApproval(
            session = session,
            actionType = proposal.actionType,
            targetPath = proposal.targetPath,
            summary = proposal.summary,
            idempotencyKey = idempotencyKey,
            reason = proposal.reason
        )
        // Same late-reply rule as requestCompanionApproval: never bind a reply to a revoked or replaced pairing.
        val companionNow = _uiState.value.companion
        if (companionNow.isRevoking || companionNow.session?.keyId != session.keyId) {
            _uiState.update {
                it.copy(
                    companion = it.companion.copy(
                        isRequestingApproval = false,
                        askPcSends = it.companion.askPcSends - messageId
                    )
                )
            }
            return@launch
        }
        when (result) {
            is CompanionResult.Success -> {
                val approval = result.value
                _uiState.update {
                    it.copy(
                        companion = it.companion.copy(
                            isRequestingApproval = false,
                            activeApproval = approval,
                            activeApprovalTargetPath = proposal.targetPath,
                            activeApprovalAction = proposal.actionType,
                            pendingWorkOffsetBytes = null,
                            activeTask = null,
                            statusMessage = "Sent to your PC. Approve or deny it there.",
                            errorMessage = null,
                            askPcSends = it.companion.askPcSends + (messageId to AskPcSend(approvalId = approval.approvalId))
                        )
                    )
                }
                if (approval.status == "PENDING") {
                    launchApprovalPollingLoop(session, approval.approvalId)
                }
            }
            is CompanionResult.Failure -> {
                val calm = AskPcProposals.failureMessage(result)
                applyAuthenticatedCompanionFailure(
                    failure = if (result.httpStatus == 401) result else result.copy(userMessage = calm),
                    transform = {
                        it.copy(
                            isRequestingApproval = false,
                            askPcSends = it.askPcSends + (messageId to AskPcSend(errorMessage = calm))
                        )
                    }
                )
            }
        }
    }
}

fun ChatViewModel.refreshCompanionApprovalStatus() {
    val current = _uiState.value.companion
    val session = current.session ?: return
    val approval = current.activeApproval ?: return
    if (current.isPairing || current.isRevoking) return
    approvalPollJob?.cancel()
    approvalPollJob = null
    _uiState.update {
        it.copy(companion = it.companion.copy(isPollingApproval = true, errorMessage = null))
    }
    // Track the one-shot check as the approval poll job so Stop Waiting, a new approval request,
    // Clear Work State, task start and revoke all cancel it. Untracked, a late response could
    // resurrect a cleared approval or re-bind a stale APPROVED approval to a newly staged target.
    val job = viewModelScope.launch {
        when (val result = companionClient.getApprovalStatus(session, approval.approvalId)) {
            is CompanionResult.Success -> applyApprovalUpdate(result.value, stillWaiting = false)
            is CompanionResult.Failure -> {
                applyAuthenticatedCompanionFailure(
                    failure = result,
                    transform = { it.copy(isPollingApproval = false) }
                )
            }
        }
    }
    approvalPollJob = job
    job.invokeOnCompletion { if (approvalPollJob === job) approvalPollJob = null }
}

fun ChatViewModel.startWaitingForCompanionApproval() {
    val current = _uiState.value.companion
    val session = current.session ?: return
    val approval = current.activeApproval ?: return
    if (current.isPairing || current.isRevoking || current.isRequestingApproval || approval.status != "PENDING") return
    launchApprovalPollingLoop(session, approval.approvalId)
}

fun ChatViewModel.stopWaitingForCompanionApproval() {
    val approval = _uiState.value.companion.activeApproval
    approvalPollJob?.cancel()
    approvalPollJob = null
    _uiState.update {
        it.copy(
            companion = it.companion.copy(
                isPollingApproval = false,
                statusMessage = approval?.let { apr ->
                    "Stopped waiting for approval ${apr.approvalId}. Tap Check Once or Wait to check again."
                },
                errorMessage = null
            )
        )
    }
}

private fun ChatViewModel.launchApprovalPollingLoop(
    session: com.hydrogen.ai.companion.CompanionSession,
    approvalId: String
) {
    approvalPollJob?.cancel()
    _uiState.update {
        it.copy(
            companion = it.companion.copy(
                isPollingApproval = true,
                statusMessage = "Waiting for explicit Windows owner approval ($approvalId)...",
                errorMessage = null
            )
        )
    }
    val job = viewModelScope.launch {
        var transientErrors = 0
        val maxAttempts = companionPollConfig.maxApprovalPollAttempts.coerceAtLeast(1)
        for (attempt in 1..maxAttempts) {
            delay(companionPollConfig.approvalPollIntervalMs)
            if (_uiState.value.companion.session?.keyId != session.keyId) return@launch
            when (val result = companionClient.getApprovalStatus(session, approvalId)) {
                is CompanionResult.Success -> {
                    transientErrors = 0
                    val updated = result.value
                    val terminal = updated.status != "PENDING"
                    applyApprovalUpdate(updated, stillWaiting = !terminal && attempt < maxAttempts)
                    if (terminal) return@launch
                }
                is CompanionResult.Failure -> {
                    if (result.httpStatus == 401 || result.httpStatus == 403 || result.httpStatus == 404) {
                        applyAuthenticatedCompanionFailure(result) { it.copy(isPollingApproval = false) }
                        return@launch
                    }
                    transientErrors += 1
                    if (transientErrors >= 3) {
                        applyAuthenticatedCompanionFailure(result) { it.copy(isPollingApproval = false) }
                        return@launch
                    }
                }
            }
        }
        _uiState.update {
            it.copy(
                companion = it.companion.copy(
                    isPollingApproval = false,
                    statusMessage = "Approval $approvalId is still PENDING. Tap Wait or Check Once to continue checking."
                )
            )
        }
    }
    approvalPollJob = job
    job.invokeOnCompletion { if (approvalPollJob === job) approvalPollJob = null }
}

private fun ChatViewModel.applyApprovalUpdate(
    updated: com.hydrogen.ai.companion.CompanionApproval,
    stillWaiting: Boolean
) {
    val statusMsg = when (updated.status) {
        "APPROVED" -> "Approval ${updated.approvalId} APPROVED on Windows PC. Ready to run."
        "PENDING" -> if (stillWaiting) "Waiting for explicit approval on your PC (${updated.approvalId})…" else "Approval ${updated.approvalId}: PENDING."
        "DENIED", "EXPIRED", "REVOKED" -> null
        else -> "Approval ${updated.approvalId}: ${updated.status}."
    }
    val errorMsg = if (updated.status in setOf("DENIED", "EXPIRED", "REVOKED")) {
        "Approval ${updated.approvalId} was ${updated.status} on your PC. Request it again if you still need it."
    } else {
        null
    }
    _uiState.update {
        it.copy(
            companion = it.companion.copy(
                isPollingApproval = stillWaiting,
                activeApproval = updated,
                statusMessage = statusMsg,
                errorMessage = errorMsg
            )
        )
    }
}

fun ChatViewModel.startCompanionWorkTask(
    maxBytes: Int? = null,
    offsetBytes: Int? = null,
    maxEntries: Int? = null
) {
    val current = _uiState.value.companion
    val session = current.session ?: return
    val approval = current.activeApproval ?: return
    if (current.isPairing || current.isRevoking || current.isRunningWorkTask) return
    if (approval.status != "APPROVED") {
        _uiState.update {
            it.copy(
                companion = it.companion.copy(
                    errorMessage = "Explicit Windows owner approval is required (current state: ${approval.status})."
                )
            )
        }
        return
    }
    val targetPath = current.activeApprovalTargetPath.trim()
    if (targetPath.isEmpty()) {
        _uiState.update {
            it.copy(companion = it.companion.copy(errorMessage = "Target path is missing for approved request."))
        }
        return
    }
    cancelCompanionPollingJobs()
    val actionType = current.activeApprovalAction
    val effectiveOffsetBytes = offsetBytes ?: current.pendingWorkOffsetBytes?.takeIf {
        actionType == WorkActionType.READ_FILE_PREVIEW
    }
    val idempotencyKey = "tsk_${UUID.randomUUID().toString().replace("-", "").take(16)}"
    _uiState.update {
        it.copy(
            companion = it.companion.copy(
                isPollingApproval = false,
                isRunningWorkTask = true,
                statusMessage = "Starting approved ${actionType.displayName} task...",
                errorMessage = null
            )
        )
    }
    val job = viewModelScope.launch {
        when (
            val started = companionClient.startWorkTask(
                session = session,
                approvalId = approval.approvalId,
                actionType = actionType,
                targetPath = targetPath,
                idempotencyKey = idempotencyKey,
                maxBytes = maxBytes,
                offsetBytes = effectiveOffsetBytes,
                maxEntries = maxEntries
            )
        ) {
            is CompanionResult.Success -> {
                val task = started.value.task
                val isActiveInitial = task.status == "QUEUED" || task.status == "RUNNING"
                _uiState.update {
                    it.copy(
                        companion = it.companion.copy(
                            isRunningWorkTask = isActiveInitial,
                            activeApproval = approval.copy(status = "CONSUMED"),
                            pendingWorkOffsetBytes = null,
                            activeTask = task,
                            statusMessage = "Work task ${task.taskId}: ${task.status} (${task.progressPercent}%).",
                            errorMessage = task.error
                        )
                    )
                }
                if (isActiveInitial) {
                    pollWorkTaskUntilTerminal(session, task.taskId)
                }
            }
            is CompanionResult.Failure -> {
                applyAuthenticatedCompanionFailure(
                    failure = started,
                    transform = { comp ->
                        val updatedApproval = when {
                            started.httpStatus == 403 && started.code == "approval_expired" ->
                                comp.activeApproval?.copy(status = "EXPIRED")
                            started.httpStatus == 403 && started.code == "approval_not_granted" -> {
                                val upper = started.userMessage.uppercase()
                                val inferredStatus = when {
                                    "DENIED" in upper -> "DENIED"
                                    "EXPIRED" in upper -> "EXPIRED"
                                    "CONSUMED" in upper -> "CONSUMED"
                                    else -> "REVOKED"
                                }
                                comp.activeApproval?.copy(status = inferredStatus)
                            }
                            else -> comp.activeApproval
                        }
                        comp.copy(
                            isRunningWorkTask = false,
                            activeApproval = updatedApproval
                        )
                    }
                )
            }
        }
    }
    workTaskPollJob = job
    job.invokeOnCompletion {
        if (workTaskPollJob === job) {
            workTaskPollJob = null
        }
    }
}

private suspend fun ChatViewModel.pollWorkTaskUntilTerminal(
    session: com.hydrogen.ai.companion.CompanionSession,
    taskId: String
) {
    var transientErrors = 0
    val maxAttempts = companionPollConfig.maxWorkTaskPollAttempts.coerceAtLeast(1)
    for (attempt in 1..maxAttempts) {
        delay(companionPollConfig.workTaskPollIntervalMs)
        if (_uiState.value.companion.session?.keyId != session.keyId) return
        when (val polled = companionClient.getWorkTaskStatus(session, taskId)) {
            is CompanionResult.Success -> {
                transientErrors = 0
                val updated = polled.value.task
                val stillActive = updated.status == "QUEUED" || updated.status == "RUNNING"
                _uiState.update {
                    it.copy(
                        companion = it.companion.copy(
                            isRunningWorkTask = stillActive && attempt < maxAttempts,
                            activeTask = updated,
                            statusMessage = "Work task ${updated.taskId}: ${updated.status} (${updated.progressPercent}%).",
                            errorMessage = updated.error
                        )
                    )
                }
                if (!stillActive) return
            }
            is CompanionResult.Failure -> {
                if (polled.httpStatus == 401 || polled.httpStatus == 403 || polled.httpStatus == 404) {
                    applyAuthenticatedCompanionFailure(
                        failure = polled,
                        transform = { it.copy(isRunningWorkTask = false) }
                    )
                    return
                }
                transientErrors += 1
                if (transientErrors >= 3) {
                    applyAuthenticatedCompanionFailure(
                        failure = polled,
                        transform = { it.copy(isRunningWorkTask = false) }
                    )
                    return
                }
            }
        }
    }
    _uiState.update {
        it.copy(
            companion = it.companion.copy(
                isRunningWorkTask = false,
                statusMessage = "Work task $taskId is still active; tap Refresh Task or Cancel Task."
            )
        )
    }
}

fun ChatViewModel.refreshCompanionWorkTaskStatus() {
    val current = _uiState.value.companion
    val session = current.session ?: return
    val task = current.activeTask ?: return
    if (current.isPairing || current.isRevoking) return
    workTaskPollJob?.cancel()
    workTaskPollJob = null
    _uiState.update {
        it.copy(companion = it.companion.copy(isRunningWorkTask = true, errorMessage = null))
    }
    // Track the one-shot refresh as the work task poll job so revoke, Clear Work State, Cancel Task and
    // local session clear all cancel it. Untracked, a late response could resurrect a revoked/cleared
    // PC file preview or overwrite a CANCELLED task with a stale pre-cancel snapshot.
    val job = viewModelScope.launch {
        when (val result = companionClient.getWorkTaskStatus(session, task.taskId)) {
            is CompanionResult.Success -> {
                val updated = result.value.task
                _uiState.update {
                    it.copy(
                        companion = it.companion.copy(
                            isRunningWorkTask = false,
                            activeTask = updated,
                            statusMessage = "Work task ${updated.taskId}: ${updated.status} (${updated.progressPercent}%).",
                            errorMessage = updated.error
                        )
                    )
                }
            }
            is CompanionResult.Failure -> {
                applyAuthenticatedCompanionFailure(
                    failure = result,
                    transform = { it.copy(isRunningWorkTask = false) }
                )
            }
        }
    }
    workTaskPollJob = job
    job.invokeOnCompletion { if (workTaskPollJob === job) workTaskPollJob = null }
}

fun ChatViewModel.cancelCompanionWorkTask() {
    val current = _uiState.value.companion
    val session = current.session ?: return
    val task = current.activeTask ?: return
    if (current.isPairing || current.isRevoking || current.isCancellingWorkTask) return
    workTaskPollJob?.cancel()
    workTaskPollJob = null
    _uiState.update {
        it.copy(
            companion = it.companion.copy(
                isRunningWorkTask = false,
                isCancellingWorkTask = true,
                errorMessage = null
            )
        )
    }
    viewModelScope.launch {
        when (val result = companionClient.cancelWorkTask(session, task.taskId)) {
            is CompanionResult.Success -> {
                val cancelled = result.value.task
                _uiState.update {
                    it.copy(
                        companion = it.companion.copy(
                            isCancellingWorkTask = false,
                            activeTask = cancelled,
                            statusMessage = "Work task ${cancelled.taskId}: ${cancelled.status}.",
                            errorMessage = cancelled.error
                        )
                    )
                }
            }
            is CompanionResult.Failure -> {
                applyAuthenticatedCompanionFailure(
                    failure = result,
                    transform = { it.copy(isCancellingWorkTask = false) }
                )
            }
        }
    }
}

private fun ChatViewModel.applyAuthenticatedCompanionFailure(
    failure: CompanionResult.Failure,
    transform: (CompanionUiState) -> CompanionUiState
) {
    if (failure.httpStatus == 401) {
        cancelCompanionPollingJobs()
        companionSessionStore.clearSession()
        _uiState.update { state ->
            val cleared = transform(state.companion).copy(
                filePairingRejected = state.companion.isPaired,
                session = null,
                health = null,
                isPollingApproval = false,
                isRunningWorkTask = false,
                isCancellingWorkTask = false,
                activeApproval = null,
                activeApprovalTargetPath = "",
                pendingWorkOffsetBytes = null,
                activeTask = null,
                statusMessage = null,
                errorMessage = "Your PC stopped accepting file requests from this phone (${failure.code}). Use a new code from that PC to reconnect."
            )
            state.copy(
                companion = cleared,
                readiness = state.readiness.copy(workMode = computeWorkMode(cleared))
            )
        }
    } else if (failure.httpStatus == 404 && failure.code == "approval_not_found") {
        _uiState.update { state ->
            state.copy(
                companion = transform(state.companion).copy(
                    activeApproval = null,
                    statusMessage = null,
                    errorMessage = failure.userMessage
                )
            )
        }
    } else {
        _uiState.update { state ->
            state.copy(
                companion = transform(state.companion).copy(errorMessage = failure.userMessage)
            )
        }
    }
}

internal fun computeWorkMode(companion: CompanionUiState): VerificationState = when {
    !companion.isPaired -> VerificationState.UNAVAILABLE
    companion.health == null -> VerificationState.UNKNOWN
    companion.health.workEnabled -> VerificationState.PASS
    else -> VerificationState.FAIL
}

private fun normalizeCompanionConfig(baseUrl: String, deviceName: String): CompanionConfig =
    CompanionConfig(
        // "192.168.1.23" (Wi-Fi mode) becomes "http://192.168.1.23:18812"; see docs/WIFI_MODE_SPEC.md.
        baseUrl = CompanionUrlSafety.normalize(baseUrl).ifBlank { CompanionDefaults.defaultUrl() },
        deviceName = deviceName.trim().ifBlank { CompanionDefaults.DEFAULT_DEVICE_NAME }.take(64)
    )
