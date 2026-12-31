package com.hydrogen.ai.ui.lecture

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.R
import com.hydrogen.ai.lecture.LectureFlashcard
import com.hydrogen.ai.lecture.LectureNote
import com.hydrogen.ai.lecture.LectureSegment
import com.hydrogen.ai.lecture.StudyMaterials
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.components.OrbitDisclosure
import com.hydrogen.ai.ui.components.OrbitDivider
import com.hydrogen.ai.ui.components.OrbitEmptyState
import com.hydrogen.ai.ui.components.OrbitIconButton
import com.hydrogen.ai.ui.components.OrbitListRow
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.components.OrbitProgressRing
import com.hydrogen.ai.ui.components.OrbitTextField
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

internal enum class LectureViewStatus { RECORDING, READY, INTERRUPTED, TRANSCRIBING, TRANSCRIBED }

internal data class LectureItem(val id: String, val createdAtMs: Long, val durationMs: Long, val status: LectureViewStatus)

internal data class LectureScreenState(
    val supported: Boolean,
    val modelReady: Boolean,
    val modelProgress: Int? = null,
    val recordings: List<LectureItem> = emptyList(),
    val current: LectureItem? = null,
    val transcript: List<LectureSegment> = emptyList(),
    val material: StudyMaterials? = null,
    val recording: Boolean = false,
    val processing: Boolean = false,
    val elapsedMs: Long = 0,
    val chunksDone: Int = 0,
    val chunksTotal: Int = 0,
    @StringRes val notice: Int? = null
)

internal interface LectureActions {
    fun close()
    fun select(id: String)
    fun startRecording()
    fun stopRecording()
    fun downloadModel()
    fun cancelDownload()
    fun transcribe()
    fun cancelTranscription()
    fun generateStudy()
    fun updateNote(index: Int, text: String)
    fun updateCard(index: Int, question: String, answer: String)
    fun deleteLecture()
}

private sealed interface StudyEdit {
    data class Note(val index: Int, val source: LectureNote) : StudyEdit
    data class Card(val index: Int, val source: LectureFlashcard) : StudyEdit
}

@Composable
internal fun LectureScreen(state: LectureScreenState, actions: LectureActions, modifier: Modifier = Modifier) {
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val current = state.current
    val busy = state.recording || state.processing || state.modelProgress != null
    var consent by remember { mutableStateOf(false) }
    var deleting by remember(current?.id) { mutableStateOf(false) }
    var editing by remember(current?.id) { mutableStateOf<StudyEdit?>(null) }
    var historyOpen by remember(current == null) { mutableStateOf(current == null) }
    var transcriptOpen by remember(current?.id, state.material != null) { mutableStateOf(state.material == null) }

    Box(modifier.fillMaxSize().background(colors.bg), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = OrbitTheme.width.page).fillMaxSize().safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = space.s),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OrbitIconButton(OrbitIcons.ArrowBack, stringResource(R.string.lecture_back), actions::close)
                Text(
                    stringResource(R.string.lecture_title), Modifier.weight(1f).semantics { heading() },
                    style = OrbitTheme.type.titleLarge, color = colors.text
                )
            }
            // The mic and cancel controls stay visible even while reading a long transcript.
            if (state.recording) ActiveRecording(state.elapsedMs, actions::stopRecording)
            if (state.processing) TranscriptionProgress(state.chunksDone, state.chunksTotal, actions::cancelTranscription)
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(space.l),
                verticalArrangement = Arrangement.spacedBy(space.m)
            ) {
                state.notice?.let { notice -> item("notice") { OrbitProblem(stringResource(notice)) } }
                item("capture") {
                    Column(verticalArrangement = Arrangement.spacedBy(space.s)) {
                        SectionTitle(stringResource(R.string.lecture_capture_heading))
                        Text(stringResource(R.string.lecture_capture_help), style = OrbitTheme.type.bodyMedium, color = colors.muted)
                        Text(stringResource(R.string.lecture_record_limit), style = OrbitTheme.type.bodySmall, color = colors.muted)
                        Text(stringResource(R.string.lecture_record_storage), style = OrbitTheme.type.bodySmall, color = colors.muted)
                        if (!state.supported) OrbitProblem(stringResource(R.string.lecture_error_unsupported))
                        if (state.recording) {
                            Text(stringResource(R.string.lecture_ongoing_help), style = OrbitTheme.type.bodySmall, color = colors.muted)
                        } else {
                            OrbitButton(stringResource(R.string.lecture_record), { consent = true },
                                Modifier.fillMaxWidth(), enabled = state.supported && !busy, leadingIcon = OrbitIcons.Mic)
                        }
                    }
                }
                item("model") {
                    OrbitDivider()
                    ModelSection(state, actions, busy)
                }
                item("history") {
                    OrbitDivider()
                    if (current == null) SectionTitle(stringResource(R.string.lecture_history))
                    else OrbitDisclosure(stringResource(R.string.lecture_history_count, state.recordings.size), historyOpen) {
                        historyOpen = !historyOpen
                    }
                    if (state.recordings.isEmpty()) {
                        OrbitEmptyState(stringResource(R.string.lecture_empty_title), stringResource(R.string.lecture_empty_body))
                    }
                }
                if (current == null || historyOpen) {
                    items(state.recordings, key = { "recording:${it.id}" }) { entry ->
                        OrbitListRow(
                            title = lectureDate(entry.createdAtMs),
                            subtitle = stringResource(R.string.lecture_saved_status, stringResource(statusLabel(entry.status)), duration(entry.durationMs)),
                            onClick = {
                                historyOpen = false
                                actions.select(entry.id)
                            },
                            selected = current?.id == entry.id,
                            enabled = !busy,
                            showChevron = true
                        )
                    }
                }
                if (current != null) {
                    item("details") {
                        OrbitDivider()
                        Column(verticalArrangement = Arrangement.spacedBy(space.s)) {
                            SectionTitle(lectureDate(current.createdAtMs))
                            Text(stringResource(R.string.lecture_saved_status, stringResource(statusLabel(current.status)), duration(current.durationMs)),
                                style = OrbitTheme.type.bodySmall, color = colors.muted)
                            if (current.status == LectureViewStatus.INTERRUPTED) {
                                Text(stringResource(R.string.lecture_recover_help), style = OrbitTheme.type.bodyMedium, color = colors.muted)
                            }
                            if (current.status != LectureViewStatus.RECORDING && current.status != LectureViewStatus.TRANSCRIBED && !state.processing) {
                                if (current.durationMs <= 0L) Text(stringResource(R.string.lecture_error_empty), color = colors.muted)
                                else if (!state.modelReady) Text(stringResource(R.string.lecture_need_model), color = colors.muted)
                                else OrbitButton(
                                    stringResource(if (state.chunksDone > 0 || state.transcript.isNotEmpty()) R.string.lecture_resume_transcribe else R.string.lecture_transcribe),
                                    actions::transcribe, Modifier.fillMaxWidth(), enabled = state.supported && !busy
                                )
                            }
                            if (current.status == LectureViewStatus.TRANSCRIBED && state.transcript.isEmpty()) {
                                Text(stringResource(R.string.lecture_no_speech), style = OrbitTheme.type.bodyMedium, color = colors.muted)
                            }
                            OrbitButton(stringResource(R.string.lecture_delete), { deleting = true },
                                Modifier.fillMaxWidth(), style = OrbitButtonStyle.Secondary, enabled = !busy, leadingIcon = OrbitIcons.Delete)
                        }
                    }
                    if (state.transcript.isNotEmpty()) {
                        item("transcript-label") {
                            OrbitDisclosure(stringResource(R.string.lecture_transcript_count, state.transcript.size), transcriptOpen) {
                                transcriptOpen = !transcriptOpen
                            }
                        }
                        if (transcriptOpen) {
                            itemsIndexed(state.transcript, key = { index, _ -> "transcript:${current.id}:$index" }) { _, segment ->
                                SourceExcerpt(segment.startMs, segment.text)
                            }
                        }
                    }
                    if (current.status == LectureViewStatus.TRANSCRIBED && state.transcript.isNotEmpty()) {
                        item("study-title") {
                            OrbitDivider()
                            Column(verticalArrangement = Arrangement.spacedBy(space.s)) {
                                SectionTitle(stringResource(R.string.lecture_study_title))
                                Text(stringResource(R.string.lecture_study_help), style = OrbitTheme.type.bodyMedium, color = colors.muted)
                                if (state.material == null) OrbitButton(stringResource(R.string.lecture_make_study),
                                    actions::generateStudy, Modifier.fillMaxWidth(), enabled = !busy)
                            }
                        }
                    }
                    state.material?.let { material ->
                        item("notes-label") {
                            SectionTitle(stringResource(R.string.lecture_notes_count, material.notes.size))
                            if (material.notes.isEmpty()) Text(stringResource(R.string.lecture_no_notes), color = colors.muted)
                        }
                        itemsIndexed(material.notes, key = { index, _ -> "note:${current.id}:$index" }) { index, note ->
                            Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
                                SourceExcerpt(note.timestampMs, note.text)
                                OrbitButton(stringResource(R.string.lecture_edit_note), { editing = StudyEdit.Note(index, note) },
                                    style = OrbitButtonStyle.Secondary, enabled = !busy)
                            }
                        }
                        item("cards-label") {
                            SectionTitle(stringResource(R.string.lecture_cards_count, material.flashcards.size))
                            if (material.flashcards.isEmpty()) Text(stringResource(R.string.lecture_no_cards), color = colors.muted)
                        }
                        itemsIndexed(material.flashcards, key = { index, _ -> "card:${current.id}:$index" }) { index, card ->
                            Flashcard(card, !busy) { editing = StudyEdit.Card(index, card) }
                        }
                    }
                }
            }
        }
    }

    OrbitDialog(
        visible = consent, title = stringResource(R.string.lecture_consent_title),
        message = stringResource(R.string.lecture_consent_body),
        details = stringResource(R.string.lecture_consent_details),
        confirmLabel = stringResource(R.string.lecture_consent_confirm),
        dismissLabel = stringResource(R.string.lecture_cancel),
        onConfirm = {
            consent = false
            if (state.supported && !busy) actions.startRecording()
        }, onDismiss = { consent = false }
    )
    OrbitDialog(
        visible = deleting, title = stringResource(R.string.lecture_delete_title),
        message = stringResource(R.string.lecture_delete_body),
        confirmLabel = stringResource(R.string.lecture_delete), dismissLabel = stringResource(R.string.lecture_cancel),
        destructive = true,
        onConfirm = { deleting = false; if (current != null && !busy) actions.deleteLecture() },
        onDismiss = { deleting = false }
    )
    when (val edit = editing) {
        is StudyEdit.Note -> EditStudyDialog(
            title = stringResource(R.string.lecture_edit_note), firstLabel = stringResource(R.string.lecture_note_text),
            originalFirst = edit.source.text, originalSecond = null,
            canSave = !busy && state.material?.notes?.getOrNull(edit.index) == edit.source,
            onDismiss = { editing = null },
            onSave = { first, _ -> actions.updateNote(edit.index, first); editing = null }
        )
        is StudyEdit.Card -> EditStudyDialog(
            title = stringResource(R.string.lecture_edit_card), firstLabel = stringResource(R.string.lecture_question),
            originalFirst = edit.source.question, originalSecond = edit.source.answer,
            canSave = !busy && state.material?.flashcards?.getOrNull(edit.index) == edit.source,
            onDismiss = { editing = null },
            onSave = { first, second -> actions.updateCard(edit.index, first, second); editing = null }
        )
        null -> Unit
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = OrbitTheme.type.titleMedium, color = OrbitTheme.colors.text,
        modifier = Modifier.fillMaxWidth().semantics { heading() })
}

@Composable
private fun ModelSection(state: LectureScreenState, actions: LectureActions, busy: Boolean) {
    val colors = OrbitTheme.colors
    val progress = state.modelProgress
    Column(Modifier.fillMaxWidth().padding(top = OrbitTheme.space.s), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
        SectionTitle(stringResource(R.string.lecture_model_heading))
        if (state.supported) Text(stringResource(R.string.lecture_model_size), style = OrbitTheme.type.bodyMedium, color = colors.muted)
        when {
            !state.supported -> Text(stringResource(R.string.lecture_error_unsupported), color = colors.muted, style = OrbitTheme.type.bodyMedium)
            progress != null -> {
                val amount = progress.coerceIn(0, 100) / 100f
                val locale = LocalConfiguration.current.locales[0]
                val percent = NumberFormat.getPercentInstance(locale).format(amount.toDouble())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                    OrbitProgressRing({ amount }, Modifier.size(OrbitTheme.icon.l))
                    Text(stringResource(R.string.lecture_model_downloading, percent), Modifier.weight(1f), color = colors.text)
                }
                OrbitButton(stringResource(R.string.lecture_cancel_download), actions::cancelDownload, style = OrbitButtonStyle.Secondary)
            }
            state.modelReady -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                Icon(OrbitIcons.Check, null, Modifier.size(OrbitTheme.icon.m), tint = colors.positive)
                Text(stringResource(R.string.lecture_model_ready), Modifier.weight(1f), color = colors.text)
            }
            else -> {
                OrbitButton(stringResource(R.string.lecture_download_model), actions::downloadModel,
                    Modifier.fillMaxWidth(), style = OrbitButtonStyle.Secondary, enabled = !busy)
            }
        }
    }
}

@Composable
private fun ActiveRecording(elapsedMs: Long, stop: () -> Unit) {
    val colors = OrbitTheme.colors
    Column(Modifier.fillMaxWidth().padding(OrbitTheme.space.l), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
            Icon(OrbitIcons.Mic, null, Modifier.size(OrbitTheme.icon.m), tint = colors.negative)
            Text(stringResource(R.string.lecture_recording), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = OrbitTheme.type.titleSmall, color = colors.text)
        }
        Text(stringResource(R.string.lecture_elapsed, duration(elapsedMs)), style = OrbitTheme.type.bodyMedium, color = colors.text)
        OrbitButton(stringResource(R.string.lecture_stop), stop, Modifier.fillMaxWidth(),
            style = OrbitButtonStyle.Danger, leadingIcon = OrbitIcons.Stop)
        OrbitDivider()
    }
}

@Composable
private fun TranscriptionProgress(done: Int, total: Int, cancel: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(OrbitTheme.space.l), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
            if (total > 0) OrbitProgressRing({ done.coerceIn(0, total).toFloat() / total }, Modifier.size(OrbitTheme.icon.l))
            Text(
                if (total > 0) stringResource(R.string.lecture_processing_count, done.coerceIn(0, total), total)
                else stringResource(R.string.lecture_preparing),
                Modifier.weight(1f), color = OrbitTheme.colors.text, style = OrbitTheme.type.bodyMedium
            )
        }
        OrbitButton(stringResource(R.string.lecture_cancel_transcription), cancel, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Secondary)
        OrbitDivider()
    }
}

@Composable
private fun SourceExcerpt(timestampMs: Long, text: String) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
        Text(stringResource(R.string.lecture_timestamp, duration(timestampMs)), style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
        Text(text, style = OrbitTheme.type.bodyLarge, color = OrbitTheme.colors.text)
    }
}

@Composable
private fun Flashcard(card: LectureFlashcard, enabled: Boolean, onEdit: () -> Unit) {
    var reveal by remember(card.question, card.answer) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
        SourceExcerpt(card.timestampMs, card.question)
        OrbitButton(stringResource(if (reveal) R.string.lecture_hide_answer else R.string.lecture_show_answer),
            { reveal = !reveal }, style = OrbitButtonStyle.Secondary)
        if (reveal) Text(card.answer, style = OrbitTheme.type.bodyLarge, color = OrbitTheme.colors.text)
        OrbitButton(stringResource(R.string.lecture_edit_card), onEdit, style = OrbitButtonStyle.Secondary, enabled = enabled)
        OrbitDivider()
    }
}

@Composable
private fun EditStudyDialog(
    title: String, firstLabel: String, originalFirst: String, originalSecond: String?,
    canSave: Boolean, onDismiss: () -> Unit, onSave: (String, String) -> Unit
) {
    var first by remember(originalFirst, originalSecond) { mutableStateOf(originalFirst) }
    var second by remember(originalFirst, originalSecond) { mutableStateOf(originalSecond.orEmpty()) }
    val valid = first.isNotBlank() && first.length <= 1000 &&
        (originalSecond == null || (second.isNotBlank() && second.length <= 1000))
    OrbitDialog(
        title = title, onDismiss = onDismiss,
        confirm = OrbitDialogAction(stringResource(R.string.lecture_save_edit), enabled = canSave && valid) { onSave(first, second) },
        dismiss = OrbitDialogAction(stringResource(R.string.lecture_cancel), onClick = onDismiss)
    ) {
        OrbitTextField(first, { first = it }, firstLabel, singleLine = false, minLines = 3, maxLines = 6,
            isError = first.length > 1000, supportingText = if (first.length > 1000) stringResource(R.string.lecture_edit_limit) else null)
        if (originalSecond != null) OrbitTextField(second, { second = it }, stringResource(R.string.lecture_answer),
            singleLine = false, minLines = 2, maxLines = 4,
            isError = second.length > 1000, supportingText = if (second.length > 1000) stringResource(R.string.lecture_edit_limit) else null)
    }
}

@StringRes
private fun statusLabel(status: LectureViewStatus): Int = when (status) {
    LectureViewStatus.RECORDING -> R.string.lecture_status_recording
    LectureViewStatus.READY -> R.string.lecture_status_ready
    LectureViewStatus.INTERRUPTED -> R.string.lecture_status_interrupted
    LectureViewStatus.TRANSCRIBING -> R.string.lecture_status_processing
    LectureViewStatus.TRANSCRIBED -> R.string.lecture_status_finished
}

private fun duration(ms: Long): String = DateUtils.formatElapsedTime(ms.coerceAtLeast(0L) / 1000L)

@Composable
private fun lectureDate(ms: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(ms, locale) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(Date(ms)) }
}
