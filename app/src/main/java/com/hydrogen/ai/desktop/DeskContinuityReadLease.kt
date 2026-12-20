package com.hydrogen.ai.desktop

/**
 * A foreground view epoch for ordinary task reads only. Start a new lease on every selection,
 * including a return to the same task, and discard it when leaving the view.
 */
internal class DeskContinuityReadLease private constructor(
    private val bindingIncarnation: String,
    private val taskId: String
) {
    companion object {
        /** The caller supplies a verified local binding incarnation, never a label or address. */
        fun begin(verifiedBindingIncarnation: String?, selectedTaskId: String?): DeskContinuityReadLease? {
            val binding = verifiedBindingIncarnation?.takeUnless(String::isBlank) ?: return null
            val task = selectedTaskId?.takeUnless(String::isBlank) ?: return null
            return DeskContinuityReadLease(binding, task)
        }
    }

    /**
     * Check just before displaying a read. Capture the old lease before work starts; get the
     * observed binding from the authenticated source, not the current selection or payload.
     * This does not grant permission, send anything, or validate timeline completeness.
     */
    fun matchesRead(
        capturedLease: DeskContinuityReadLease?,
        observedBindingIncarnation: String?,
        snapshotTaskId: String?
    ): Boolean = capturedLease === this &&
        observedBindingIncarnation == bindingIncarnation && snapshotTaskId == taskId
}
