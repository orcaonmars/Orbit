package com.hydrogen.ai.ui

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import com.hydrogen.ai.R
import com.hydrogen.ai.data.ChatBackupCodec
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.CompletableDeferred

/** What restoring a backup would do, counted before anything is written. Counts only, never titles or text. */
internal data class RestorePreview(
    val chats: Int,
    val messages: Int,
    val alreadyHere: Int = 0,
    val damagedChats: Int = 0,
    val damagedMessages: Int = 0,
    val emptyChats: Int = 0,
    /** Photos and files the added chats had. A backup names them but never holds them. */
    val missingFiles: Int = 0
) {
    fun title(resources: Resources): String =
        if (chats == 0) resources.getString(R.string.restore_nothing_title)
        else resources.getQuantityString(R.plurals.restore_title, chats, chats)

    fun lines(resources: Resources): List<String> = buildList {
        fun count(id: Int, n: Int) { if (n > 0) add(resources.getQuantityString(id, n, n)) }
        if (chats == 0 && alreadyHere + damagedChats + damagedMessages + emptyChats == 0) {
            add(resources.getString(R.string.restore_no_chats_in_file))
        }
        count(R.plurals.restore_messages, messages)
        count(R.plurals.restore_already_here, alreadyHere)
        count(R.plurals.restore_damaged_chats, damagedChats)
        count(R.plurals.restore_damaged_messages, damagedMessages)
        count(R.plurals.restore_empty_chats, emptyChats)
        count(R.plurals.restore_missing_files, missingFiles)
        add(resources.getString(R.string.restore_never_included))
        if (chats > 0) add(resources.getString(R.string.restore_nothing_sent))
    }

    companion object {
        fun of(
            existing: List<Conversation>,
            backup: ChatBackupCodec.DecodeResult.Success,
            merged: ChatBackupCodec.MergeResult
        ): RestorePreview {
            val here = existing.mapTo(HashSet()) { it.id }
            val added = backup.conversations.filter { it.id !in here }
            return RestorePreview(
                chats = merged.added,
                messages = added.sumOf { it.messages.size },
                alreadyHere = merged.skipped,
                damagedChats = backup.damagedChats,
                damagedMessages = backup.damagedMessages,
                emptyChats = backup.emptyChats,
                missingFiles = added.sumOf { backup.files[it.id] ?: 0 }
            )
        }
    }
}

/** One open question. Kept by the ViewModel, so rotating the phone neither answers it nor asks twice. */
internal class RestoreReview(val preview: RestorePreview) {
    val answer = CompletableDeferred<Boolean>()
}

/** The counts scroll and the buttons stay in reach at 200% text. */
@Composable
internal fun RestorePreviewDialog(review: RestoreReview) {
    val resources = LocalResources.current
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    val preview = review.preview
    val close = { review.answer.complete(false); Unit }
    Dialog(onDismissRequest = close) {
        Surface(shape = OrbitTheme.shapes.xl, color = colors.surface) {
            Column(Modifier.fillMaxWidth().padding(space.l), verticalArrangement = Arrangement.spacedBy(space.s)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(space.s)) {
                    Text(preview.title(resources), Modifier.fillMaxWidth().semantics { heading() },
                        style = OrbitTheme.type.titleMedium, color = colors.text)
                    preview.lines(resources).forEach { Text(it, Modifier.fillMaxWidth(), color = colors.muted) }
                }
                if (preview.chats > 0) {
                    OrbitButton(resources.getString(R.string.restore_confirm), { review.answer.complete(true) }, Modifier.fillMaxWidth())
                }
                OrbitButton(
                    resources.getString(if (preview.chats > 0) R.string.saved_prompts_cancel else R.string.ui_ok),
                    close, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Ghost
                )
            }
        }
    }
}
