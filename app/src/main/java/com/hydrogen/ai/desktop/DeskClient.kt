package com.hydrogen.ai.desktop

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.Base64
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** Protocol v1 uses the same text limit for a new plan and a follow-up. */
internal const val DESK_PROMPT_LIMIT = 64_000
internal const val FLEET_ASK_CHANGED = "This request changed or was already answered. Check the task again."
internal const val FLEET_ASK_OLD = "Answer on your PC, or update Pagoda Desktop to answer from your phone."
internal const val FLEET_ASK_UNCONFIRMED = "Your answer couldn’t be confirmed. Check the task on your PC."
internal const val UPDATE_FLEET_SPEND = "Update Pagoda Desktop to set a spending cap from your phone, or leave the cap empty."

/** The PC said no. [reason] is the phone's own wording; [code] is the PC's error code; [said] is the PC's sentence, for screens that show it. */
internal class DeskRefusal(val reason: String, val code: String = "", val said: String = "") : IOException(reason)

private fun JsonObject.result(expected: Long): JsonElement {
    require(string("type") == "reply" && number("re") == expected)
    if (!flag("ok")) {
        val error = getValue("error").jsonObject
        val code = error.string("code")
        val said = (error["message"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty().pcSentence()
        throw DeskRefusal(code = code, said = said, reason = when (code) {
            "not-found" -> "That task is no longer available. Refresh the list."
            "fleet-disabled" -> "Open Phone on your PC and turn on fleet access, then refresh."
            "denied" -> "The PC refused this request. Check the folder or review the latest step."
            "busy" -> "Your PC is still on the current step. Wait for it to finish."
            "rate-limited" -> "Too many requests. Wait a minute before trying again."
            "unsupported" -> "Update Pagoda on both devices before continuing."
            else -> "Your PC couldn't finish this request. Check the task there."
        })
    }
    return getValue("result")
}

/** A decision is bound to the preview the user actually opened. Never reuse it after a change. */
internal data class DeskReview(val task: String, val step: DeskStep) {
    fun decision(current: DeskTask, approve: Boolean, confirmRisk: Boolean, note: String): JsonObject {
        require(current.summary.id == task && step.pending && current.steps.singleOrNull { it.id == step.id } == step)
        require(note.length <= 2000 && (!approve || step.reviewable))
        require(!approve || step.risks.isEmpty() || confirmRisk)
        return buildJsonObject {
            put("task", task.checkedId())
            put("step", step.id.checkedId())
            put("approve", approve)
            if (!approve && note.isNotBlank()) put("note", note)
            if (approve && step.risks.isNotEmpty()) put("confirmRisk", true)
        }
    }
}

/**
 * Single session, single reader, at most one outstanding request. The socket belongs to run().
 * Its cancellation handler closes the socket to interrupt a blocked read, connect or write.
 * A disconnect never replays a request, even if its reply may have been lost.
 */
internal class DeskClient(
    private val timeoutMs: Long = 15_000,
    /** A picture has to be uploaded within this too. Giving up early could leave a paid run the phone knows nothing about. */
    private val pictureMs: Long = 60_000,
    private val pingMs: Long = 30_000
) : AutoCloseable, SyncPc {
    private val socket = Socket(Proxy.NO_PROXY)
    @Volatile private var wire: DeskWire? = null
    private val gate = Mutex()
    private val pending = AtomicReference<CompletableDeferred<JsonObject>?>(null)
    private var nextId = 2L
    private var pageSupported = false
    var fileReads: DeskFileReads? = null
        private set

    private fun disconnected() = DeskFailure("Disconnected. Check the task on your PC before sending again.", network = true)

    private fun closeSocket() {
        try { socket.close() } catch (_: IOException) { }
    }

    override fun close() {
        closeSocket()
        pending.getAndSet(null)?.completeExceptionally(disconnected())
    }

    private suspend fun <T> io(work: () -> T): T = withContext(Dispatchers.IO) {
        suspendCancellableCoroutine { continuation ->
            // Preserve coroutine cancellation instead of racing it with a synthetic disconnect.
            continuation.invokeOnCancellation { closeSocket() }
            if (continuation.isActive) continuation.resumeWith(runCatching(work))
        }
    }

    suspend fun run(
        target: DeskTarget,
        identity: DeskIdentity,
        offer: DeskOffer?,
        onEvent: (JsonObject) -> Unit,
        onReady: suspend (DeskInfo) -> Unit
    ) {
        try {
            val info = withTimeoutOrNull(minOf(timeoutMs, 10_000)) {
                io {
                    offer?.checkEndpoint(target, System.currentTimeMillis())
                    socket.tcpNoDelay = true
                    socket.connect(InetSocketAddress(target.address.address(), target.port), 6000)
                    socket.soTimeout = 10_000
                    val frames = DeskFrames(socket.getInputStream().buffered(), socket.getOutputStream())
                    val connected = DeskWire.authenticate(frames, target, identity, offer)
                    wire = connected
                    connected.send(buildJsonObject {
                        put("type", "hello")
                        put("id", 1)
                        put("protocol", 1)
                        put("app", "Pagoda Android ${com.hydrogen.ai.BuildConfig.VERSION_NAME}")
                    })
                    val details = connected.receive().result(1).jsonObject.info(identity.id)
                    socket.soTimeout = 90_000
                    details
                }
            } ?: throw DeskFailure("Your PC didn't answer. Check your network and phone access on the PC.", network = true)
            pageSupported = info.fleetReadPage
            if (info.fileReview) fileReads = DeskFileReads { type, fields -> request(type, fields = fields) }
            val connected = checkNotNull(wire)
            coroutineScope {
                launch {
                    while (isActive) {
                        val message = io { connected.receive() }
                        when (message.string("type")) {
                            "event" -> onEvent(message)
                            "reply" -> require(pending.get()?.complete(message) == true)
                            else -> throw DeskFailure("Update Pagoda on both devices so they can connect.")
                        }
                    }
                }
                launch {
                    while (isActive) {
                        delay(pingMs)
                        request("ping")
                    }
                }
                onReady(info)
            }
        } finally {
            fileReads = null
            close()
            wire?.close()
            wire = null
        }
    }

    private suspend fun request(type: String, allowMs: Long = timeoutMs, fields: JsonObjectBuilder.() -> Unit = {}): JsonElement =
        gate.withLock {
            val id = nextId++
            val body = buildJsonObject {
                put("id", id)
                put("type", type)
                fields()
            }
            val reply = CompletableDeferred<JsonObject>()
            check(pending.compareAndSet(null, reply))
            try {
                // A close may race registration or a queued request. Never send on a stale session.
                val connected = wire?.takeUnless { socket.isClosed } ?: throw disconnected()
                val response = withTimeoutOrNull(allowMs) {
                    io { connected.send(body) }
                    reply.await()
                } ?: throw DeskFailure("Your PC took too long to answer. Reconnect and check the task there.", network = true)
                response.result(id)
            } catch (rejected: DeskRefusal) {
                throw rejected
            } catch (error: Exception) {
                close()
                throw error
            } finally {
                pending.compareAndSet(reply, null)
            }
        }

    /** True while someone uses the PC. A PC that can't tell, or an older one, says nothing, which counts as no. */
    suspend fun inUse() = (request("ping") as? JsonObject)?.get("inUse") == JsonPrimitive(true)

    suspend fun fleet() = request("fleet.list").fleetItems()

    suspend fun newFleetTask(goal: String, model: String, provider: String, spendCapUsd: Double? = null): String {
        require(goal.isNotBlank() && goal.length <= FLEET_GOAL_LIMIT && model.isNotBlank() && model.length <= 256)
        require(provider in fleetProviders)
        require(spendCapUsd == null || spendCapUsd in FleetSpendCap.MIN_USD..FleetSpendCap.MAX_USD)
        // Older desktops ignore extra fields on fleet.start. Never retry a capped start without its limit.
        val verb = if (spendCapUsd == null) "fleet.start" else "fleet.startCappedText"
        val receipt = try {
            request(verb) {
                put("goal", goal.trim())
                put("model", model.trim())
                put("provider", provider)
                if (spendCapUsd != null) put("spendCapUsd", spendCapUsd)
            }
        } catch (refusal: DeskRefusal) {
            if (spendCapUsd != null && refusal.code == "unsupported") throw DeskRefusal(UPDATE_FLEET_SPEND, refusal.code)
            throw refusal
        }
        return receipt.jsonObject.string("id").checkedId()
    }

    /** Older desktops can ignore unknown fields. Never send this on an unadvertised connection. */
    suspend fun newPageFleetTask(page: String, goal: String, model: String, provider: String): String {
        require(pageSupported && fleetPageAddress(page) == page)
        require(goal.isNotBlank() && goal.length <= FLEET_GOAL_LIMIT && fleetPageModel(model) && fleetPageProvider(provider))
        val receipt = try {
            request("fleet.start") {
                put("goal", goal.trim())
                put("model", model.trim())
                put("provider", provider)
                put("readPage", page)
            }
        } catch (refusal: DeskRefusal) {
            throw when (refusal.code) {
                "denied" -> DeskRefusal("Check that web pages are turned on in Settings on your PC.", refusal.code)
                "bad-request" -> DeskRefusal("Check the public page address and choose a built-in provider.", refusal.code)
                "unsupported" -> DeskRefusal("Update Pagoda Desktop to request a page from your phone.", refusal.code)
                else -> refusal
            }
        }
        val view = runCatching { JsonArray(listOf(receipt)).fleetItems().single() }.getOrNull()
        if (view == null || view.status != "needs-attention" || view.answerable || view.turns != 0L) {
            throw DeskRefusal("The page request wasn’t confirmed. Check Fleet on your PC before trying again.", "unconfirmed")
        }
        return view.id
    }

    /** Separate from fleet.start: a refused folder must never become a text task. */
    suspend fun newSharedFleetTask(folder: DeskFolder, goal: String, model: String, provider: String, spendCapUsd: Double? = null) {
        require(folder.fleet && goal.isNotBlank() && goal.length <= FLEET_GOAL_LIMIT)
        require(provider in fleetProviders && model.isNotBlank() && model.length <= 256)
        require(spendCapUsd == null || spendCapUsd in FleetSpendCap.MIN_USD..FleetSpendCap.MAX_USD)
        val receipt = try {
            request("fleet.startShared") {
                put("folder", folder.id.checkedId())
                put("folderName", folder.name)
                put("goal", goal.trim())
                put("model", model.trim())
                put("provider", provider)
                if (spendCapUsd != null) put("spendCapUsd", spendCapUsd)
            }
        } catch (refusal: DeskRefusal) {
            throw when {
                // Pagoda Desktop before the spending cap refuses the unknown field.
                spendCapUsd != null && refusal.code == "bad-request" -> DeskRefusal(
                    UPDATE_FLEET_SPEND, refusal.code)
                else -> when (refusal.code) {
                    "denied", "not-found" -> DeskRefusal(
                        "Check the folder on your PC. Remove it from sharing and share it again if needed.", refusal.code)
                    "unsupported" -> DeskRefusal(
                        "Start on your PC, or update Pagoda Desktop to start in a shared folder.", refusal.code)
                    else -> refusal
                }
            }
        }
        // The v1 receipt is a task view, not just a successful transport response.
        if (runCatching { JsonArray(listOf(receipt)).fleetItems().single() }.isFailure) {
            throw DeskRefusal("Your PC didn’t confirm the start. Check Fleet before starting another task.", "unconfirmed")
        }
    }

    suspend fun controlFleet(item: FleetItem, action: String) {
        require(action in item.actions)
        request("fleet.control") {
            put("task", item.id.checkedId())
            put("action", action)
        }
    }

    /** Adds guidance the task reads on its next turn. Needs Pagoda Desktop with `fleet.steer`. */
    suspend fun steerFleet(item: FleetItem, text: String) {
        val note = text.trim()
        require(item.steerable && note.isNotEmpty() && note.length <= FLEET_GUIDANCE_LIMIT)
        try {
            request("fleet.steer") {
                put("task", item.id.checkedId())
                put("text", note)
            }
        } catch (refused: DeskRefusal) {
            throw when (refused.code) {
                "denied" -> DeskRefusal("Your PC can't take guidance for this task right now. It may have ended, be waiting for your answer, or still have unread notes.", refused.code)
                "unsupported" -> DeskRefusal("Update Pagoda Desktop on your PC to send guidance from your phone.", refused.code)
                else -> refused
            }
        }
    }

    /** The settings change that waits on the PC, or null. Only for a PC that lets this phone answer. */
    suspend fun settingsProposal() = request("settings.proposal.get").settingsProposal()

    /** One answer to exactly the change that was on screen. It can never start or edit a change. */
    suspend fun decideSettings(proposal: DeskSettingsProposal, approve: Boolean, confirmRisk: Boolean) {
        require(!approve || !proposal.forPc && (!proposal.risky || confirmRisk))
        try {
            val receipt = request("settings.proposal.decide") {
                put("proposal", proposal.id)
                put("approve", approve)
                if (approve && proposal.risky) put("confirmRisk", true)
            }
            if (receipt !is JsonObject || receipt.isNotEmpty()) throw DeskRefusal(SETTINGS_UNCONFIRMED)
        } catch (refused: DeskRefusal) {
            throw when (refused.code) {
                "denied", "not-found" -> DeskRefusal(SETTINGS_GONE, refused.code)
                "failed" -> DeskRefusal(SETTINGS_UNCONFIRMED, refused.code)
                else -> refused
            }
        }
    }

    /** The pull request work in folders this phone may use for Fleet. */
    suspend fun pulls() = request("fleet.pulls.get").pulls()

    /** What waits for the owner. The PC reads it from Git and GitHub first, which can take a while. */
    suspend fun reviewPull(work: DeskPullWork) = pullRequest("fleet.pulls.review", PULL_GONE) { put("work", work.id) }.pullReview(work)

    /** Allows exactly what was on screen. The PC compares it once more and refuses any difference. */
    suspend fun allowPull(review: DeskPullReview) {
        val receipt = pullRequest("fleet.pulls.allow", PULL_CHANGED) {
            put("work", review.work)
            put("review", checkNotNull(review.review))
        }
        if (receipt !is JsonObject || receipt.isNotEmpty()) throw DeskRefusal(PULL_UNCONFIRMED)
    }

    private suspend fun pullRequest(type: String, denied: String, fields: JsonObjectBuilder.() -> Unit): JsonElement = try {
        request(type, maxOf(timeoutMs, 60_000), fields)
    } catch (refused: DeskRefusal) {
        throw when (refused.code) {
            "denied", "not-found" -> DeskRefusal(denied, refused.code)
            "failed" -> if (type == "fleet.pulls.allow") DeskRefusal(PULL_UNCONFIRMED, refused.code) else refused
            else -> refused
        }
    }

    /** Answers one request of a running agent. The answer is bound to the preview that was on screen. */
    suspend fun decideFleet(ask: FleetAsk, approve: Boolean, confirmRisk: Boolean) {
        val answer = ask.answer(approve, confirmRisk)
        try {
            val receipt = request("fleet.decide") { answer.forEach { (key, value) -> put(key, value) } }
            if (receipt !is JsonObject || receipt.isNotEmpty()) throw DeskRefusal(FLEET_ASK_UNCONFIRMED)
        } catch (refused: DeskRefusal) {
            throw when (refused.code) {
                "denied", "not-found" -> DeskRefusal(FLEET_ASK_CHANGED, refused.code)
                "unsupported" -> DeskRefusal(FLEET_ASK_OLD, refused.code)
                else -> refused
            }
        }
    }

    /** Answers the question the task waits on. Needs Pagoda Desktop with `fleet.answer`. */
    suspend fun answerFleet(item: FleetItem, text: String) {
        val answer = text.trim()
        val prompt = requireNotNull(item.prompt)
        require(answer.isNotEmpty() && answer.length <= FLEET_ANSWER_LIMIT)
        try {
            val receipt = request("fleet.answer") {
                put("task", prompt.task.checkedId())
                put("questionRevision", prompt.revision)
                put("text", answer)
            }
            if (receipt !is JsonObject || receipt.isNotEmpty()) {
                throw DeskRefusal("Your answer couldn’t be confirmed. Check the task on your PC before sending again.")
            }
        } catch (refused: DeskRefusal) {
            throw when (refused.code) {
                "denied" -> DeskRefusal("The PC didn’t accept this answer. Refresh the task or answer on your PC.", refused.code)
                "unsupported" -> DeskRefusal("Answer on your PC, or update Pagoda Desktop to answer from your phone.", refused.code)
                else -> refused
            }
        }
    }

    /** The Fleet lead's current run, or null when there is none this phone may see. */
    suspend fun leadRun(picks: Boolean, programs: Boolean = false) = request("fleet.lead.get") {
        if (picks) put("picks", true)
        if (picks && programs) put("programReview", true)
    }.leadRun(programs && picks)

    /** The shared projects a goal can start in. Only for a PC that says it takes one. */
    suspend fun goalOffer() = request("fleet.lead.projects").goalOffer()

    /** Sends one goal, once. Returns the id of the new run, whose plan still waits for an approval. */
    suspend fun newGoal(start: DeskGoalStart): String {
        val use = requireNotNull(start.project.use)
        require(start.goal.isNotBlank() && start.goal.length <= GOAL_DRAFT_LIMIT)
        val receipt = request("fleet.lead.start", if (start.picture == null) timeoutMs else pictureMs) {
            put("folder", start.project.folder.id.checkedId())
            put("folderName", start.project.folder.name)
            put("goal", start.goal)
            put("choice", use.choice)
            put("capUsd", start.capUsd)
            start.clear?.let { put("clear", it) }
            start.picture?.let { put("picture", Base64.getEncoder().encodeToString(it.jpeg)) }
        }
        return runCatching { receipt.jsonObject.string("run").checkedId() }.getOrNull()
            ?: throw DeskRefusal(LEAD_UNCONFIRMED, "unconfirmed")
    }

    /** Names the run, and for a decision the plan, that was on screen. The PC refuses anything else. */
    suspend fun actOnLead(run: DeskLeadRun, action: DeskLeadAction, note: String = "") {
        require(action in run.actions && note.length <= LEAD_NOTE_LIMIT && (note.isBlank() || action == DeskLeadAction.Decline))
        leadRequest(run) {
            put("action", action.wire)
            if (action.decides) put("revision", checkNotNull(run.revision))
            if (action.decides && run.programs) put("programReview", true)
            // Says this approval was given with every task’s model on screen.
            if (action == DeskLeadAction.Approve && run.models.isNotEmpty()) put("picks", true)
            if (note.isNotBlank()) put("note", note.trim())
        }
    }

    /** Chooses one listed model for a task. Null leaves a task that waits for the owner out of the run. */
    suspend fun assignLeadModel(run: DeskLeadRun, task: DeskLeadTask, model: Int?) {
        require(if (model == null) run.canLeaveOut(task) else run.canAssign(task) && model in run.models.indices)
        leadRequest(run) {
            put("action", "assign")
            run.revision?.let { put("revision", it) }
            put("task", task.number)
            put("model", model)
        }
    }

    /** Guides one task, or all unfinished work without one. Workers read it before their next step. */
    suspend fun guideLead(run: DeskLeadRun, task: DeskLeadTask?, note: String) {
        require(run.guidable.isNotEmpty() && (task == null || task in run.guidable) && note.isNotBlank() && note.length <= LEAD_NOTE_LIMIT)
        leadRequest(run) {
            put("action", "steer")
            if (task != null) put("task", task.number)
            put("note", note.trim())
        }
    }

    /** Goes on with the unfinished tasks. The PC refuses when that could bill a cut-off request twice. */
    suspend fun retryLead(run: DeskLeadRun, note: String) {
        require(run.canRetry && note.length <= LEAD_NOTE_LIMIT)
        leadRequest(run, LEAD_RETRY_DENIED) {
            put("action", "retry")
            if (note.isNotBlank()) put("note", note.trim())
        }
    }

    /** Has workers redo the files that the owner's branch changed too. The branch itself stays as it is. */
    suspend fun updateLead(run: DeskLeadRun) {
        require(run.canReview && run.clash.isNotEmpty())
        leadRequest(run) { put("action", "update") }
    }

    /** Names the amounts that were on screen. The PC refuses if continuing would now need more. */
    suspend fun raiseLeadCap(run: DeskLeadRun, task: DeskLeadTask, raise: DeskLeadRaise) {
        require(run.raiseFor(task) == raise)
        leadRequest(run) {
            put("action", "raise")
            put("task", task.number)
            put("addMicros", raise.addMicros)
            raise.runCapMicros?.let { put("runCapMicros", it) }
        }
    }

    /** The finished work with every change, or null when it is already in the owner's branch. */
    suspend fun reviewLead(run: DeskLeadRun): DeskLeadReview? {
        require(run.canReview)
        try {
            return request("fleet.lead.review") { put("run", run.id) }.leadReview(run.id)
        } catch (refused: DeskRefusal) {
            throw when (refused.code) {
                "denied" -> DeskRefusal(LEAD_REVIEW_OFF, refused.code)
                "not-found" -> DeskRefusal(LEAD_GONE, refused.code)
                else -> refused
            }
        }
    }

    /** Applies exactly the result that was on screen. The PC takes this once, and only while the owner allows it. */
    suspend fun applyLead(run: DeskLeadRun, review: DeskLeadReview) {
        require(run.canReview && review.run == run.id)
        leadRequest(run, LEAD_REVIEW_OLD) {
            put("action", "apply")
            put("review", checkNotNull(review.review))
        }
    }

    suspend fun sendBackLead(run: DeskLeadRun, task: DeskLeadTask, note: String, output: Boolean) {
        require(run.canReview && task in run.changeable && note.isNotBlank() && note.length <= LEAD_NOTE_LIMIT)
        leadRequest(run) {
            put("action", "send-back")
            put("task", task.number)
            put("note", note.trim())
            if (output) put("output", true)
        }
    }

    /** The PC gives the comment to the task that last changed the file. */
    suspend fun commentLead(run: DeskLeadRun, file: String, line: Int?, note: String) {
        require(run.canReview && note.isNotBlank() && note.length <= LEAD_NOTE_LIMIT)
        leadRequest(run) {
            put("action", "send-back")
            put("file", file)
            if (line != null) put("line", line)
            put("note", note.trim())
        }
    }

    private suspend fun leadRequest(run: DeskLeadRun, denied: String = LEAD_DENIED, fields: JsonObjectBuilder.() -> Unit) {
        try {
            val receipt = request("fleet.lead.act") {
                put("run", run.id)
                fields()
            }
            if (receipt !is JsonObject || receipt.isNotEmpty()) throw DeskRefusal(LEAD_UNCONFIRMED, "unconfirmed")
        } catch (refused: DeskRefusal) {
            throw when (refused.code) {
                "denied" -> DeskRefusal(denied, refused.code)
                "not-found" -> DeskRefusal(LEAD_GONE, refused.code)
                "failed" -> DeskRefusal(LEAD_UNCONFIRMED, refused.code)
                else -> refused
            }
        }
    }

    /** The chats the owner chose. The PC then sends an event whenever one changes. */
    override suspend fun follow() = request("chats.follow").jsonObject.getValue("chats").syncedChats()

    override suspend fun read(chat: String) = request("chats.get") { put("chat", chat.checkedId()) }.syncedView(chat)

    /** Sends the whole conversation, built on the [base] version. Without one it offers a new chat. */
    override suspend fun save(chat: String, base: String?, title: String, messages: JsonArray) = request("chats.put") {
        put("chat", chat.checkedId())
        if (base != null) put("base", base)
        put("title", title)
        put("messages", messages)
    }.syncReceipt()

    /** The models in LM Studio and Ollama. The PC asks both programs each time. */
    suspend fun pcModels() = request("models.list").pcModels()

    /** Returns once the PC took the chat. The words then arrive as events named [run]. Closing this client stops the model. */
    suspend fun startPcModel(run: String, server: com.hydrogen.ai.model.PcServer, model: String, system: String, messages: JsonArray) {
        require(model.isNotBlank() && model.length <= PC_MODEL_NAME_LIMIT)
        request("models.chat") {
            put("run", run.checkedId())
            put("server", server.id)
            put("model", model)
            if (system.isNotBlank()) put("system", system)
            put("messages", messages)
        }
    }

    suspend fun folders() = request("folders.list").folders()
    suspend fun tasks() = request("tasks.list").summaries()
    suspend fun start(folder: String, prompt: String): String {
        require(prompt.isNotBlank() && prompt.length <= DESK_PROMPT_LIMIT)
        return request("task.start") {
            put("folder", folder.checkedId())
            put("prompt", prompt)
        }.jsonObject.getValue("task").jsonObject.summary().id
    }

    suspend fun get(task: String) = request("task.get") { put("task", task.checkedId()) }
        .jsonObject.snapshot(task)

    suspend fun unsubscribe(task: String) {
        request("task.unsubscribe") { put("task", task.checkedId()) }
    }

    suspend fun send(task: String, text: String) {
        require(text.isNotBlank() && text.length <= DESK_PROMPT_LIMIT)
        request("task.send") { put("task", task.checkedId()); put("text", text) }
    }

    suspend fun act(current: DeskTask) {
        require(current.canAct)
        request("task.act") {
            put("task", current.summary.id.checkedId())
            current.planRevision?.let { put("planRevision", it.checkedId()) }
        }
    }

    suspend fun decide(review: DeskReview, current: DeskTask, approve: Boolean, confirmRisk: Boolean, note: String) {
        val decision = review.decision(current, approve, confirmRisk, note)
        request("step.decide") { decision.forEach { (key, value) -> put(key, value) } }
    }

    suspend fun stop(task: String) {
        request("task.stop") { put("task", task.checkedId()) }
    }
}
