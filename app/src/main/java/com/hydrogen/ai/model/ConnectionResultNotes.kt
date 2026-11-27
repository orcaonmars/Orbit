package com.hydrogen.ai.model

/**
 * The lines under the connection status row after "Save and test connection". A failed or not-set-up connection
 * already prints its detail inside the status row, so nothing repeats it here and the quota note (which only makes
 * sense after a success) stays away.
 */
object ConnectionResultNotes {
    const val QUOTA_CAVEAT =
        "A successful connection confirms access, not remaining generation quota. Send a short chat to check inference."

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
        if (succeeded(r)) add(QUOTA_CAVEAT)
    }
}
