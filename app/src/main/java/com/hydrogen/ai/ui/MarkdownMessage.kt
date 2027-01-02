package com.hydrogen.ai.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import com.hydrogen.ai.ui.components.OrbitNotices
import com.hydrogen.ai.ui.theme.CodePalette
import com.hydrogen.ai.ui.theme.OrbitCodeStyle
import com.hydrogen.ai.ui.theme.codePaletteFor
import com.hydrogen.ai.ui.theme.OrbitSpacing
import com.hydrogen.ai.ui.theme.OrbitIcons
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import com.hydrogen.ai.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.heading
import com.hydrogen.ai.model.CodeExportSnapshot
import com.hydrogen.ai.model.ReplyLayoutPolicy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import com.hydrogen.ai.ui.theme.lightTick
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.CodeHighlighter
import com.hydrogen.ai.model.CodeToken
import com.hydrogen.ai.model.CodeTokenKind
import com.hydrogen.ai.model.MdAlign
import com.hydrogen.ai.model.GrowingMarkdown
import com.hydrogen.ai.model.MarkdownParser
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.model.MdSpan
import com.hydrogen.ai.model.TableCsv
import com.hydrogen.ai.ui.diagram.DiagramImage
import com.hydrogen.ai.ui.diagram.DiagramViewer
import com.hydrogen.ai.ui.diagram.label
import com.hydrogen.ai.ui.diagram.rememberDiagram
import com.hydrogen.ai.ui.visual.VisualView
import com.hydrogen.ai.model.VisualSource
import com.hydrogen.ai.ui.math.MathDrawing
import com.hydrogen.ai.ui.math.formulaId
import com.hydrogen.ai.ui.math.formulaRows
import com.hydrogen.ai.ui.math.growingLines
import com.hydrogen.ai.ui.math.rememberFormulaContent
import com.hydrogen.ai.ui.math.rememberFormulas
import com.hydrogen.ai.ui.theme.OrbitFonts
import com.hydrogen.ai.ui.theme.OrbitTheme
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Renders a model reply as Markdown: headings, lists, quotes, links, tables and copyable code blocks, spaced and
 * colored as docs/ORBIT_DESIGN.md ("Markdown") describes.
 */
@Composable
fun MarkdownMessage(
    content: String, modifier: Modifier = Modifier, selectable: Boolean = true,
    /** The reply is still being written: each new paragraph fades in once. */
    writing: Boolean = false
) {
    val growing = remember { GrowingMarkdown() }
    val blocks = remember(content) { if (writing) growing.parse(content) else MarkdownParser.parse(content) }
    // How many blocks have been on screen. Text that turns into a list or grows by a word does not fade again.
    val seen = remember { intArrayOf(blocks.size) }
    val latestWriting by rememberUpdatedState(writing)
    // Model-written link text can hide where a link goes, so a tap shows the real host before anything opens.
    var pendingLink by remember { mutableStateOf<String?>(null) }
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    pendingLink?.let { url ->
        val res = androidx.compose.ui.platform.LocalResources.current
        com.hydrogen.ai.ui.components.OrbitDialog(
            visible = true,
            title = res.getString(R.string.link_confirm_title, linkHost(url)),
            message = res.getString(R.string.link_confirm_body, url),
            onConfirm = { pendingLink = null; runCatching { uriHandler.openUri(url) } },
            onDismiss = { pendingLink = null },
            confirmLabel = res.getString(R.string.link_confirm_open),
            dismissLabel = res.getString(R.string.link_confirm_cancel)
        )
    }
    val onTap = remember { { link: String -> pendingLink = link } }
    androidx.compose.runtime.CompositionLocalProvider(LocalLinkTap provides onTap) {
    // Moved, not rebuilt, when selecting is switched: formulas and diagrams keep their drawings.
    val body = remember {
        movableContentOf<List<MdBlock>> { shown ->
            Column {
                shown.forEachIndexed { i, block ->
                    if (i > 0) Spacer(Modifier.height(markdownBlockGap(shown[i - 1], block, OrbitTheme.space).dp))
                    key(markdownBlockKey(i, block)) {
                        val arriving = remember { latestWriting && i >= seen[0] }
                        if (arriving && fadesIn(block)) Box(Modifier.paragraphArrival()) { MarkdownBlock(block) }
                        else MarkdownBlock(block)
                    }
                }
            }
            SideEffect { seen[0] = maxOf(seen[0], shown.size) }
        }
    }
    SelectionContainer(modifier = modifier) {
        if (selectable) body(blocks) else DisableSelection { body(blocks) }
    }
    }
}

/** Code, tables and formulas change shape while they are written, so they appear at once. */
private fun fadesIn(block: MdBlock) = when (block) {
    is MdBlock.Paragraph -> block.spans.none { it.math != null }
    is MdBlock.Heading, is MdBlock.ListItem, is MdBlock.Quote -> true
    else -> false
}

@Composable
private fun Modifier.paragraphArrival(): Modifier {
    val motion = OrbitTheme.motion
    val shown = remember { Animatable(if (motion.reduced) 1f else 0f) }
    LaunchedEffect(shown) { shown.animateTo(1f, motion.paragraph()) }
    return graphicsLayer { alpha = shown.value }
}

/** Set by [MarkdownMessage]: a link tap asks first, unless the link's text is its address. Without it (previews, tests) links open as before. */
internal val LocalLinkTap = androidx.compose.runtime.staticCompositionLocalOf<((String) -> Unit)?> { null }

/** The host a link really goes to, in lower case, or the whole address when it has none (mailto). */
internal fun linkHost(url: String): String {
    val trimmed = url.trim()
    if (trimmed.startsWith("mailto:", ignoreCase = true)) return trimmed.substring(7)
    // Shown in ASCII (xn--) form, so a look-alike letter from another alphabet can't pass for the real site.
    val authority = trimmed.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
    val host = authority.substringAfterLast('@').let { if (it.startsWith("[")) it.substringBefore("]") + "]" else it.substringBefore(':') }
    val ascii = runCatching { java.net.IDN.toASCII(host, java.net.IDN.ALLOW_UNASSIGNED) }.getOrNull()
    return ascii?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotEmpty() } ?: trimmed
}

/**
 * The link's own text already says where it goes, so there is nothing to ask. Only for https, and only when the text is
 * the whole address or exactly its host. An address with letters from another alphabet can look like a different one.
 */
internal fun linkNamesItsTarget(text: String, url: String): Boolean {
    val shown = text.trim()
    val target = url.trim()
    if (!target.startsWith("https://", ignoreCase = true) || target.any { it.code !in 33..126 }) return false
    val authority = target.substring(8).substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.isEmpty() || '@' in authority || '\\' in target) return false
    return shown.removeSuffix("/") == target.removeSuffix("/") ||
        shown.equals(authority, ignoreCase = true) || shown.equals(linkHost(target), ignoreCase = true) && ':' !in authority
}

internal fun markdownBlockKey(index: Int, block: MdBlock): String = "$index:${block::class.simpleName}"

/**
 * Space in dp above [next] when it follows [previous]. Items of one list sit 6 apart, a heading gets 16 so it groups
 * with what follows it, framed blocks (code/tables) get 16 from surrounding blocks unless directly under a heading,
 * a rule gets 24 on each side, and everything else is 12 (the paragraph spacing).
 */
internal fun markdownBlockGap(previous: MdBlock, next: MdBlock, space: OrbitSpacing = tableSpacing): Int = when {
    previous is MdBlock.Rule || next is MdBlock.Rule -> space.xxl.value.toInt()
    next is MdBlock.Heading -> space.l.value.toInt()
    previous is MdBlock.Heading -> space.m.value.toInt()
    previous is MdBlock.CodeBlock || next is MdBlock.CodeBlock ||
        previous is MdBlock.Table || next is MdBlock.Table -> space.l.value.toInt()
    previous is MdBlock.ListItem && next is MdBlock.ListItem -> space.compact.value.toInt()
    else -> space.m.value.toInt()
}

internal fun listIndentLevel(indent: Int): Int = indent.coerceIn(0, MAX_LIST_INDENT)

@Composable
private fun MarkdownBlock(block: MdBlock) {
    val body = MaterialTheme.typography.bodyLarge
    val orbit = OrbitTheme.colors
    when (block) {
        is MdBlock.Paragraph -> ReplyText(block.spans, style = body, color = orbit.textReading)
        is MdBlock.Heading -> ReplyText(
            block.spans,
            style = when (block.level) {
                1 -> MaterialTheme.typography.titleLarge
                2 -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.titleSmall
            },
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() }
        )
        is MdBlock.ListItem -> Row(modifier = Modifier.padding(start = OrbitTheme.space.m * listIndentLevel(block.indent))) {
            Text(
                text = block.marker,
                style = body,
                color = orbit.muted,
                modifier = Modifier.widthIn(min = OrbitTheme.space.xl).padding(end = OrbitTheme.space.s)
            )
            ReplyText(block.spans, style = body, color = orbit.textReading, modifier = Modifier.weight(1f))
        }
        // Text with formulas measures itself to its width, which rules out asking for its height first.
        is MdBlock.Quote -> if (block.spans.any { it.math != null }) {
            val bar = orbit.line
            val barWidth = OrbitTheme.space.xxs
            ReplyText(block.spans, style = body, color = orbit.muted, modifier = Modifier
                .drawBehind { drawRect(bar, size = Size(barWidth.toPx(), size.height)) }
                .padding(start = barWidth + OrbitTheme.space.m))
        } else Row(modifier = Modifier.height(IntrinsicSize.Min)) {
            Box(
                modifier = Modifier
                    .width(OrbitTheme.space.xxs)
                    .fillMaxHeight()
                    .background(orbit.line)
            )
            Spacer(Modifier.width(OrbitTheme.space.m))
            ReplyText(block.spans, style = body, color = orbit.muted, modifier = Modifier.weight(1f))
        }
        is MdBlock.CodeBlock -> CodeBlockView(block)
        MdBlock.Rule -> HorizontalDivider(thickness = 1.dp, color = orbit.line)
        is MdBlock.Table -> TableView(block)
        is MdBlock.Math -> if (block.latex == null) {
            Text(block.source, style = OrbitCodeStyle, color = orbit.muted)
        } else {
            ReplyText(listOf(MdSpan(block.source, math = block.latex, displayMath = true)), style = body, color = orbit.textReading)
        }
    }
}

/**
 * Horizontal rules only, a `surface-2` header row and 10 x 12 cell padding. Scrolls sideways inside the reply when
 * wider than it; each column fits its widest cell (measured, capped).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TableView(table: MdBlock.Table) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val orbit = OrbitTheme.colors
    val cellStyle = MaterialTheme.typography.bodyMedium
    val formulas = rememberFormulas(
        remember(table) { (listOf(table.header) + table.rows).flatten().flatten() }, cellStyle, orbit.text)
    val widths = remember(table, cellStyle, density, formulas) {
        val sample = listOf(table.header) + table.rows.take(MEASURED_TABLE_ROWS)
        table.align.indices.map { c ->
            val widest = sample.withIndex().maxOf { (r, row) ->
                val text = row.getOrNull(c).orEmpty().joinToString("") { it.text }
                val style = if (r == 0) cellStyle.copy(fontWeight = FontWeight.SemiBold) else cellStyle
                measurer.measure(text, style, maxLines = 1, softWrap = false).size.width
            }
            val plain = tableColumnWidthDp(with(density) { widest.toDp() }.value, density.fontScale).dp
            val formula = (listOf(table.header) + table.rows).maxOf { row ->
                row.getOrNull(c).orEmpty().maxOfOrNull { span -> formulas[span]?.width ?: 0f } ?: 0f
            }
            if (formula == 0f) plain else maxOf(plain, with(density) { formula.toDp() } + tableSpacing.m * 2 + 1.dp)
        }
    }
    val still = LocalStillPicture.current
    // In a picture, columns narrow until their longest word just fits. A formula can't wrap, so those tables only shrink.
    val narrowest = remember(widths, still, formulas) {
        if (!still || formulas.isNotEmpty()) widths else {
            val rows = listOf(table.header) + table.rows.take(MEASURED_TABLE_ROWS)
            widths.mapIndexed { c, natural ->
                val word = rows.withIndex().maxOf { (r, row) ->
                    val style = if (r == 0) cellStyle.copy(fontWeight = FontWeight.SemiBold) else cellStyle
                    row.getOrNull(c).orEmpty().joinToString("") { it.text }.split(' ').maxOf { word ->
                        measurer.measure(word, style, maxLines = 1, softWrap = false).size.width
                    }
                }
                minOf(natural, with(density) { word.toDp() } + tableSpacing.m * 2 + 1.dp)
            }
        }
    }
    val naturalWidth = widths.fold(0.dp) { a, b -> a + b }
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val tableCopied = rememberCopyMark()
    val csvCopied = rememberCopyMark()
    fun copy(label: String, text: String) {
        (if (label == "CSV") csvCopied else tableCopied).after(copyOrbitText(context, label, text, haptics))
    }
    val space = OrbitTheme.space
    Column {
        Surface(shape = OrbitTheme.shapes.m, border = BorderStroke(1.dp, orbit.line),
            color = orbit.bg, contentColor = orbit.text, modifier = Modifier.fillMaxWidth()) {
            BoxWithConstraints {
                // A narrow table fills the card (columns grow in proportion) so the header shade and rules run edge
                // to edge instead of stopping halfway; a wide one keeps its measured widths and scrolls sideways.
                val stretch = if (naturalWidth < maxWidth && naturalWidth > 0.dp) maxWidth / naturalWidth else 1f
                val shown = if (stretch > 1f) widths.map { it * stretch } else squeezedColumns(widths, narrowest, maxWidth)
                val tableWidth = if (stretch > 1f) maxWidth else shown.fold(0.dp) { a, b -> a + b }
                Column(modifier = if (still) Modifier.shrinkToFit() else Modifier.horizontalScroll(rememberScrollState())) {
                    TableRow(table.header, table.align, shown, header = true, width = tableWidth)
                    for (row in table.rows) {
                        HorizontalDivider(thickness = 1.dp, color = orbit.line, modifier = Modifier.width(tableWidth))
                        TableRow(row, table.align, shown, header = false, width = tableWidth)
                    }
                }
            }
        }
        // Wrap at large font sizes instead of squeezing or clipping the copy actions.
        if (!still) FlowRow(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            TextButton(
                onClick = { copy("Table", TableCsv.toTsv(table)) },
                colors = quietActionColors(),
                contentPadding = PaddingValues(horizontal = space.s),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            ) {
                Icon(if (tableCopied.on) OrbitIcons.Check else OrbitIcons.Copy, contentDescription = null, modifier = Modifier.size(OrbitTheme.icon.s))
                Spacer(Modifier.width(OrbitTheme.space.xs))
                Text(stringResource(if (tableCopied.on) R.string.reply_code_copied else R.string.reply_table_copy), style = MaterialTheme.typography.labelMedium)
            }
            TextButton(
                onClick = { copy("CSV", TableCsv.toCsv(table)) },
                colors = quietActionColors(),
                contentPadding = PaddingValues(horizontal = space.s),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            ) {
                if (csvCopied.on) {
                    Icon(OrbitIcons.Check, contentDescription = null, modifier = Modifier.size(OrbitTheme.icon.s))
                    Spacer(Modifier.width(OrbitTheme.space.xs))
                }
                Text(stringResource(if (csvCopied.on) R.string.reply_code_copied else R.string.reply_csv_copy), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private const val MAX_LIST_INDENT = 4
private const val MEASURED_TABLE_ROWS = 100
private val tableSpacing = OrbitSpacing()
private const val TABLE_MIN_COL_DP = 24f
private const val TABLE_MAX_COL_DP = 220f

/** Takes what [room] lacks from the columns that can give, in proportion, and none below its [narrowest]. */
internal fun squeezedColumns(widths: List<Dp>, narrowest: List<Dp>, room: Dp): List<Dp> {
    val missing = widths.fold(0.dp) { a, b -> a + b } - room
    val spare = widths.zip(narrowest) { width, least -> width - least }
    val total = spare.fold(0.dp) { a, b -> a + b }
    if (missing <= 0.dp || total <= 0.dp) return widths
    val share = (missing / total).coerceAtMost(1f)
    return widths.zip(spare) { width, extra -> width - extra * share }
}

internal fun tableColumnWidthDp(measuredWidthDp: Float, fontScale: Float): Float {
    val scale = fontScale.coerceAtLeast(1f)
    val minContent = (TABLE_MIN_COL_DP * scale).coerceAtMost(TABLE_MAX_COL_DP)
    val maxContent = TABLE_MAX_COL_DP * scale.coerceAtMost(1.5f)
    return measuredWidthDp.coerceIn(minContent, maxContent) + (tableSpacing.m.value * 2)
}

@Composable
private fun TableRow(cells: List<List<MdSpan>>, align: List<MdAlign>, widths: List<Dp>, header: Boolean, width: Dp) {
    Row(
        modifier = Modifier.width(width).then(if (header) Modifier.background(OrbitTheme.colors.surface2) else Modifier)
    ) {
        cells.forEachIndexed { c, spans ->
            ReplyText(
                spans,
                // The column is already as wide as its widest formula.
                breakOut = false,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (header) FontWeight.SemiBold else null,
                textAlign = when (align.getOrElse(c) { MdAlign.START }) {
                    MdAlign.START -> TextAlign.Start
                    MdAlign.CENTER -> TextAlign.Center
                    MdAlign.END -> TextAlign.End
                },
                modifier = Modifier
                    .width(widths.getOrElse(c) { (TABLE_MIN_COL_DP + tableSpacing.m.value * 2).dp })
                    .padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.s)
            )
        }
    }
}

internal const val MAX_HIGHLIGHT_CHARS = 20_000

internal fun shouldHighlightCode(code: String, closed: Boolean): Boolean =
    closed && code.isNotEmpty() && code.length <= MAX_HIGHLIGHT_CHARS

/** Brackets, commas and operators outside strings, comments and the other tokens. Neighbours share one run. */
internal fun punctuationRuns(code: String, tokens: List<CodeToken>): List<IntRange> {
    val taken = BooleanArray(code.length)
    for (token in tokens) if (token.kind != CodeTokenKind.PLAIN) {
        for (at in token.start.coerceAtLeast(0) until token.end.coerceAtMost(code.length)) taken[at] = true
    }
    val runs = mutableListOf<IntRange>()
    var at = 0
    while (at < code.length) {
        val start = at
        while (at < code.length && !taken[at] && code[at] in PUNCTUATION) at++
        if (at > start) runs += start until at else at++
    }
    return runs
}

private const val PUNCTUATION = "()[]{}<>.,;:=+-*/%&|!?^~"

/** How long the colours of code that is still being written may lag behind its words. */
internal const val OPEN_CODE_COLOURS_MS = 150L

/**
 * Colours for a code block that is still being written. Reading all of it for every word would hold up the screen, so
 * the colours already worked out stay on the code they belong to and the newest words wait for the next turn.
 */
internal class OpenCodeColours(private val clock: () -> Long, private val colour: (String) -> AnnotatedString) {
    private var done = AnnotatedString("")
    private var doneAt: Long? = null

    fun show(code: String): AnnotatedString {
        if (code.isEmpty() || code.length > MAX_HIGHLIGHT_CHARS) return AnnotatedString(code)
        val now = clock()
        val last = doneAt
        if (last == null || now - last >= OPEN_CODE_COLOURS_MS || now < last) {
            done = colour(code)
            doneAt = now
        }
        return when {
            done.text == code -> done
            code.startsWith(done.text) -> AnnotatedString(code, done.spanStyles)
            else -> AnnotatedString(code)
        }
    }
}

private fun highlight(code: String, language: String, palette: CodePalette): AnnotatedString {
    val tokens = runCatching { CodeHighlighter.tokenize(code, language) }.getOrDefault(emptyList())
    if (tokens.isEmpty()) return AnnotatedString(code)
    return buildAnnotatedString {
        append(code)
        for (token in tokens) {
            val start = token.start.coerceIn(0, code.length)
            val end = token.end.coerceIn(start, code.length)
            if (start == end) continue
            val style = when (token.kind) {
                CodeTokenKind.KEYWORD -> SpanStyle(color = palette.keyword, fontWeight = FontWeight.Medium)
                CodeTokenKind.STRING -> SpanStyle(color = palette.string)
                CodeTokenKind.COMMENT -> SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic)
                CodeTokenKind.NUMBER -> SpanStyle(color = palette.number)
                CodeTokenKind.PLAIN -> null
            }
            if (style != null) addStyle(style, start, end)
        }
        for (run in punctuationRuns(code, tokens)) addStyle(SpanStyle(color = palette.punctuation), run.first, run.last + 1)
    }
}

@OptIn(ExperimentalLayoutApi::class)
/** [name] stands in the header instead of the language or the visual's own title. */
@Composable
internal fun CodeBlockView(block: MdBlock.CodeBlock, name: String? = null) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val orbit = OrbitTheme.colors
    val background = orbit.code
    val palette = remember(orbit) { codePaletteFor(orbit) }
    val open = remember(block.language, palette) {
        OpenCodeColours(android.os.SystemClock::uptimeMillis) { highlight(it, block.language, palette) }
    }
    val highlighted = remember(block.code, block.language, block.closed, palette) {
        if (shouldHighlightCode(block.code, block.closed)) {
            highlight(block.code, block.language, palette)
        } else if (!block.closed) {
            open.show(block.code)
        } else {
            AnnotatedString(block.code)
        }
    }
    val diagram = rememberDiagram(block)
    val visual = remember(block) { VisualSource.fence(block) }
    val still = LocalStillPicture.current
    var showSource by rememberSaveable { mutableStateOf(false) }
    var showLarge by rememberSaveable { mutableStateOf(false) }
    if (diagram != null && showLarge) DiagramViewer(diagram, onClose = { showLarge = false })
    val scope = rememberCoroutineScope()
    var pendingExport by remember { mutableStateOf<CodeExportSnapshot?>(null) }
    var saving by remember { mutableStateOf(false) }
    val savedMessage = stringResource(R.string.reply_code_saved)
    val failedMessage = stringResource(R.string.reply_code_save_failed)
    // The picker can outlive a change of message version. Snapshot the exact bytes at the tap,
    // and fail closed if the composable was destroyed instead of exporting the wrong reply.
    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val snapshot = pendingExport
        pendingExport = null
        if (uri != null) {
            if (snapshot == null) {
                OrbitNotices.show(failedMessage)
            } else {
                saving = true
                scope.launch {
                    try {
                        val saved = withContext(Dispatchers.IO) {
                            runCatching {
                                context.contentResolver.openOutputStream(uri, "wt")?.use {
                                    it.write(snapshot.code.toByteArray(Charsets.UTF_8))
                                } ?: error("no stream")
                            }.isSuccess
                        }
                        OrbitNotices.show(if (saved) savedMessage else failedMessage)
                    } finally {
                        saving = false
                    }
                }
            }
        }
    }
    // "Copy" reads "Copied" for 1.5 s after a tap (docs/ORBIT_DESIGN.md, "Code block").
    val copyMark = rememberCopyMark()
    val copied = copyMark.on
    Surface(
        color = background,
        contentColor = orbit.text,
        shape = OrbitTheme.shapes.l,
        border = BorderStroke(1.dp, orbit.line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            val space = OrbitTheme.space
            val codeLabel = if (visual != null) name ?: visual.title ?: stringResource(R.string.visual_label)
                else if (diagram != null) stringResource(diagram.kind.label())
                else block.language.ifBlank { stringResource(R.string.reply_code_label) }
            val onCopy: () -> Unit = {
                copyMark.after(copyOrbitText(context, "Pagoda code", block.code, haptics))
            }
            val onSave: () -> Unit = {
                val snapshot = CodeExportSnapshot.capture(block)
                if (snapshot != null && !saving && pendingExport == null) {
                    pendingExport = snapshot
                    try {
                        saveLauncher.launch(snapshot.fileName)
                    } catch (_: android.content.ActivityNotFoundException) {
                        pendingExport = null
                        OrbitNotices.show(failedMessage)
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(start = space.l, end = space.xs)) {
                val stacked = ReplyLayoutPolicy.stackHeader(maxWidth.value, LocalDensity.current.fontScale)
                val label: @Composable (Modifier) -> Unit = { modifier ->
                    Text(codeLabel, style = MaterialTheme.typography.labelMedium,
                        fontFamily = OrbitFonts.Mono, color = orbit.muted,
                        modifier = modifier)
                }
                val actions: @Composable () -> Unit = {
                    if (!still && (diagram != null || visual != null)) {
                        TextButton(onClick = { showSource = !showSource }, colors = quietActionColors(),
                            contentPadding = PaddingValues(horizontal = space.s)) {
                            Text(stringResource(if (!showSource) R.string.diagram_show_source else if (visual != null) R.string.visual_show else R.string.diagram_show),
                                style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    if (!still) CodeHeaderActions(copied, block.closed && block.code.isNotBlank(),
                        saveEnabled = !saving && pendingExport == null, onCopy = onCopy, onSave = onSave)
                }
                if (stacked) {
                    Column(Modifier.fillMaxWidth().padding(top = space.s, bottom = if (still) space.s else 0.dp)) {
                        label(Modifier.fillMaxWidth())
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { actions() }
                    }
                } else {
                    Row(Modifier.fillMaxWidth().heightIn(min = space.touch), verticalAlignment = Alignment.CenterVertically) {
                        label(Modifier.weight(1f))
                        actions()
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = orbit.line)
            val codeScroll = rememberScrollState()
            val inset = Modifier.padding(horizontal = OrbitTheme.space.l, vertical = OrbitTheme.space.m)
            val frame = if (still) inset else Modifier
                .horizontalScroll(codeScroll)
                // A soft edge hints that the code runs on past the right side, and only while it can.
                .drawWithContent {
                    drawContent()
                    if (codeScroll.canScrollForward) {
                        val fade = 24.dp.toPx()
                        drawRect(
                            brush = Brush.horizontalGradient(listOf(Color.Transparent, background)),
                            topLeft = Offset(size.width - fade, 0f),
                            size = Size(fade, size.height)
                        )
                    }
                }
                .then(inset)
            if (visual != null && !showSource && !still) VisualView(visual)
            else if (diagram != null && !showSource) {
                BoxWithConstraints { DiagramImage(diagram, maxWidth - space.l * 2,
                    if (still) inset.then(Modifier.shrinkToFit()) else frame, onOpen = if (still) null else ({ showLarge = true })) }
            }
            else Text(text = highlighted, style = OrbitCodeStyle, color = orbit.text, softWrap = still, modifier = frame)
        }
    }
}

@Composable
private fun CodeHeaderActions(
    copied: Boolean,
    canSave: Boolean,
    saveEnabled: Boolean,
    onCopy: () -> Unit,
    onSave: () -> Unit
) {
    val space = OrbitTheme.space
    TextButton(onClick = onCopy, colors = quietActionColors(), contentPadding = PaddingValues(horizontal = space.s),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Icon(if (copied) OrbitIcons.Check else OrbitIcons.Copy,
            contentDescription = null, modifier = Modifier.size(OrbitTheme.icon.s))
        Spacer(Modifier.width(space.xs))
        Text(stringResource(if (copied) R.string.reply_code_copied else R.string.reply_code_copy),
            style = MaterialTheme.typography.labelMedium)
    }
    if (canSave) {
        TextButton(onClick = onSave, enabled = saveEnabled, colors = quietActionColors(), contentPadding = PaddingValues(horizontal = space.s)) {
            Text(stringResource(R.string.reply_code_save), style = MaterialTheme.typography.labelMedium)
        }
    }
}

/**
 * Copy, Save and the table actions sit beside the answer, so they use the muted text colour instead of the accent:
 * the reply stays the loudest thing in the bubble, as in other chat apps. They still read as buttons by their icon,
 * ripple and 48 dp touch target.
 */
@Composable
private fun quietActionColors() = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = OrbitTheme.colors.muted)

@Composable
private fun rememberAnnotated(spans: List<MdSpan>, drawn: Set<String> = emptySet()): AnnotatedString {
    val codeBackground = OrbitTheme.colors.code
    val linkColor = OrbitTheme.colors.accent
    val photos = LocalPhotoLinks.current
    val onLink = LocalLinkTap.current
    return remember(spans, codeBackground, linkColor, photos, onLink, drawn) {
        spansToAnnotated(spans, codeBackground, linkColor, photos, drawn, onLink)
    }
}

/**
 * Reply text. Formulas in it are drawn; everything that reads the text, such as copy and TalkBack, gets their source.
 * With [breakOut], displayed formulas and ones wider than the line get a row of their own that scrolls sideways.
 */
@Composable
private fun ReplyText(
    spans: List<MdSpan>, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null, textAlign: TextAlign? = null, breakOut: Boolean = true
) {
    if (spans.none { it.math != null }) {
        Text(text = rememberAnnotated(spans), style = style, modifier = modifier, color = color,
            fontWeight = fontWeight, textAlign = textAlign)
        return
    }
    val formulas = rememberFormulas(spans, style, color.takeOrElse { LocalContentColor.current })
    if (!breakOut) {
        FormulaLine(spans, formulas, style, modifier, color, fontWeight, textAlign)
        return
    }
    BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        val rows = remember(spans, formulas, room) { formulaRows(spans) { (formulas[it]?.width ?: 0f) > room } }
        Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
            for (row in rows) {
                val alone = row.formula
                if (alone == null || formulas[alone] == null) {
                    FormulaLine(row.spans, formulas, style, Modifier, color, fontWeight, textAlign)
                } else {
                    val scroll = rememberScrollState()
                    val fit = if (LocalStillPicture.current) Modifier.shrinkToFit() else Modifier.fadingEnd(scroll).horizontalScroll(scroll)
                    FormulaLine(row.spans, formulas, style, Modifier.fillMaxWidth().then(fit),
                        color, fontWeight, if (alone.displayMath) TextAlign.Center else textAlign, softWrap = false)
                }
            }
        }
    }
}

/** Fades the right edge while there is more to scroll to, on any background. */
private fun Modifier.fadingEnd(scroll: ScrollState): Modifier =
    graphicsLayer { compositingStrategy = if (scroll.canScrollForward) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
        .drawWithContent {
            drawContent()
            if (scroll.canScrollForward) {
                val from = size.width - 24.dp.toPx()
                drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), from, size.width), blendMode = BlendMode.DstIn)
            }
        }

@Composable
private fun FormulaLine(
    spans: List<MdSpan>, formulas: Map<MdSpan, MathDrawing>, style: TextStyle, modifier: Modifier, color: Color,
    fontWeight: FontWeight?, textAlign: TextAlign?, softWrap: Boolean = true
) {
    val content = rememberFormulaContent(spans, formulas, style)
    Text(text = rememberAnnotated(spans, content.keys), style = style.growingLines(), modifier = modifier, color = color,
        fontWeight = fontWeight, textAlign = textAlign, softWrap = softWrap, inlineContent = content)
}

internal fun copyOrbitText(context: Context, label: String, text: String, haptics: HapticFeedback): Boolean =
    runCatching {
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }.onSuccess { haptics.lightTick() }.isSuccess

internal fun isSafeLinkUrl(url: String?): Boolean {
    val trimmed = url?.trim() ?: return false
    if (trimmed.isEmpty() || trimmed.any { it.isISOControl() || it.isWhitespace() }) return false
    val lower = trimmed.lowercase()
    return (lower.startsWith("https://") && trimmed.length > "https://".length) ||
        (lower.startsWith("http://") && trimmed.length > "http://".length) ||
        (lower.startsWith("mailto:") && trimmed.length > "mailto:".length)
}

internal fun spansToAnnotated(
    spans: List<MdSpan>, codeBackground: Color, linkColor: Color, photos: PhotoLinks?,
    drawn: Set<String> = emptySet(), onLink: ((String) -> Unit)? = null
): AnnotatedString =
    buildAnnotatedString {
        val links = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
        spans.forEachIndexed { index, span ->
            val formula = formulaId(index).takeIf { it in drawn }
            val add = { if (formula != null) appendInlineContent(formula, span.text) else append(span.text) }
            val style = SpanStyle(
                fontWeight = if (span.bold) FontWeight.Bold else null,
                fontStyle = if (span.italic) FontStyle.Italic else null,
                fontFamily = if (span.code) OrbitFonts.Mono else null,
                // Inline code at 0.92 em on the `code` fill. Spans can't take a radius or padding, so the fill is square.
                fontSize = if (span.code) 0.92.em else TextUnit.Unspecified,
                background = if (span.code) codeBackground else Color.Unspecified
            )
            val url = span.url?.trim()
            // A model-supplied destination must never replace the local action for a photo label.
            if (isSafeLinkUrl(url) && !(photos != null && hasPhotoLabel(span.text))) {
                // The spec underlines links on hover only. A phone has no hover, so links keep the underline: color
                // alone would be the only cue that the text is a link.
                val target = url!!
                withLink(LinkAnnotation.Url(target, links, onLink?.takeUnless { linkNamesItsTarget(span.text, target) }?.let { ask -> LinkInteractionListener { ask(target) } })) {
                    withStyle(style) { add() }
                }
            } else {
                withStyle(style) { add() }
            }
        }
        if (photos != null) linkPhotos(spans, photos, links)
    }
