package com.hydrogen.ai.desktop

import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DesktopAlertTransitionsTest {
    private val fleetTask = DesktopTaskKey(AlertArea.FLEET, "field-notes")
    private val projectTask = DesktopTaskKey(AlertArea.PROJECT, "field-notes")
    private val DesktopAlertChanges.news get() = alerts.map { it.copy(title = "") }
    private val working = DesktopAlertRow(fleetTask, "running")
    private val question = DesktopAlertRow(fleetTask, "needs-attention", alertDigest("Which example?"))
    private val done = DesktopAlertRow(fleetTask, "done")
    private val pair = alertDigest("paired-device")

    @Test fun onlyTheMatchingRunningTaskIsEligibleAndOnlyItsCounterSurvives() {
        val item = FleetItem(fleetTask.id, "notes.txt", "running", 3, 7, "cat notes.txt")
        val project = DeskSummary(projectTask.id, "notes.txt", "private", "act", "working", 0)
        assertEquals(DesktopAlertRow(fleetTask, "running", turns = 3), fleetTask.runningRow(listOf(item), project))
        assertEquals(DesktopAlertRow(projectTask, "working"), projectTask.runningRow(listOf(item), project))
        for (status in listOf("queued", "stopped", "paused", "done", "needs-attention")) {
            assertEquals(null, fleetTask.runningRow(listOf(item.copy(status = status)), project))
        }
        assertEquals(null, fleetTask.runningRow(emptyList(), project))
        assertEquals(null, projectTask.runningRow(listOf(item), project.copy(pending = 1)))
        assertEquals(null, projectTask.runningRow(listOf(item), project.copy(state = "waiting")))
        assertEquals(null, projectTask.runningRow(listOf(item), project.copy(id = "another-task")))
    }

    @Test fun firstReadDoesNotAnnounceBacklogAndRepeatedReadsDoNotRepeatAlerts() {
        val transitions = DesktopAlertTransitions()
        assertTrue(transitions.update(listOf(question, DesktopAlertRow(projectTask, "finished"))).alerts.isEmpty())
        assertTrue(transitions.update(listOf(question)).alerts.isEmpty())
        val another = question.copy(questionMark = alertDigest("Use the short sample?"))
        assertEquals(listOf(DesktopAlert(fleetTask, AlertKind.QUESTION)), transitions.update(listOf(another)).news)
        assertTrue(transitions.update(listOf(another)).alerts.isEmpty())
        val complete = transitions.update(listOf(done))
        assertEquals(setOf(fleetTask), complete.clear)
        assertEquals(listOf(DesktopAlert(fleetTask, AlertKind.FINISHED)), complete.news)
        assertTrue(transitions.update(listOf(done)).alerts.isEmpty())
    }

    @Test fun removedOrAnsweredQuestionsLoseTheirNotificationWithoutRepostingOnTheSameSnapshot() {
        val transitions = DesktopAlertTransitions()
        transitions.update(emptyList())
        assertEquals(listOf(DesktopAlert(fleetTask, AlertKind.QUESTION)), transitions.update(listOf(question)).news)
        assertEquals(setOf(fleetTask), transitions.update(emptyList()).clear)
        assertTrue(transitions.update(listOf(question)).alerts.isEmpty())
        transitions.update(listOf(working))
        assertEquals(listOf(DesktopAlert(fleetTask, AlertKind.QUESTION)), transitions.update(listOf(question)).news)
        assertEquals(setOf(fleetTask), transitions.update(listOf(working)).clear)
    }

    @Test fun projectFinishAndFleetQuestionWithTheSameIdAreSeparateAndNoApprovalIsInferred() {
        val transitions = DesktopAlertTransitions()
        val project = DesktopAlertRow(projectTask, "working")
        transitions.update(listOf(working, project))
        assertTrue(transitions.update(listOf(working, project.copy(state = "waiting"))).alerts.isEmpty())
        assertEquals(listOf(DesktopAlert(fleetTask, AlertKind.QUESTION), DesktopAlert(projectTask, AlertKind.FINISHED)),
            transitions.update(listOf(question, project.copy(state = "finished"))).alerts)
        assertFalse(fleetTask.tag == projectTask.tag)
    }

    @Test fun anObservedSharedProjectWithPendingStepsNotifiesOnceAndClearsWhenResolved() {
        val project = DeskSummary(projectTask.id, "Private task title", "Private folder", "act", "working", 0)
        val waiting = project.copy(state = "waiting")
        val pending = waiting.copy(pending = 2)
        fun rows(summary: DeskSummary) = alertRows(emptyList(), listOf(summary))

        assertTrue(DesktopAlertTransitions().update(rows(pending)).alerts.isEmpty())
        val transitions = DesktopAlertTransitions()
        transitions.update(rows(project))
        assertTrue(transitions.update(rows(waiting)).alerts.isEmpty())
        assertTrue(transitions.update(rows(project.copy(pending = 2))).alerts.isEmpty())
        assertEquals(listOf(DesktopAlert(projectTask, AlertKind.REVIEW)), transitions.update(rows(pending)).news)
        assertTrue(transitions.update(rows(pending.copy(pending = 1))).alerts.isEmpty())
        assertEquals(setOf(projectTask), transitions.update(rows(waiting)).clear)
        assertEquals(listOf(DesktopAlert(projectTask, AlertKind.REVIEW)), transitions.update(rows(pending)).news)
        assertEquals(setOf(projectTask), transitions.update(emptyList()).clear)
        assertTrue(transitions.update(rows(pending)).alerts.isEmpty())
    }

    @Test fun alertsWaitWhileThePcIsInUseAndOnlyWhatStillMattersFollows() {
        val transitions = DesktopAlertTransitions()
        val project = DesktopAlertRow(projectTask, "working")
        val newcomer = question.copy(key = DesktopTaskKey(AlertArea.FLEET, "new-task"))
        transitions.update(listOf(working, project))
        repeat(2) {
            val held = transitions.update(listOf(question, project.copy(state = "finished"), newcomer), hold = true)
            assertEquals(DesktopAlertChanges(emptyList(), emptySet()), held)
        }
        // The question was answered at the PC, so only the finished task and the new question are still news.
        val after = transitions.update(listOf(working, project.copy(state = "finished"), newcomer))
        assertEquals(listOf(DesktopAlert(projectTask, AlertKind.FINISHED), DesktopAlert(newcomer.key, AlertKind.QUESTION)), after.news)
        assertTrue(transitions.update(listOf(working, project.copy(state = "finished"), newcomer)).alerts.isEmpty())
        // A notice that is already on the phone still goes away once it is settled at the PC.
        assertEquals(setOf(newcomer.key), transitions.update(listOf(working, newcomer.copy(state = "running", questionMark = null)), hold = true)
            .clear.intersect(setOf(newcomer.key)))
    }

    @Test fun theWatchHoldsBackOnThePcsWord() = runTest {
        val seen = mutableListOf<AlertKind>()
        watchDesktopAlerts(
            read = { emit -> emit(pair, listOf(working)); emit(pair, listOf(question), pcInUse = true); seen += AlertKind.PLAN; emit(pair, listOf(question)) },
            status = {}, changes = { _, change -> seen += change.alerts.map { it.kind } }
        )
        assertEquals("The question comes after the PC was left", listOf(AlertKind.PLAN, AlertKind.QUESTION), seen)
    }

    private fun lead(phase: String, revision: String = "plan-1") =
        Json.parseToJsonElement(LEAD_REPLY.replace("plan-review", phase).replace("plan-1", revision)).leadRun()
    private val run = DesktopTaskKey(AlertArea.LEAD, "run-1")

    @Test fun aLeadRunAlertsForEachNewPlanProblemsAndItsResult() {
        val transitions = DesktopAlertTransitions()
        fun see(phase: String, revision: String = "plan-1") =
            transitions.update(alertRows(emptyList(), emptyList(), lead(phase, revision)))
        fun alert(kind: AlertKind) = listOf(DesktopAlert(run, kind))

        assertTrue(transitions.update(emptyList()).alerts.isEmpty())
        assertTrue(see("planning").alerts.isEmpty())
        assertEquals(alert(AlertKind.PLAN), see("plan-review").news)
        assertTrue(see("plan-review").alerts.isEmpty())
        // The owner asked for changes and the new plan arrived between two reads.
        assertEquals(alert(AlertKind.PLAN), see("plan-review", "plan-2").news)
        assertEquals(setOf(run), see("running").clear)
        assertEquals(alert(AlertKind.ATTENTION), see("interrupted").news)
        assertEquals(setOf(run), see("running").clear)
        assertEquals(alert(AlertKind.RUN_READY), see("ready").news)
        assertTrue(see("ready").clear.isEmpty())
        // Once applied, the ready notice is out of date and nothing new is announced.
        assertEquals(DesktopAlertChanges(emptyList(), setOf(run)), see("applied"))
        assertEquals(alert(AlertKind.FAILED), see("failed").news)
        assertEquals(setOf(run), transitions.update(emptyList()).clear)
        assertTrue(DesktopAlertTransitions().update(alertRows(emptyList(), emptyList(), lead("plan-review"))).alerts.isEmpty())
    }

    @Test fun aTaskAskingForAStrongerModelAlertsOnce() {
        val transitions = DesktopAlertTransitions()
        fun see(change: (String) -> String) = transitions.update(alertRows(emptyList(), emptyList(),
            Json.parseToJsonElement(change(LEAD_PICKS_REPLY.replace("plan-review", "running"))).leadRun()))
        val asking = { reply: String -> reply.replaceFirst("\"state\":\"waiting\"", "\"state\":\"asking\",\"raise\":1") }
        see { it }
        assertEquals(listOf(DesktopAlert(run, AlertKind.ATTENTION)), see(asking).news)
        assertTrue(see(asking).alerts.isEmpty())
        assertEquals(setOf(run), see { it }.clear)
    }

    @Test fun aCappedTaskAlertsOncePerCap() {
        val transitions = DesktopAlertTransitions()
        fun see(phase: String, vararg caps: Pair<Int, Int>) = transitions.update(alertRows(emptyList(), emptyList(),
            Json.parseToJsonElement(caps.fold(LEAD_PICKS_REPLY.replace("plan-review", phase)) { reply, (spent, cap) ->
                reply.replaceFirst("\"state\":\"waiting\"", "\"state\":\"capped\",\"capped\":{\"spentMicros\":$spent,\"capMicros\":$cap}")
            }).leadRun()))
        val alert = listOf(DesktopAlert(run, AlertKind.ATTENTION))
        see("running")
        assertEquals(alert, see("running", 90 to 100).news)
        assertTrue(see("running", 90 to 100).alerts.isEmpty())
        assertTrue(see("running", 95 to 100).alerts.isEmpty())
        assertEquals(alert, see("running", 190 to 200).news)
        assertEquals(alert, see("running", 190 to 200, 90 to 100).news)
        // One of two waiting tasks was decided, so nothing new waits.
        assertTrue(see("running", 190 to 200).alerts.isEmpty())
        assertEquals(alert, see("interrupted", 190 to 200).news)
        assertTrue(see("running", 190 to 200).alerts.isEmpty())
        assertEquals(setOf(run), see("running").clear)
    }

    @Test fun aLeadsWorkersStayQuietButOtherFleetApprovalsAlert() {
        val worker = FleetItem("worker", "Part one", "needs-attention", 1, 5, "", plan = FleetPlanRef("run-1", 1, 2))
        assertEquals(listOf(run), alertRows(listOf(worker), emptyList(), lead("running")).map { it.key })
        assertEquals(1, alertRows(listOf(worker), emptyList()).size)

        val transitions = DesktopAlertTransitions()
        val approval = FleetItem(fleetTask.id, "Private title", "needs-attention", 1, 5, "")
        transitions.update(alertRows(listOf(approval.copy(status = "running")), emptyList()))
        assertEquals(listOf(DesktopAlert(fleetTask, AlertKind.ATTENTION)), transitions.update(alertRows(listOf(approval), emptyList())).news)
        assertTrue(transitions.update(alertRows(listOf(approval), emptyList())).alerts.isEmpty())
        assertEquals(setOf(fleetTask), transitions.update(alertRows(listOf(approval.copy(status = "running")), emptyList())).clear)
    }

    @Test fun snapshotsKeepTheNameAndOpaqueMarksButNoFolderOrQuestion() {
        val sensitive = "Private field notes for tomorrow"
        val fleet = FleetItem(fleetTask.id, "Field trip", "needs-attention", 1, 5, sensitive, question = sensitive)
        val project = DeskSummary(projectTask.id, "Notes", sensitive, "plan", "working", 0)
        val rows = alertRows(listOf(fleet), listOf(project))
        assertFalse(rows.toString().contains(sensitive))
        assertEquals(listOf("Field trip", "Notes"), rows.map { it.title })
        assertEquals(alertDigest(sensitive), rows.first().questionMark)
        assertTrue(alertRows(listOf(fleet.copy(status = "done")), emptyList()).single().questionMark == null)
    }

    @Test fun reconnectUsesSameBaselineAndAccountWithoutDuplicateQuestions() = runTest {
        var opens = 0
        val stages = mutableListOf<DesktopAlertStatus>()
        val seen = mutableListOf<DesktopAlert>()
        val result = watchDesktopAlerts(
            read = { emit ->
                when (++opens) {
                    1 -> { emit(pair, listOf(working)); emit(pair, listOf(question)); throw IOException() }
                    else -> { emit(pair, listOf(question)); emit(pair, listOf(done)) }
                }
            },
            status = stages::add,
            changes = { _, change -> seen.addAll(change.alerts) },
            budgetMs = 2000, retries = listOf(5)
        )
        assertEquals(DesktopAlertStatus.ENDED, result)
        assertEquals(2, opens)
        assertTrue(DesktopAlertStatus.RECONNECTING in stages)
        assertEquals(listOf(AlertKind.QUESTION, AlertKind.FINISHED), seen.map { it.kind })
    }

    @Test fun aProjectReviewResolvedWhileOfflineClearsOnceOnTheFreshSnapshot() = runTest {
        val project = DeskSummary(projectTask.id, "Fixture task", "Fixture folder", "act", "working", 0)
        val pending = project.copy(state = "waiting", pending = 1)
        val resolved = pending.copy(pending = 0)
        fun rows(summary: DeskSummary) = alertRows(emptyList(), listOf(summary))
        var opens = 0
        val changes = mutableListOf<DesktopAlertChanges>()
        val changesAtReconnect = mutableListOf<Int>()
        val result = watchDesktopAlerts(
            read = { emit ->
                when (++opens) {
                    1 -> {
                        emit(pair, rows(project))
                        emit(pair, rows(pending))
                        throw IOException("Fixture disconnected")
                    }
                    2 -> {
                        // The PC resolved the review while offline; its task still appears in the roster.
                        emit(pair, rows(resolved))
                        emit(pair, rows(resolved))
                    }
                    else -> error("Unexpected retry")
                }
            },
            status = { if (it == DesktopAlertStatus.RECONNECTING) changesAtReconnect += changes.size },
            changes = { source, change ->
                assertEquals(pair, source)
                changes += change
            },
            budgetMs = 2000,
            retries = listOf(5)
        )
        assertEquals(DesktopAlertStatus.ENDED, result)
        assertEquals(2, opens)
        assertEquals(listOf(2), changesAtReconnect)
        assertEquals(
            listOf(
                DesktopAlertChanges(emptyList(), emptySet()),
                DesktopAlertChanges(listOf(DesktopAlert(projectTask, AlertKind.REVIEW, "Fixture task")), emptySet()),
                DesktopAlertChanges(emptyList(), setOf(projectTask)),
                DesktopAlertChanges(emptyList(), emptySet())
            ),
            changes
        )
    }

    @Test fun followingARemoveOrPermissionChangeNeverRetriesOrPublishesAcrossPairings() = runTest {
        var opens = 0
        var changes = 0
        val result = watchDesktopAlerts(
            read = { emit -> opens++; emit(pair, listOf(working)); emit(alertDigest("new pairing"), listOf(question)) },
            status = {},
            changes = { _, _ -> changes++ }
        )
        assertEquals(DesktopAlertStatus.PAIR_CHANGED, result)
        assertEquals(1, opens)
        assertEquals(1, changes)
        val permission = watchDesktopAlerts(
            read = { throw StopDesktopAlerts(DesktopAlertStatus.NO_PERMISSION) },
            status = { error("No connection was made") },
            changes = { _, _ -> error("No changes after revocation") }
        )
        assertEquals(DesktopAlertStatus.NO_PERMISSION, permission)
    }

    @Test fun offlineRetryHasABudgetAndTimeoutCancelsTheSession() = runTest {
        var count = 0
        assertEquals(DesktopAlertStatus.OFFLINE, watchDesktopAlerts(
            read = { count++; throw IOException() }, status = {}, changes = { _, _ -> },
            budgetMs = 100L, retries = listOf(5, 10, 20)
        ))
        assertEquals(4, count)

        var closed = false
        val result = watchDesktopAlerts(
            read = {
                try { delay(900); error("No second read after the budget") }
                finally { closed = true }
            },
            status = {},
            changes = { _, _ -> error("No snapshot") },
            budgetMs = 20L
        )
        assertEquals(DesktopAlertStatus.ENDED, result)
        assertTrue(closed)
    }

    @Test fun stopCancelsReadAndDoesNotScheduleReconnect() = runTest {
        var closed = false
        var connects = 0
        val watch = async {
            watchDesktopAlerts(
                read = { connects++; try { awaitCancellation() } finally { closed = true } },
                status = { error("No status before a snapshot") }, changes = { _, _ -> error("No snapshot") }
            )
        }
        runCurrent()
        watch.cancelAndJoin()
        assertEquals(1, connects)
        assertTrue(closed)
    }
}
