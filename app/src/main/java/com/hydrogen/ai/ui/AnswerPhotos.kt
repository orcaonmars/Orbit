package com.hydrogen.ai.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.CompareModelsPolicy
import com.hydrogen.ai.model.MdSpan
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ScreenshotPreset

/** Local identity, never a file name, an address from the answer, or the chat's newest batch. */
internal data class AnswerPhotos(
    val chatId: String,
    val questionId: String,
    val answerId: String,
    val photos: List<AttachmentManifestItem>,
    val preset: ScreenshotPreset? = null
)

/**
 * Use the visible turn. Regeneration and comparison requests can have different correlation IDs
 * from the question. Never jump over a newer question, system message, or unrelated reply.
 */
internal fun answerPhotos(
    chatId: String?, messages: List<ChatMessage>, index: Int, includeUnfinishedPreset: Boolean = false
): AnswerPhotos? {
    if (chatId.isNullOrBlank()) return null
    val answer = messages.getOrNull(index) ?: return null
    if (!includeUnfinishedPreset && answer.status != MessageStatus.COMPLETED) return null
    var reply = answer
    var position = index
    while (true) {
        if (reply.role != MessageRole.ASSISTANT || (position != index && reply.status != MessageStatus.COMPLETED)) return null
        if (!reply.comparison) break
        if (index - position + 1 >= CompareModelsPolicy.MAX_ANSWERS) return null
        reply = messages.getOrNull(--position) ?: return null
    }
    val question = messages.getOrNull(position - 1) ?: return null
    if (question.role != MessageRole.USER || question.status != MessageStatus.COMPLETED ||
        question.attachments.isEmpty()) return null
    val preset = ScreenshotPreset.fromQuestion(question.content)
    // Unfinished tables must be rendered as inert text. Never activate their links.
    if (answer.status != MessageStatus.COMPLETED && preset == null) return null
    // Retain every position, including unavailable copies and photos omitted from a later request.
    return AnswerPhotos(chatId, question.id, answer.id, question.attachments, preset)
}

internal class PhotoLinks(val count: Int, val open: (Int) -> Unit)
internal val LocalPhotoLinks = staticCompositionLocalOf<PhotoLinks?> { null }

@Composable
internal fun WithAnswerPhotos(source: AnswerPhotos?, content: @Composable () -> Unit) {
    if (source == null) {
        content()
        return
    }
    // A retained press on an old span must not be able to open the same number in the next chat.
    var selected by remember(source) { mutableIntStateOf(-1) }
    val links = remember(source) { PhotoLinks(source.photos.size) { selected = it } }
    CompositionLocalProvider(LocalPhotoLinks provides links, content = content)
    if (selected in source.photos.indices) {
        PhotoInspector(source.photos, start = selected, removal = null, onClose = { selected = -1 })
    }
}

// Accept short, literal ordinals in prose. Reject file names, paths, numeric prefixes and fractions.
private val photoNumber = Regex(
    """(?<![\p{L}\p{M}\p{N}_./\\])photo[\p{Zs}\t]+#?([0-9]{1,9})(?![\p{L}\p{M}\p{N}_/\\]|[.,:]\p{N}|\.[\p{L}_])""",
    RegexOption.IGNORE_CASE
)

internal fun hasPhotoLabel(text: String): Boolean = photoNumber.containsMatchIn(text)

/** Offsets stay aligned across emphasis (e.g. photo **37**). Code and ordinary links are opaque. */
internal fun AnnotatedString.Builder.linkPhotos(spans: List<MdSpan>, links: PhotoLinks, styles: TextLinkStyles) {
    val prose = buildString {
        for (span in spans) {
            if (span.code || (span.url != null && !hasPhotoLabel(span.text))) {
                repeat(span.text.length) { append('_') }
            } else append(span.text)
        }
    }
    for (match in photoNumber.findAll(prose)) {
        val digits = match.groupValues[1]
        if (digits.startsWith('0')) continue
        val number = digits.toIntOrNull() ?: continue
        if (number !in 1..links.count) continue
        val click = LinkAnnotation.Clickable("Photo $number", styles) { links.open(number - 1) }
        addLink(click, match.range.first, match.range.last + 1)
    }
}
