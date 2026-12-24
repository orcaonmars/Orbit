package com.hydrogen.ai.model

/**
 * The lines under the connection status row after "Save and test connection". A failed or not-set-up connection
 * already prints its detail inside the status row, so nothing repeats it here and the quota note (which only makes
 * sense after a success) stays away.
 */
object ConnectionResultNotes {
    const val QUOTA_CAVEAT =
        "This checks access, not your remaining quota. Send a short message to test a reply."
    private const val QUOTA_ONLY = "This checks access, not your remaining quota."
    private const val TEST_HINT = "Send a message to test a reply."

    fun failed(r: ProviderReadiness): Boolean =
        r.relayReachable == VerificationState.FAIL ||
            r.authenticated == VerificationState.FAIL ||
            r.textGeneration == VerificationState.FAIL

    /** True when the status row itself already shows [ProviderReadiness.statusDetail]. */
    fun statusRowShowsDetail(r: ProviderReadiness): Boolean = failed(r) || !r.configured

    fun succeeded(r: ProviderReadiness): Boolean =
        r.configured && !failed(r) &&
            r.relayReachable == VerificationState.PASS && r.authenticated == VerificationState.PASS

    fun of(r: ProviderReadiness): List<String> = buildList {
        if (!statusRowShowsDetail(r) && r.statusDetail.isNotBlank()) add(r.statusDetail)
        // A model that has just replied needs no hint to try one.
        if (r.textGeneration == VerificationState.PASS) return@buildList
        // Most success details already end with the "send a message" hint, so don't say it twice.
        if (succeeded(r)) add(if (r.statusDetail.trimEnd().endsWith(TEST_HINT)) QUOTA_ONLY else QUOTA_CAVEAT)
    }
}
