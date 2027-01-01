package com.hydrogen.ai.desktop

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskContinuityReadLeaseTest {
    private data class FixturePc(val label: String, val incarnation: String)
    private val a = FixturePc("Studio PC", "binding_a")
    private val b = FixturePc("Studio PC", "binding_b")
    private val task = "task_1"

    private fun select(pc: FixturePc) = checkNotNull(DeskContinuityReadLease.begin(pc.incarnation, task))

    @Test fun sameLabelsAndTaskIdsDoNotShareTheReadNamespace() {
        check(a.label == b.label)
        val oldA = select(a)
        val onB = select(b)
        assertTrue(onB.matchesRead(onB, b.incarnation, task))
        assertFalse(onB.matchesRead(oldA, a.incarnation, task))
        assertFalse(onB.matchesRead(onB, a.incarnation, task))
    }

    @Test fun returningToAStillRejectsTheEarlierACallback() {
        val oldA = select(a)
        val onB = select(b)
        val newA = select(a)
        assertFalse(newA.matchesRead(oldA, a.incarnation, task))
        assertFalse(newA.matchesRead(onB, b.incarnation, task))
        assertTrue(newA.matchesRead(newA, a.incarnation, task))
    }

    @Test fun recreatedBindingCannotInheritTheOldReadEvenForTheSamePc() {
        val oldA = select(a)
        val replacement = a.copy(incarnation = "binding_a_2")
        val newA = select(replacement)
        assertFalse(newA.matchesRead(oldA, a.incarnation, task))
        assertFalse(newA.matchesRead(newA, a.incarnation, task))
        assertTrue(newA.matchesRead(newA, replacement.incarnation, task))
    }

    @Test fun currentLeaseStillNeedsExactVerifiedSourceAndSnapshotTask() {
        val active = select(a)
        assertFalse(active.matchesRead(null, a.incarnation, task))
        assertFalse(active.matchesRead(active, null, task))
        assertFalse(active.matchesRead(active, a.incarnation, null))
        assertFalse(active.matchesRead(active, a.incarnation, "task_2"))
        assertTrue(active.matchesRead(active, a.incarnation, task))
    }

    @Test fun noLeaseCanBeCreatedWithoutABindingAndTask() {
        assertNull(DeskContinuityReadLease.begin(null, task))
        assertNull(DeskContinuityReadLease.begin(" ", task))
        assertNull(DeskContinuityReadLease.begin(a.incarnation, null))
        assertNull(DeskContinuityReadLease.begin(a.incarnation, ""))
    }
}
