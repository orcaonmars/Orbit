package com.hydrogen.ai.ui

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ScreenshotPreset
import com.hydrogen.ai.model.ScreenshotResults
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitDivider
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A delayed press can neither replace newer typing nor move a question to a different batch. */
internal fun ChatViewModel.prepareScreenshotDraft(shown: ChatUiState, preset: ScreenshotPreset) {
    val now = uiState.value
    if (now.activeConversationId == null || now.activeConversationId != shown.activeConversationId ||
        now.editingMessageId != shown.editingMessageId || now.draftText != shown.draftText ||
        now.stagedAttachments.isEmpty() || now.stagedAttachments != shown.stagedAttachments ||
        now.isSending || now.importingPhotos || now.isLoading || now.isDeletingLocalData) return
    val draft = now.draftText
    updateDraft(if (ScreenshotPreset.fromQuestion(draft) == preset) preset.removeFrom(draft) else preset.insertInto(draft))
}

@Composable
internal fun ScreenshotActions(draft: String, onPick: (ScreenshotPreset) -> Unit) {
    val uiResources = LocalResources.current
    val choice = ScreenshotPreset.fromQuestion(draft)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
        for (preset in ScreenshotPreset.entries) {
            val current = preset == choice
            OrbitButton(screenshotPresetLabel(uiResources, preset), { onPick(preset) }, Modifier.semantics { selected = current },
                style = if (current) OrbitButtonStyle.Primary else OrbitButtonStyle.Tonal)
        }
    }
}

private class CheckedTable(val result: ScreenshotResults?)

@Composable
internal fun ScreenshotReply(
    preset: ScreenshotPreset, message: ChatMessage, photos: AnswerPhotos?, filtered: Boolean, canSave: Boolean
) {
    val uiResources = LocalResources.current
    // The text here has already had any private PC block removed. Never turn a partial table into a file.
    val text = message.content
    if (message.status != MessageStatus.COMPLETED) {
        if (text.isNotBlank()) PlainReply(text)
        return
    }
    val meta = message.turnMetadata
    if (photos == null || filtered || meta?.isTruncated == true || !meta?.toolCalls.isNullOrEmpty() ||
        meta?.finishReason?.lowercase() !in setOf(null, "stop", "end_turn", "stop_sequence") ||
        message.error != null || message.hasSideEffectsInProgress) {
        PlainReply(text, invalid = true)
        return
    }
    key(photos, preset, text) {
        val decoded by produceState<CheckedTable?>(null) {
            value = CheckedTable(withContext(Dispatchers.Default) {
                ScreenshotResults.decode(preset, photos.photos.size, text)
            })
        }
        val result = decoded?.result
        when {
            decoded == null -> Text(uiResources.getString(R.string.ui_checking_the_rows), style = OrbitTheme.type.bodyMedium)
            result == null -> PlainReply(text, invalid = true)
            else -> ResultCard(result, photos, canSave)
        }
    }
}

@Composable
private fun PlainReply(text: String, invalid: Boolean = false) {
    val uiResources = LocalResources.current
    if (invalid) Text(uiResources.getString(R.string.ui_this_reply_didn_t_form_a_complete_table_try),
        style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.muted)
    if (text.isBlank()) return
    // Keep even a non-table reply readable without parsing links or rendering a giant paragraph.
    if (text.length <= 1_024) Text(text, Modifier.fillMaxWidth(), style = OrbitTheme.type.bodyMedium)
    else {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = OrbitTheme.space.row * 5)) {
            items((text.length + 1_023) / 1_024) { i ->
                fun edge(start: Int) = when {
                    start >= text.length -> text.length
                    text[start].isLowSurrogate() && start > 0 -> start - 1
                    else -> start
                }
                Text(text.substring(edge(i * 1_024), edge((i + 1) * 1_024)), Modifier.fillMaxWidth(), style = OrbitTheme.type.bodyMedium)
            }
        }
    }
}

@Composable
private fun ResultCard(result: ScreenshotResults, source: AnswerPhotos, canSave: Boolean) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    val preset = result.preset
    var open by remember { mutableStateOf(false) }
    val opener = remember { FocusRequester() }
    val count = result.rows.size
    val label = screenshotResultCount(uiResources, preset, count)
    val title = screenshotPresetLabel(uiResources, preset)
    val missing = result.missingPhotos.takeIf { it > 0 }?.let {
        uiResources.getQuantityString(R.plurals.locale_screenshot_missing, it, it)
    }
    Surface(Modifier.fillMaxWidth(), shape = OrbitTheme.shapes.l, color = colors.surface2, contentColor = colors.text) {
        Column(Modifier.padding(space.m), verticalArrangement = Arrangement.spacedBy(space.s)) {
            Text(label, Modifier.fillMaxWidth().semantics { heading() }, style = OrbitTheme.type.titleMedium)
            if (missing != null) Text(missing, Modifier.fillMaxWidth(), style = OrbitTheme.type.bodySmall, color = colors.muted)
            OrbitButton(uiResources.getString(R.string.ui_review, title.lowercase()), { opener.requestFocus(); open = true },
                Modifier.focusRequester(opener), style = OrbitButtonStyle.Tonal)
        }
    }
    if (!open) return
    Dialog(onDismissRequest = { open = false },
        properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize(), color = colors.bg, contentColor = colors.text) {
            Column(Modifier.safeDrawingPadding().padding(space.m).semantics { paneTitle = title }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ open = false }, modifier = Modifier.size(space.touch)) {
                        Icon(OrbitIcons.Close, uiResources.getString(R.string.ui_close_results))
                    }
                    Text(title, Modifier.weight(1f).semantics { heading() }, style = OrbitTheme.type.titleMedium)
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(space.m)) {
                    item {
                        Text(listOfNotNull(missing, uiResources.getString(R.string.locale_check_the_details_against_the_original_photos)).joinToString(" "),
                            Modifier.fillMaxWidth(), style = OrbitTheme.type.bodySmall, color = colors.muted)
                    }
                    items(result.rows) { row ->
                        OrbitDivider()
                        PhotoTarget(source.photos, row.photo - 1) {
                            Row(Modifier.fillMaxWidth().heightIn(min = space.touch), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(space.s)) {
                                Icon(OrbitIcons.Image, null, Modifier.size(space.xl), tint = colors.accent)
                                Text(uiResources.getString(R.string.ui_photo, row.photo), Modifier.weight(1f), style = OrbitTheme.type.labelMedium, color = colors.accent)
                            }
                        }
                        when (preset) {
                            ScreenshotPreset.RECEIPTS -> row.fields.forEachIndexed { i, field ->
                                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                                    horizontalArrangement = Arrangement.spacedBy(space.s)) {
                                    Text(receiptColumnLabel(uiResources, preset.columns[i + 1]), Modifier.weight(1f),
                                        style = OrbitTheme.type.bodySmall, color = colors.muted)
                                    Text(field, Modifier.weight(1.4f), style = OrbitTheme.type.bodyMedium)
                                }
                            }
                            ScreenshotPreset.TIMELINE -> {
                                Text("${row.fields[0]}, ${row.fields[1]}", Modifier.fillMaxWidth(), style = OrbitTheme.type.labelMedium, color = colors.muted)
                                Text(row.fields[2], Modifier.fillMaxWidth(), style = OrbitTheme.type.bodyLarge)
                            }
                            ScreenshotPreset.NOTES -> {
                                Text(row.fields[0], Modifier.fillMaxWidth().semantics { heading() }, style = OrbitTheme.type.titleMedium)
                                Text(row.fields[1], Modifier.fillMaxWidth(), style = OrbitTheme.type.bodyLarge)
                            }
                        }
                    }
                }
                if (canSave) ScreenshotSaveButton(result)
            }
        }
    }
}

internal fun screenshotPresetLabel(resources: android.content.res.Resources, preset: ScreenshotPreset): String =
    resources.getString(when (preset) {
        ScreenshotPreset.RECEIPTS -> R.string.locale_receipts
        ScreenshotPreset.TIMELINE -> R.string.locale_chat_timeline
        ScreenshotPreset.NOTES -> R.string.locale_notes
    })

internal fun screenshotResultCount(resources: android.content.res.Resources, preset: ScreenshotPreset, count: Int): String =
    resources.getQuantityString(when (preset) {
        ScreenshotPreset.RECEIPTS -> R.plurals.locale_screenshot_receipts
        ScreenshotPreset.TIMELINE -> R.plurals.locale_screenshot_messages
        ScreenshotPreset.NOTES -> R.plurals.locale_screenshot_paragraphs
    }, count, count)

private fun receiptColumnLabel(resources: android.content.res.Resources, identifier: String): String = when (identifier) {
    "Photo" -> resources.getString(R.string.locale_photo)
    "Merchant" -> resources.getString(R.string.locale_merchant)
    "Date" -> resources.getString(R.string.locale_date)
    "Total" -> resources.getString(R.string.locale_total)
    "Currency" -> resources.getString(R.string.locale_currency)
    else -> identifier
}
