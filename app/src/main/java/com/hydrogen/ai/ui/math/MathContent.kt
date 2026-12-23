package com.hydrogen.ai.ui.math

import android.content.Context
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import com.hydrogen.ai.model.MathParser
import com.hydrogen.ai.model.MdSpan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Drawn formulas, kept so that scrolling back or a new streamed word costs nothing. A formula that can't be drawn is
 * remembered too, and its source is shown.
 */
internal object MathDrawings {
    data class Key(val latex: String, val display: Boolean, val em: Float, val color: Int)
    class Result(val drawing: MathDrawing?)

    private const val KEPT = 400

    /** One formula may take this long before its source is shown instead. */
    private const val TIME_LIMIT_NANOS = 400_000_000L

    /** Drawing on the main thread stops after this much work in one [WINDOW_NANOS] and goes on in the background. */
    internal var mainThreadNanos = 6_000_000L
    private const val WINDOW_NANOS = 100_000_000L

    private val results = LruCache<Key, Result>(KEPT)
    @Volatile private var faces: MathTypefaces? = null
    private var windowStart = 0L
    private var spent = 0L

    fun cached(key: Key): Result? = results.get(key)

    /** The formula at once when it is known or there is time left for it, else null: call [draw] off the main thread. */
    fun now(context: Context, key: Key): Result? {
        cached(key)?.let { return it }
        val start = System.nanoTime()
        if (start - windowStart > WINDOW_NANOS) {
            windowStart = start
            spent = 0
        }
        if (spent > mainThreadNanos) return null
        return draw(context, key).also { spent += System.nanoTime() - start }
    }

    fun draw(context: Context, key: Key): Result {
        cached(key)?.let { return it }
        val drawing = try {
            MathParser.parse(key.latex)?.let { node ->
                val fonts = faces ?: MathTypefaces(context.applicationContext.assets).also { faces = it }
                MathLayout(fonts, key.color, System.nanoTime() + TIME_LIMIT_NANOS).draw(node, key.display, key.em)
            }
        } catch (_: RuntimeException) {
            // Too large, too slow or a font that won't load: one formula never takes the reply with it.
            null
        }
        return Result(drawing).also { results.put(key, it) }
    }
}

/** Math letters are small for their size, so they are set a little larger than the text around them. */
internal const val MATH_SCALE = 1.12f

/** The drawings for the formulas in [spans]. One that is missing is shown as its source. */
@Composable
internal fun rememberFormulas(spans: List<MdSpan>, style: TextStyle, color: Color): Map<MdSpan, MathDrawing> {
    val wanted = remember(spans) { spans.filter { it.math != null }.distinct() }
    if (wanted.isEmpty()) return emptyMap()
    val context = LocalContext.current
    val em = with(LocalDensity.current) { style.fontSize.toPx() } * MATH_SCALE
    val ink = color.toArgb()
    val keys = remember(wanted, em, ink) { wanted.associateWith { MathDrawings.Key(it.math!!, it.displayMath, em, ink) } }
    val first = remember(keys) { keys.mapValues { (_, key) -> MathDrawings.now(context, key) } }
    var results by remember(keys) { mutableStateOf(first) }
    if (first.values.any { it == null }) {
        LaunchedEffect(keys) {
            results = withContext(Dispatchers.Default) { keys.mapValues { (_, key) -> MathDrawings.draw(context, key) } }
        }
    }
    return remember(results) {
        buildMap { for ((span, result) in results) result?.drawing?.let { put(span, it) } }
    }
}

internal fun formulaId(index: Int) = "formula-$index"

/** The drawings as inline content for a text built from [spans], each on the line's baseline. */
@Composable
internal fun rememberFormulaContent(
    spans: List<MdSpan>, formulas: Map<MdSpan, MathDrawing>, style: TextStyle
): Map<String, InlineTextContent> {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(spans, formulas, style, density) {
        val fontSize = with(density) { style.fontSize.toPx() }
        // Inline content can be centred on the letters but not hung from the baseline, so find that centre.
        val letters = measurer.measure("x", style.copy(lineHeight = TextUnit.Unspecified))
        val center = letters.firstBaseline - letters.size.height / 2f
        buildMap {
            spans.forEachIndexed { index, span ->
                val drawing = formulas[span] ?: return@forEachIndexed
                val half = maxOf(drawing.ascent - center, drawing.descent + center)
                val placeholder = Placeholder((drawing.width / fontSize).em, (2 * half / fontSize).em, PlaceholderVerticalAlign.TextCenter)
                put(formulaId(index), InlineTextContent(placeholder) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawIntoCanvas { canvas ->
                            val native = canvas.nativeCanvas
                            val saved = native.save()
                            native.translate(0f, size.height / 2 + center - drawing.ascent)
                            native.drawPicture(drawing.picture)
                            native.restoreToCount(saved)
                        }
                    }
                })
            }
        }
    }
}

/** Lines keep their height unless a tall formula needs more. */
internal fun TextStyle.growingLines(): TextStyle {
    val now = lineHeightStyle ?: LineHeightStyle.Default
    return copy(lineHeightStyle = LineHeightStyle(now.alignment, now.trim, LineHeightStyle.Mode.Minimum))
}

/** One row of a paragraph: running text, or a [formula] that stands alone, with any full stop that follows it. */
internal class FormulaRow(val spans: List<MdSpan>, val formula: MdSpan?)

/** Splits [spans] so that displayed formulas and those [tooWide] for the line stand alone. */
internal fun formulaRows(spans: List<MdSpan>, tooWide: (MdSpan) -> Boolean): List<FormulaRow> {
    val rows = mutableListOf<FormulaRow>()
    var text = mutableListOf<MdSpan>()
    fun flush() {
        if (text.any { it.text.isNotBlank() }) {
            // A comma or full stop stays with the formula it follows instead of starting the next line.
            val before = rows.lastOrNull()
            val mark = text[0].text.take(1)
            if (before?.formula != null && text[0].math == null && mark.isNotEmpty() && mark in ".,;:!?。，；：！？") {
                rows[rows.lastIndex] = FormulaRow(before.spans + text[0].copy(text = mark), before.formula)
                text[0] = text[0].let { it.copy(text = it.text.drop(1)) }
            }
            text[0] = text[0].let { it.copy(text = it.text.trimStart()) }
            text[text.lastIndex] = text.last().let { it.copy(text = it.text.trimEnd()) }
            if (text.any { it.text.isNotEmpty() }) rows += FormulaRow(text, null)
        }
        text = mutableListOf()
    }
    if (spans.none { it.math != null && (it.displayMath || tooWide(it)) }) return listOf(FormulaRow(spans, null))
    for (span in spans) {
        if (span.math != null && (span.displayMath || tooWide(span))) {
            flush()
            rows += FormulaRow(listOf(span), span)
        } else {
            text += span
        }
    }
    flush()
    return rows
}
