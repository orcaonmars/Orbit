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

// "photos 3, 7 and 12" and "photos 3-7" name originals too. A lone "photos 3" could be a count, so it stays plain.
// "3,7" is a list, but "1,234" could be one number: a comma needs a space before exactly three digits.
private const val PLACE = """#?[0-9]{1,9}"""
private val photoList = Regex(
    """(?<![\p{L}\p{M}\p{N}_./\\])photos:?[\p{Zs}\t]+($PLACE(?:(?:,[\p{Zs}\t]+(?:(?:and|or)[\p{Zs}\t]+|&[\p{Zs}\t]*)?""" +
        """|,(?![0-9]{3}(?![0-9]))|[\p{Zs}\t]+(?:and|or|to|through|&)[\p{Zs}\t]+|[\p{Zs}\t]?[-–—][\p{Zs}\t]?)$PLACE)+)""" +
        """(?![\p{L}\p{M}\p{N}_/\\]|[.,:]\p{N}|\.[\p{L}_])""",
    RegexOption.IGNORE_CASE
)

// "photos 3, 7 and 2 others": the last number counts photos, it doesn't name one.
private val moreFollows = Regex("""^[\p{Zs}\t]+(?:others?|more|additional|further|similar)(?![\p{L}])""", RegexOption.IGNORE_CASE)

// Chinese puts no space around the label: "见照片3", "照片 3、7 和 12", "第 3 张照片". "照片3张" is a count.
private const val HAN_LIST = """[0-9]{1,9}(?:[\p{Zs}\t]*(?:、|，|,(?![0-9]{3}(?![0-9]))|和|与|及|或|至|到|[-–—~～])[\p{Zs}\t]*[0-9]{1,9})*"""
private val hanAfter = Regex(
    """(?<![A-Za-z\p{N}_./\\])(?:照片|图片|截图)[\p{Zs}\t]*#?($HAN_LIST)""" +
        """(?![A-Za-z\p{M}\p{N}_/\\]|[.,:]\p{N}|\.[A-Za-z]|[\p{Zs}\t]*[张份个组年月日幅枚])"""
)
private val hanBefore = Regex("""第[\p{Zs}\t]*($HAN_LIST)[\p{Zs}\t]*[张幅][\p{Zs}\t]*(?:照片|图片|截图)""")
private val digits = Regex("""#?([0-9]{1,9})""")

private class PhotoReference(val start: Int, val end: Int, val number: Int)

/** Every photo [text] names by number, in order. Lists give one reference per number, the first with its label. */
private fun photoReferences(text: String): List<PhotoReference> = buildList {
    fun add(start: Int, end: Int, value: String) {
        // Zero and padded numbers stay as references to nothing, so a web link on them is still removed.
        add(PhotoReference(start, end, if (value.startsWith('0')) 0 else value.toInt()))
    }
    for (match in photoNumber.findAll(text)) add(match.range.first, match.range.last + 1, match.groupValues[1])
    for (pattern in listOf(photoList, hanAfter, hanBefore)) {
        for (match in pattern.findAll(text)) {
            val list = match.groups[1] ?: continue
            val counted = pattern === photoList && moreFollows.containsMatchIn(text.substring(match.range.last + 1))
            val found = digits.findAll(list.value).toList().let { if (counted) it.dropLast(1) else it }
            found.forEachIndexed { i, number ->
                // One number keeps its whole label tappable, e.g. all of "第 3 张照片".
                val start = if (i == 0) match.range.first else list.range.first + number.range.first
                val end = if (found.size == 1 && !counted) match.range.last + 1 else list.range.first + number.range.last + 1
                add(start, end, number.groupValues[1])
            }
        }
    }
}.sortedBy { it.start }

internal fun hasPhotoLabel(text: String): Boolean = photoReferences(text).isNotEmpty()

/** Offsets stay aligned across emphasis (e.g. photo **37**). Code and ordinary links are opaque. */
internal fun AnnotatedString.Builder.linkPhotos(spans: List<MdSpan>, links: PhotoLinks, styles: TextLinkStyles) {
    val prose = buildString {
        for (span in spans) {
            if (span.code || (span.url != null && !hasPhotoLabel(span.text))) {
                repeat(span.text.length) { append('_') }
            } else append(span.text)
        }
    }
    for (reference in photoReferences(prose)) {
        val number = reference.number
        if (number !in 1..links.count) continue
        val click = LinkAnnotation.Clickable("Photo $number", styles) { links.open(number - 1) }
        addLink(click, reference.start, reference.end)
    }
}
