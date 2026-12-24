package com.hydrogen.ai.ui

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import com.hydrogen.ai.R
import com.hydrogen.ai.data.BackupCopies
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
    val missingFiles: Int = 0,
    /** Chats on this phone that lack messages the backup has, and how many messages. */
    val fullerChats: Int = 0,
    val fullerMessages: Int = 0
) {
    fun title(resources: Resources): String =
        if (chats == 0 && fullerChats > 0) resources.getString(R.string.restore_fuller_title)
        else if (chats == 0) resources.getString(R.string.restore_nothing_title)
        else resources.getQuantityString(R.plurals.restore_title, chats, chats)

    fun lines(resources: Resources): List<String> = buildList {
        fun count(id: Int, n: Int) { if (n > 0) add(resources.getQuantityString(id, n, n)) }
        if (chats == 0 && alreadyHere + damagedChats + damagedMessages + emptyChats == 0) {
            add(resources.getString(R.string.restore_no_chats_in_file))
        }
        count(R.plurals.restore_messages, messages)
        count(R.plurals.restore_already_here, alreadyHere)
        if (fullerChats > 0) {
            val messages = resources.getQuantityString(R.plurals.restore_fuller_messages, fullerMessages, fullerMessages)
            add(resources.getQuantityString(R.plurals.restore_fuller_chats, fullerChats, fullerChats, messages))
        }
        count(R.plurals.restore_damaged_chats, damagedChats)
        count(R.plurals.restore_damaged_messages, damagedMessages)
        count(R.plurals.restore_empty_chats, emptyChats)
        count(R.plurals.restore_missing_files, missingFiles)
        add(resources.getString(R.string.restore_never_included))
        if (chats + fullerChats > 0) add(resources.getString(R.string.restore_nothing_sent))
    }

    companion object {
        fun of(
            existing: List<Conversation>,
            backup: ChatBackupCodec.DecodeResult.Success,
            merged: ChatBackupCodec.MergeResult,
            fuller: List<BackupCopies.Fuller> = emptyList()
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
                missingFiles = added.sumOf { backup.files[it.id] ?: 0 },
                fullerChats = fuller.size,
                fullerMessages = fuller.sumOf { it.missing }
            )
        }
    }
}

/** Restore was chosen. [copySuffix] ends the title of each separate copy; null adds none. */
internal data class RestoreChoice(val copySuffix: String? = null)

/** One open question. Kept by the ViewModel, so rotating the phone neither answers it nor asks twice. */
internal class RestoreReview(val preview: RestorePreview) {
    /** Off until the person turns it on. */
    var addCopies by mutableStateOf(false)
    /** Null means nothing is restored. */
    val answer = CompletableDeferred<RestoreChoice?>()
}

/** The counts scroll and the buttons stay in reach at 200% text. */
@Composable
internal fun RestorePreviewDialog(review: RestoreReview) {
    val resources = LocalResources.current
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    val preview = review.preview
    val offered = preview.chats + preview.fullerChats > 0
    val suffix = resources.getString(R.string.restore_copy_suffix)
    val close = { review.answer.complete(null); Unit }
    Dialog(onDismissRequest = close) {
        Surface(shape = OrbitTheme.shapes.xl, color = colors.surface) {
            Column(Modifier.fillMaxWidth().padding(space.l), verticalArrangement = Arrangement.spacedBy(space.s)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(space.s)) {
                    Text(preview.title(resources), Modifier.fillMaxWidth().semantics { heading() },
                        style = OrbitTheme.type.titleMedium, color = colors.text)
                    preview.lines(resources).forEach { Text(it, Modifier.fillMaxWidth(), color = colors.muted) }
                    if (preview.fullerChats > 0) {
                        Row(
                            Modifier.fillMaxWidth().toggleable(review.addCopies, role = Role.Switch) { review.addCopies = it }
                                .padding(vertical = space.s),
                            horizontalArrangement = Arrangement.spacedBy(space.m), verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                                Text(resources.getString(R.string.restore_copy_option), color = colors.text)
                                Text(resources.getString(R.string.restore_copy_hint, suffix.trim()),
                                    style = OrbitTheme.type.bodyMedium, color = colors.muted)
                            }
                            Switch(checked = review.addCopies, onCheckedChange = null)
                        }
                    }
                }
                if (offered) {
                    OrbitButton(
                        resources.getString(R.string.restore_confirm),
                        { review.answer.complete(RestoreChoice(suffix.takeIf { review.addCopies })) },
                        Modifier.fillMaxWidth(), enabled = preview.chats > 0 || review.addCopies
                    )
                }
                OrbitButton(
                    resources.getString(if (offered) R.string.saved_prompts_cancel else R.string.ui_close),
                    close, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Ghost
                )
            }
        }
    }
}
