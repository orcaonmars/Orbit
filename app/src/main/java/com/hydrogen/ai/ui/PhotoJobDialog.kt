package com.hydrogen.ai.ui

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ModelDisplayName
import com.hydrogen.ai.model.PhotoJobCost
import com.hydrogen.ai.ui.components.OrbitDialog

/** Asks before a send that reads many photos in parts, goes without missing files, or reaches the chat's spending cap. */
@Composable
internal fun PhotoJobDialog(prompt: SendReview, onSend: () -> Unit, onDismiss: () -> Unit) {
    val res = LocalResources.current
    OrbitDialog(
        visible = true,
        title = res.getString(when {
            prompt.reachesCap -> R.string.photo_job_title_cap
            prompt.missingFiles > 0 -> R.string.photo_job_title_missing
            else -> R.string.photo_job_title
        }),
        message = res.sendDestinationText(prompt) + res.sendReviewText(prompt),
        onConfirm = onSend,
        onDismiss = onDismiss,
        confirmLabel = res.getString(R.string.photo_job_send),
        dismissLabel = res.getString(R.string.photo_job_not_now)
    )
}

/** Who receives this send. The handoff review names its own destination, so only the send dialog adds it. */
private fun Resources.sendDestinationText(review: SendReview): String {
    if (review.destination.isBlank()) return ""
    val warning = if (review.unencrypted) " " + getString(R.string.privacy_card_http_warning) else ""
    return getString(R.string.photo_job_destination, review.destination, ModelDisplayName.friendly(review.modelId)) +
        warning + "\n\n"
}

internal fun Resources.sendReviewText(review: SendReview): String = buildList {
    if (review.missingFiles > 0) {
        add(getQuantityString(R.plurals.photo_job_missing, review.missingFiles, review.missingFiles))
    }
    if (review.photos > 0 && review.requests > 1) {
        val text = if (review.recoveringPhotos) R.string.photo_retry_requests else R.string.photo_job_requests
        add(getString(text, review.photos, review.requests))
    } else if (review.recoveringPhotos) {
        add(getString(R.string.photo_retry_together))
    }
    add(review.nanoUsd?.let { getString(R.string.photo_job_cost, PhotoJobCost.dollars(it)) }
        ?: getString(R.string.photo_job_cost_unknown))
    if (review.reachesCap && review.capNanoUsd != null) {
        add(getString(R.string.photo_job_cap, PhotoJobCost.dollars(review.spentNanoUsd),
            PhotoJobCost.capText(review.capNanoUsd)))
        if (review.unpricedRequests > 0) add(getString(R.string.photo_job_cap_unpriced, review.unpricedRequests))
    }
}.joinToString("\n\n")
