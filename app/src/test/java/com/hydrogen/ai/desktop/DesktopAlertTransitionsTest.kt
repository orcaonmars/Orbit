package com.hydrogen.ai.desktop

import java.io.IOException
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
    private val working = DesktopAlertRow(fleetTask, "running")
    private val question = DesktopAlertRow(fleetTask, "needs-attention", alertDigest("Which example?"))
    private val done = DesktopAlertRow(fleetTask, "done")
    private val pair = alertDigest("paired-device")

    @Test fun firstReadDoesNotAnnounceBacklogAndRepeatedReadsDoNotRepeatAlerts() {
        val transitions = DesktopAlertTransitions()
        assertTrue(transitions.update(listOf(question, DesktopAlertRow(projectTask, "finished"))).alerts.isEmpty())
        assertTrue(transitions.update(listOf(question)).alerts.isEmpty())
        val another = question.copy(questionMark = alertDigest("Use the short sample?"))
        assertEquals(listOf(DesktopAlert(fleetTask, AlertKind.QUESTION)), transitions.update(listOf(another)).alerts)
        assertTrue(transitions.update(listOf(another)).alerts.isEmpty())
        val complete = transitions.update(listOf(done))
        assertEquals(setOf(fleetTask), complete.clear)
        assertEquals(listOf(DesktopAlert(fleetTask, AlertKind.FINISHED)), complete.alerts)
        assertTrue(transitions.update(listOf(done)).alerts.isEmpty())
    }

    @Test fun removedOrAnsweredQuestionsLoseTheirNotificationWithoutRepostingOnTheSameSnapshot() {
        val transitions = DesktopAlertTransitions()
        transitions.update(emptyList())
        assertEquals(listOf(DesktopAlert(fleetTask, AlertKind.QUESTION)), transitions.update(listOf(question)).alerts)
        assertEquals(setOf(fleetTask), transitions.update(emptyList()).clear)
        assertTrue(transitions.update(listOf(question)).alerts.isEmpty())
        transitions.update(listOf(working))
        assertEquals(listOf(DesktopAlert(fleetTask, AlertKind.QUESTION)), transitions.update(listOf(question)).alerts)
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
        assertEquals(listOf(DesktopAlert(projectTask, AlertKind.REVIEW)), transitions.update(rows(pending)).alerts)
        assertTrue(transitions.update(rows(pending.copy(pending = 1))).alerts.isEmpty())
        assertEquals(setOf(projectTask), transitions.update(rows(waiting)).clear)
        assertEquals(listOf(DesktopAlert(projectTask, AlertKind.REVIEW)), transitions.update(rows(pending)).alerts)
        assertEquals(setOf(projectTask), transitions.update(emptyList()).clear)
        assertTrue(transitions.update(rows(pending)).alerts.isEmpty())
    }

    @Test fun snapshotsOnlyKeepOpaqueQuestionMarkersNotTitlesOrText() {
        val sensitive = "Private field notes for tomorrow"
        val fleet = FleetItem(fleetTask.id, sensitive, "needs-attention", 1, 5, sensitive, question = sensitive)
        val project = DeskSummary(projectTask.id, sensitive, sensitive, "plan", "working", 0)
        val rows = alertRows(listOf(fleet), listOf(project))
        assertFalse(rows.toString().contains(sensitive))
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
                DesktopAlertChanges(listOf(DesktopAlert(projectTask, AlertKind.REVIEW)), emptySet()),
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
