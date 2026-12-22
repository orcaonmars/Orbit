package com.hydrogen.ai.model

import kotlinx.serialization.Serializable

/** One local request. No endpoint, account, model text, prompt or raw provider fields. */
@Serializable
data class SpendReceipt(
    val service: String,
    val photoRead: Boolean = false,
    val input: Int? = null,
    val output: Int? = null,
    val cacheRead: Int? = null,
    val cacheWrite: Int? = null,
    val estimatedNanoUsd: Long? = null,
    /** Cost of ordinary input minus actual read/write pricing. Negative means a net premium. */
    val estimatedSavingNanoUsd: Long? = null,
    val reportedNanoCredits: Long? = null,
    /** The request went out, but no complete reply came back. The service may have charged for it, or not. */
    val unfinished: Boolean = false
)
