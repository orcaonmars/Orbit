package com.hydrogen.ai.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R
import com.hydrogen.ai.model.PhotoJobCost
import com.hydrogen.ai.ui.components.OrbitDialog

/** Asks before a send that reads many photos in parts, or that reaches the chat's spending cap. */
@Composable
internal fun PhotoJobDialog(prompt: PhotoJobPrompt, onSend: () -> Unit, onDismiss: () -> Unit) {
    val res = LocalResources.current
    val lines = buildList {
        if (prompt.photos > 0 && prompt.requests > 1) {
            val text = if (prompt.retryMessageId == null) R.string.photo_job_requests else R.string.photo_retry_requests
            add(res.getString(text, prompt.photos, prompt.requests))
        } else if (prompt.photos > 0 && prompt.retryMessageId != null) {
            add(res.getString(R.string.photo_retry_together))
        }
        add(
            prompt.nanoUsd?.let { res.getString(R.string.photo_job_cost, PhotoJobCost.dollars(it)) }
                ?: res.getString(R.string.photo_job_cost_unknown)
        )
        if (prompt.reachesCap && prompt.capNanoUsd != null) {
            add(res.getString(R.string.photo_job_cap, PhotoJobCost.dollars(prompt.spentNanoUsd),
                PhotoJobCost.capText(prompt.capNanoUsd)))
        }
    }
    OrbitDialog(
        visible = true,
        title = res.getString(if (prompt.reachesCap) R.string.photo_job_title_cap else R.string.photo_job_title),
        message = lines.joinToString("\n\n"),
        onConfirm = onSend,
        onDismiss = onDismiss,
        confirmLabel = res.getString(R.string.photo_job_send),
        dismissLabel = res.getString(R.string.photo_job_not_now)
    )
}
