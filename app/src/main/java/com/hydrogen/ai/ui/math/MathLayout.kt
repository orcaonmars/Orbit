package com.hydrogen.ai.ui.math

import android.content.res.AssetManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Picture
import android.graphics.Rect
import android.graphics.Typeface
import com.hydrogen.ai.model.MathFont
import com.hydrogen.ai.model.MathKind
import com.hydrogen.ai.model.MathNode
import com.hydrogen.ai.model.MathNode.ArrowHead
import com.hydrogen.ai.model.MathNode.Decoration
import com.hydrogen.ai.model.MathStyle
import com.hydrogen.ai.model.MdAlign
import java.util.EnumMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A drawn formula. Sizes are in pixels; [ascent] and [descent] are measured from the line the text sits on. */
class MathDrawing(val picture: Picture, val width: Float, val ascent: Float, val descent: Float) {
    val height: Float get() = ascent + descent
}

/** The KaTeX typefaces in `assets/math`, each loaded the first time a formula needs it. */
internal class MathTypefaces(private val assets: AssetManager) {
    private val loaded = HashMap<String, Typeface>()

    @Synchronized
    fun get(file: String): Typeface = loaded.getOrPut(file) { Typeface.createFromAsset(assets, "math/KaTeX_$file.ttf") }
}

/**
 * Lays a [MathNode] out the way TeX does, with the font sizes and distances of its Computer Modern fonts, and records
 * it into a [Picture]. Every node is measured once, so the work grows with the size of the formula, which the parser
 * bounds. [deadlineNanos] ends it early on a phone that is too busy.
 */
internal class MathLayout(
    private val faces: MathTypefaces,
    private val color: Int,
    private val deadlineNanos: Long
) {
    class TooLarge : RuntimeException(null, null, false, false)

    /** Something with a size that can be drawn with its baseline at (x, y). */
    private class Box(val width: Float, val ascent: Float, val descent: Float, val draw: (Canvas, Float, Float, Int) -> Unit) {
        val height get() = ascent + descent
    }

    private class Item(val box: Box, val kind: MathKind?, val spaceAfter: Float = 0f)

    private val paints = EnumMap<MathFont, Paint>(MathFont::class.java)
    private val sized = arrayOfNulls<Paint>(4)
    private val bounds = Rect()

    fun draw(node: MathNode, display: Boolean, em: Float): MathDrawing {
        val box = layout(node, if (display) MathStyle.DISPLAY else MathStyle.TEXT, em)
        if (!(box.width in 0.5f..MAX_EMS * em && box.height in 0.5f..MAX_EMS * em)) throw TooLarge()
        val pad = em * 0.06f
        val picture = Picture()
        val canvas = picture.beginRecording((box.width + 2 * pad).toInt() + 1, (box.height + 2 * pad).toInt() + 1)
        box.draw(canvas, pad, box.ascent + pad, color)
        picture.endRecording()
        return MathDrawing(picture, box.width + 2 * pad, box.ascent + pad, box.descent + pad)
    }

    private fun paint(font: MathFont): Paint = paints.getOrPut(font) {
        newPaint(when (font) {
            MathFont.MAIN -> "Main-Regular"
            MathFont.ITALIC -> "Math-Italic"
            MathFont.BOLD -> "Main-Bold"
            MathFont.BOLD_ITALIC -> "Math-BoldItalic"
            MathFont.MAIN_ITALIC -> "Main-Italic"
            MathFont.AMS -> "AMS-Regular"
            MathFont.CALLIGRAPHIC -> "Caligraphic-Regular"
            MathFont.FRAKTUR -> "Fraktur-Regular"
            MathFont.SCRIPT -> "Script-Regular"
            MathFont.SANS -> "SansSerif-Regular"
            MathFont.MONO -> "Typewriter-Regular"
        })
    }

    /** The larger cuts of delimiters and operators: 1, 2 or 3. */
    private fun sized(step: Int): Paint = sized[step] ?: newPaint("Size$step-Regular").also { sized[step] = it }

    private fun newPaint(file: String) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
        typeface = faces.get(file)
    }

    private fun smaller(style: MathStyle) = when (style) {
        MathStyle.DISPLAY, MathStyle.TEXT -> MathStyle.SCRIPT
        else -> MathStyle.SCRIPT_SCRIPT
    }

    private fun MathStyle.isScript() = this == MathStyle.SCRIPT || this == MathStyle.SCRIPT_SCRIPT

    /** Glyphs of [text] at [size] pixels per em. Height comes from the ink, the advance from the font. */
    private fun glyphs(text: String, paint: Paint, size: Float, struck: Boolean = false): Box {
        paint.textSize = size
        val width = paint.measureText(text)
        paint.getTextBounds(text, 0, text.length, bounds)
        val ascent = -bounds.top.toFloat()
        val descent = bounds.bottom.toFloat()
        return Box(width, ascent, descent) { canvas, x, y, ink ->
            paint.textSize = size
            paint.color = ink
            canvas.drawText(text, x, y, paint)
            if (struck) {
                val middle = y - AXIS * size
                line(canvas, x + width * 0.3f, middle + size * 0.4f, x + width * 0.7f, middle - size * 0.4f, size * RULE * 1.2f, ink)
            }
        }
    }

    private val shape = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun line(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, thickness: Float, ink: Int) {
        shape.style = Paint.Style.STROKE
        shape.strokeWidth = max(thickness, 1f)
        shape.color = ink
        canvas.drawLine(x1, y1, x2, y2, shape)
    }

    private fun path(canvas: Canvas, thickness: Float, ink: Int, build: Path.() -> Unit) {
        shape.style = Paint.Style.STROKE
        shape.strokeWidth = max(thickness, 1f)
        shape.color = ink
        canvas.drawPath(Path().apply(build), shape)
    }

    private fun space(width: Float) = Box(width, 0f, 0f) { _, _, _, _ -> }

    /** Side by side on one baseline. */
    private fun beside(boxes: List<Box>): Box = Box(
        boxes.sumOf { it.width.toDouble() }.toFloat(), boxes.maxOfOrNull { it.ascent } ?: 0f, boxes.maxOfOrNull { it.descent } ?: 0f
    ) { canvas, x, y, ink ->
        var left = x
        for (box in boxes) {
            box.draw(canvas, left, y, ink)
            left += box.width
        }
    }

    /** [box] moved up by [up]. */
    private fun raised(box: Box, up: Float) =
        Box(box.width, box.ascent + up, box.descent - up) { canvas, x, y, ink -> box.draw(canvas, x, y - up, ink) }

    /** [em] is the size of full-size text here; the style makes it smaller. */
    private fun layout(node: MathNode, style: MathStyle, em: Float): Box {
        if (System.nanoTime() > deadlineNanos) throw TooLarge()
        val size = em * style.scale
        return when (node) {
            is MathNode.Symbol -> glyphs(node.text, paint(node.font), size, node.struck)
            is MathNode.Text -> glyphs(node.text, paint(node.font), size)
            is MathNode.Space -> space(node.em * size)
            is MathNode.Operator -> operator(node, style, size)
            is MathNode.Row -> row(node, style, em)
            is MathNode.Kinded -> layout(node.body, style, em)
            is MathNode.Styled -> layout(node.body, node.style, em)
            is MathNode.Colored -> {
                val body = layout(node.body, style, em)
                Box(body.width, body.ascent, body.descent) { canvas, x, y, _ -> body.draw(canvas, x, y, node.color) }
            }
            is MathNode.Scripts -> scripts(node, style, em)
            is MathNode.Fraction -> fraction(node, style, em)
            is MathNode.Root -> root(node, style, em)
            is MathNode.Fenced -> fenced(node, style, em)
            is MathNode.Delimiter -> delimiter(node.text, DELIMITER_HEIGHTS[node.size] * size, size)
            is MathNode.Accent -> accent(node, style, em)
            is MathNode.Decorated -> decorated(node, style, em)
            is MathNode.Stack -> stack(layout(node.base, style, em), node.over, node.under, style, em)
            is MathNode.LongArrow -> longArrow(node, style, em)
            is MathNode.Grid -> grid(node, style, em)
        }
    }

    private fun operator(node: MathNode.Operator, style: MathStyle, size: Float): Box {
        if (node.named) return glyphs(node.text, paint(MathFont.MAIN), size)
        val box = glyphs(node.text, sized(if (style == MathStyle.DISPLAY) 2 else 1), size)
        // Large signs are centred on the line that fractions and minus signs share.
        return raised(box, AXIS * size - (box.ascent - box.descent) / 2)
    }

    private fun kind(node: MathNode): MathKind? = when (node) {
        is MathNode.Symbol -> node.kind
        is MathNode.Operator -> MathKind.OP
        is MathNode.Scripts -> kind(node.base)
        is MathNode.Kinded -> node.kind
        is MathNode.Delimiter -> node.kind
        is MathNode.Stack -> node.kind
        is MathNode.LongArrow -> MathKind.REL
        is MathNode.Fraction, is MathNode.Fenced -> MathKind.INNER
        is MathNode.Space -> null
        is MathNode.Styled -> kind(node.body)
        is MathNode.Colored -> kind(node.body)
        is MathNode.Row -> node.items.firstOrNull()?.let(::kind)
        else -> MathKind.ORD
    }

    private fun row(node: MathNode.Row, style: MathStyle, em: Float): Box {
        val size = em * style.scale
        val kinds = node.items.map(::kind).toMutableList()
        // A sign with nothing to join on one side is a sign, as in "-3" or "(+x)", and gets no space around it.
        var previous: MathKind? = null
        var previousAt = -1
        for (i in kinds.indices) {
            val kind = kinds[i] ?: continue
            if (kind == MathKind.BIN && (previous == null || previous in NOT_BEFORE_BINARY)) kinds[i] = MathKind.ORD
            if (previous == MathKind.BIN && kind in NOT_AFTER_BINARY) kinds[previousAt] = MathKind.ORD
            previous = kinds[i]
            previousAt = i
        }
        if (previous == MathKind.BIN) kinds[previousAt] = MathKind.ORD
        val boxes = mutableListOf<Box>()
        var left: MathKind? = null
        node.items.forEachIndexed { i, item ->
            val kind = kinds[i]
            if (kind != null) {
                left?.let { before -> gap(before, kind, style.isScript()).let { if (it > 0f) boxes += space(it * size) } }
                left = kind
            }
            boxes += layout(item, style, em)
        }
        return beside(boxes)
    }

    /** TeX's table of spaces between neighbours, in em. */
    private fun gap(left: MathKind, right: MathKind, script: Boolean): Float {
        val thin = 0.1667f
        if ((left == MathKind.OP && right in setOf(MathKind.ORD, MathKind.OP)) || (left == MathKind.ORD && right == MathKind.OP) ||
            (left == MathKind.CLOSE && right == MathKind.OP) || (left == MathKind.INNER && right == MathKind.OP)) return thin
        if (script) return 0f
        return when {
            left == MathKind.REL && right == MathKind.REL -> 0f
            left == MathKind.REL -> if (right == MathKind.CLOSE || right == MathKind.PUNCT) 0f else 0.2778f
            right == MathKind.REL -> if (left == MathKind.OPEN || left == MathKind.PUNCT) 0f else 0.2778f
            left == MathKind.BIN || right == MathKind.BIN -> 0.2222f
            left == MathKind.PUNCT -> thin
            left == MathKind.INNER && right !in setOf(MathKind.CLOSE) -> thin
            right == MathKind.INNER && left !in setOf(MathKind.OPEN) -> thin
            else -> 0f
        }
    }

    private fun scripts(node: MathNode.Scripts, style: MathStyle, em: Float): Box {
        val base = node.base
        if (base is MathNode.Operator && base.limits && style == MathStyle.DISPLAY) {
            return stack(layout(base, style, em), node.sup, node.sub, style, em)
        }
        val size = em * style.scale
        val body = layout(base, style, em)
        val small = smaller(style)
        val sup = node.sup?.let { layout(it, small, em) }
        val sub = node.sub?.let { layout(it, small, em) }
        val simple = base is MathNode.Symbol || (base is MathNode.Kinded && base.body is MathNode.Symbol)
        var up = if (style == MathStyle.DISPLAY) 0.413f * size else 0.363f * size
        var down = (if (sup == null) 0.15f else 0.247f) * size
        if (!simple) {
            up = max(up, body.ascent - 0.386f * em * small.scale)
            down = max(down, body.descent + 0.05f * em * small.scale)
        }
        if (sup != null) up = max(up, sup.descent + 0.108f * size)
        if (sub != null) down = max(down, sub.ascent - 0.345f * size)
        if (sup != null && sub != null) {
            val between = (up - sup.descent) - (sub.ascent - down)
            val least = 4 * RULE * size
            if (between < least) down += least - between
        }
        // An integral leans, so its lower limit starts further left than its upper one.
        val lean = if (base is MathNode.Operator && base.text in INTEGRALS) 0.35f * size * (if (style == MathStyle.DISPLAY) 1.2f else 0.6f) else 0f
        val slant = if (base is MathNode.Symbol && base.font == MathFont.ITALIC && base.text[0] in SLANTED) 0.06f * size else 0f
        val tail = max((sup?.width ?: 0f) + slant, (sub?.width ?: 0f) - lean) + 0.05f * size
        return Box(
            body.width + max(tail, 0f), max(body.ascent, sup?.let { it.ascent + up } ?: 0f),
            max(body.descent, sub?.let { it.descent + down } ?: 0f)
        ) { canvas, x, y, ink ->
            body.draw(canvas, x, y, ink)
            sup?.draw?.invoke(canvas, x + body.width + slant, y - up, ink)
            sub?.draw?.invoke(canvas, x + body.width - lean, y + down, ink)
        }
    }

    private fun stack(base: Box, over: MathNode?, under: MathNode?, style: MathStyle, em: Float): Box {
        val size = em * style.scale
        val small = smaller(style)
        val top = over?.let { layout(it, small, em) }
        val bottom = under?.let { layout(it, small, em) }
        val width = maxOf(base.width, top?.width ?: 0f, bottom?.width ?: 0f)
        val up = if (top == null) 0f else base.ascent + max(0.111f * size, 0.2f * size - top.descent) + top.descent
        val down = if (bottom == null) 0f else base.descent + max(0.167f * size, 0.6f * size - bottom.ascent) + bottom.ascent
        return Box(width, if (top == null) base.ascent else up + top.ascent, if (bottom == null) base.descent else down + bottom.descent) {
                canvas, x, y, ink ->
            base.draw(canvas, x + (width - base.width) / 2, y, ink)
            top?.let { it.draw(canvas, x + (width - it.width) / 2, y - up, ink) }
            bottom?.let { it.draw(canvas, x + (width - it.width) / 2, y + down, ink) }
        }
    }

    private fun fraction(node: MathNode.Fraction, outer: MathStyle, em: Float): Box {
        val style = node.style ?: outer
        val inner = when (style) {
            MathStyle.DISPLAY -> MathStyle.TEXT
            else -> smaller(style)
        }
        val size = em * style.scale
        val top = layout(node.top, inner, em)
        val bottom = layout(node.bottom, inner, em)
        val axis = AXIS * size
        val rule = if (node.line) RULE * size else 0f
        val room = (if (style == MathStyle.DISPLAY) 3 * RULE else RULE) * size + (if (node.line) 0f else 0.06f * size)
        val up = max((if (style == MathStyle.DISPLAY) 0.677f else 0.394f) * size, axis + rule / 2 + room + top.descent)
        val down = max((if (style == MathStyle.DISPLAY) 0.686f else 0.345f) * size, bottom.ascent + room + rule / 2 - axis)
        val side = 0.12f * size
        val width = max(top.width, bottom.width) + 2 * side
        val body = Box(width, up + top.ascent, down + bottom.descent) { canvas, x, y, ink ->
            top.draw(canvas, x + (width - top.width) / 2, y - up, ink)
            bottom.draw(canvas, x + (width - bottom.width) / 2, y + down, ink)
            if (node.line) line(canvas, x + side / 2, y - axis, x + width - side / 2, y - axis, rule, ink)
        }
        return if (node.open.isEmpty() && node.close.isEmpty()) body else between(node.open, body, node.close, size)
    }

    private fun root(node: MathNode.Root, style: MathStyle, em: Float): Box {
        val size = em * style.scale
        val body = layout(node.body, style, em)
        val rule = RULE * size
        val room = (if (style == MathStyle.DISPLAY) 0.14f else 0.08f) * size
        val top = max(body.ascent, 0.5f * size) + room + rule
        val bottom = max(body.descent, 0.06f * size) + 0.04f * size
        val sign = 0.75f * size
        val index = node.index?.let { layout(it, MathStyle.SCRIPT_SCRIPT, em) }
        val indexUp = (top + bottom) * 0.55f - bottom
        val lead = index?.let { max(0f, it.width - 0.38f * size) } ?: 0f
        return Box(lead + sign + body.width + 0.08f * size, max(top + rule, index?.let { it.ascent + indexUp } ?: 0f), bottom) { canvas, x, y, ink ->
            val left = x + lead
            index?.draw?.invoke(canvas, left + 0.38f * size - index.width, y - indexUp, ink)
            val knee = y - top + (top + bottom) * 0.55f
            path(canvas, rule, ink) {
                moveTo(left + 0.08f * size, knee + 0.06f * size)
                lineTo(left + 0.2f * size, knee)
                moveTo(left + 0.38f * size, y + bottom)
                lineTo(left + sign - 0.02f * size, y - top + rule / 2)
                lineTo(left + sign + body.width + 0.06f * size, y - top + rule / 2)
            }
            line(canvas, left + 0.19f * size, knee, left + 0.38f * size, y + bottom - rule / 2, rule * 2, ink)
            body.draw(canvas, left + sign, y, ink)
        }
    }

    private fun fenced(node: MathNode.Fenced, style: MathStyle, em: Float): Box {
        val size = em * style.scale
        val parts = node.parts.map { layout(it, style, em) }
        val height = delimiterHeight(parts.maxOf { it.ascent }, parts.maxOf { it.descent }, size)
        val boxes = mutableListOf(delimiter(node.open, height, size))
        parts.forEachIndexed { i, part ->
            boxes += part
            node.middles.getOrNull(i)?.let { boxes += delimiter(it, height, size) }
        }
        boxes += delimiter(node.close, height, size)
        return beside(boxes)
    }

    private fun between(open: String, body: Box, close: String, size: Float): Box {
        val height = delimiterHeight(body.ascent, body.descent, size)
        return beside(listOf(delimiter(open, height, size), body, delimiter(close, height, size)))
    }

    /** TeX's rule: at least 90% of the content, and never more than half an em short of it. */
    private fun delimiterHeight(ascent: Float, descent: Float, size: Float): Float {
        val reach = max(ascent - AXIS * size, descent + AXIS * size)
        return max(2 * reach * 0.901f, 2 * reach - 0.5f * size)
    }

    /** [text] at least [height] tall, centred on the axis: the smallest cut that fits, or the largest one stretched. */
    private fun delimiter(text: String, height: Float, size: Float): Box {
        val axis = AXIS * size
        if (text.isEmpty()) return space(0.12f * size)
        if (text == "|" || text == "‖") {
            val half = max(height, size) / 2
            val step = 0.22f * size
            return Box(if (text == "|") 0.28f * size else 0.5f * size, half + axis, half - axis) { canvas, x, y, ink ->
                line(canvas, x + 0.14f * size, y - axis - half, x + 0.14f * size, y - axis + half, RULE * size, ink)
                if (text == "‖") line(canvas, x + 0.14f * size + step, y - axis - half, x + 0.14f * size + step, y - axis + half, RULE * size, ink)
            }
        }
        var box = glyphs(text, paint(MathFont.MAIN), size)
        for (step in 1..3) {
            if (box.height >= height) break
            box = glyphs(text, sized(step), size)
        }
        val stretch = if (box.height >= height) 1f else height / box.height
        val glyph = box
        val center = (glyph.ascent - glyph.descent) / 2
        val half = glyph.height * stretch / 2
        return Box(glyph.width, half + axis, half - axis) { canvas, x, y, ink ->
            canvas.save()
            canvas.translate(x, y - axis)
            canvas.scale(1f, stretch)
            glyph.draw(canvas, 0f, center, ink)
            canvas.restore()
        }
    }

    private fun accent(node: MathNode.Accent, style: MathStyle, em: Float): Box {
        val size = em * style.scale
        val body = layout(node.body, style, em)
        // Slanted letters lean right at the top, and so does the mark above them.
        val lean = if ((node.body as? MathNode.Symbol)?.font == MathFont.ITALIC) 0.06f * size else 0f
        val lift = max(body.ascent, 0.43f * size)
        if (node.mark == "→") {
            val half = min(0.24f * size, max(body.width / 2, 0.2f * size))
            val top = lift + 0.16f * size
            return Box(body.width, top + 0.1f * size, body.descent) { canvas, x, y, ink ->
                body.draw(canvas, x, y, ink)
                val middle = x + body.width / 2 + lean
                arrow(canvas, middle - half, middle + half, y - top, 0.09f * size, RULE * size, ink, ArrowHead.RIGHT)
            }
        }
        val font = paint(MathFont.MAIN)
        val mark = glyphs(node.mark, font, size)
        font.textSize = size
        font.getTextBounds(node.mark, 0, node.mark.length, bounds)
        val center = bounds.exactCenterX()
        // The marks are drawn in the font above a small letter; lift them by what this body is taller.
        val inkBottom = -mark.descent
        val up = lift + 0.09f * size - inkBottom
        return Box(body.width, max(body.ascent, up + mark.ascent), body.descent) { canvas, x, y, ink ->
            body.draw(canvas, x, y, ink)
            mark.draw(canvas, x + body.width / 2 + lean - center, y - up, ink)
        }
    }

    private fun decorated(node: MathNode.Decorated, style: MathStyle, em: Float): Box {
        val size = em * style.scale
        val body = layout(node.body, style, em)
        val rule = RULE * size
        val clear = 0.12f * size
        val width = body.width
        fun over(extra: Float, mark: (Canvas, Float, Float, Int) -> Unit) =
            Box(width, body.ascent + clear + extra, body.descent) { canvas, x, y, ink ->
                body.draw(canvas, x, y, ink)
                mark(canvas, x, y - body.ascent - clear, ink)
            }
        fun arrowOver(head: ArrowHead) = over(0.2f * size) { canvas, x, y, ink ->
            arrow(canvas, x, x + width, y - 0.1f * size, 0.1f * size, rule, ink, head)
        }
        fun struck(up: Boolean, down: Boolean) = Box(width, body.ascent, body.descent) { canvas, x, y, ink ->
            body.draw(canvas, x, y, ink)
            if (up) line(canvas, x, y + body.descent, x + width, y - body.ascent, rule * 1.3f, ink)
            if (down) line(canvas, x, y - body.ascent, x + width, y + body.descent, rule * 1.3f, ink)
        }
        return when (node.decoration) {
            Decoration.OVERLINE -> over(rule) { canvas, x, y, ink -> line(canvas, x, y, x + width, y, rule, ink) }
            Decoration.UNDERLINE -> Box(width, body.ascent, body.descent + clear + rule) { canvas, x, y, ink ->
                body.draw(canvas, x, y, ink)
                line(canvas, x, y + body.descent + clear, x + width, y + body.descent + clear, rule, ink)
            }
            Decoration.OVER_RIGHT_ARROW -> arrowOver(ArrowHead.RIGHT)
            Decoration.OVER_LEFT_ARROW -> arrowOver(ArrowHead.LEFT)
            Decoration.OVER_BOTH_ARROW -> arrowOver(ArrowHead.BOTH)
            Decoration.OVER_BRACE -> over(0.32f * size) { canvas, x, y, ink -> brace(canvas, x, x + width, y, -0.3f * size, rule, ink) }
            Decoration.UNDER_BRACE -> Box(width, body.ascent, body.descent + clear + 0.32f * size) { canvas, x, y, ink ->
                body.draw(canvas, x, y, ink)
                brace(canvas, x, x + width, y + body.descent + clear, 0.3f * size, rule, ink)
            }
            Decoration.WIDE_HAT -> over(0.2f * size) { canvas, x, y, ink ->
                path(canvas, rule, ink) { moveTo(x, y); lineTo(x + width / 2, y - 0.18f * size); lineTo(x + width, y) }
            }
            Decoration.WIDE_TILDE -> over(0.2f * size) { canvas, x, y, ink ->
                path(canvas, rule, ink) {
                    moveTo(x, y)
                    cubicTo(x + width * 0.35f, y - 0.3f * size, x + width * 0.65f, y + 0.12f * size, x + width, y - 0.15f * size)
                }
            }
            Decoration.BOX -> {
                val pad = 0.3f * size
                Box(width + 2 * pad, body.ascent + pad, body.descent + pad) { canvas, x, y, ink ->
                    body.draw(canvas, x + pad, y, ink)
                    shape.style = Paint.Style.STROKE
                    shape.strokeWidth = max(rule, 1f)
                    shape.color = ink
                    val inset = rule / 2
                    canvas.drawRect(x + inset, y - body.ascent - pad + inset, x + width + 2 * pad - inset, y + body.descent + pad - inset, shape)
                }
            }
            Decoration.STRIKE_UP -> struck(up = true, down = false)
            Decoration.STRIKE_DOWN -> struck(up = false, down = true)
            Decoration.STRIKE_BOTH -> struck(up = true, down = true)
            Decoration.HIDDEN -> Box(width, body.ascent, body.descent) { _, _, _, _ -> }
            Decoration.HIDDEN_WIDTH -> space(width)
            Decoration.HIDDEN_HEIGHT -> Box(0f, body.ascent, body.descent) { _, _, _, _ -> }
        }
    }

    /** A curly brace lying on its side from [x1] to [x2], with its point [reach] away from [y]. */
    private fun brace(canvas: Canvas, x1: Float, x2: Float, y: Float, reach: Float, rule: Float, ink: Int) {
        val middle = (x1 + x2) / 2
        val curl = min(abs(reach), (x2 - x1) / 4)
        val half = y + reach / 2
        path(canvas, rule * 1.3f, ink) {
            moveTo(x1, y)
            quadTo(x1, half, x1 + curl, half)
            lineTo(middle - curl, half)
            quadTo(middle, half, middle, y + reach)
            quadTo(middle, half, middle + curl, half)
            lineTo(x2 - curl, half)
            quadTo(x2, half, x2, y)
        }
    }

    private fun arrow(canvas: Canvas, x1: Float, x2: Float, y: Float, head: Float, rule: Float, ink: Int, kind: ArrowHead) {
        val double = kind == ArrowHead.RIGHT_DOUBLE || kind == ArrowHead.LEFT_DOUBLE || kind == ArrowHead.BOTH_DOUBLE || kind == ArrowHead.NONE_DOUBLE
        val right = kind == ArrowHead.RIGHT || kind == ArrowHead.BOTH || kind == ArrowHead.RIGHT_DOUBLE || kind == ArrowHead.BOTH_DOUBLE ||
            kind == ArrowHead.MAPS_TO
        val left = kind == ArrowHead.LEFT || kind == ArrowHead.BOTH || kind == ArrowHead.LEFT_DOUBLE || kind == ArrowHead.BOTH_DOUBLE
        path(canvas, rule, ink) {
            if (double) {
                val apart = head * 0.55f
                val from = x1 + if (left) apart else 0f
                val to = x2 - if (right) apart else 0f
                moveTo(from, y - apart); lineTo(to, y - apart)
                moveTo(from, y + apart); lineTo(to, y + apart)
            } else {
                moveTo(x1, y); lineTo(x2, y)
            }
            if (right) { moveTo(x2 - head, y - head); quadTo(x2 - head * 0.4f, y - head * 0.2f, x2, y); quadTo(x2 - head * 0.4f, y + head * 0.2f, x2 - head, y + head) }
            if (left) { moveTo(x1 + head, y - head); quadTo(x1 + head * 0.4f, y - head * 0.2f, x1, y); quadTo(x1 + head * 0.4f, y + head * 0.2f, x1 + head, y + head) }
            if (kind == ArrowHead.MAPS_TO) { moveTo(x1, y - head); lineTo(x1, y + head) }
        }
    }

    private fun longArrow(node: MathNode.LongArrow, style: MathStyle, em: Float): Box {
        val size = em * style.scale
        val small = smaller(style)
        val labels = listOfNotNull(node.over, node.under).map { it to layout(it, small, em) }
        val width = max(1.6f * size, (labels.maxOfOrNull { it.second.width } ?: 0f) + 0.8f * size)
        val axis = AXIS * size
        val head = 0.16f * size
        val over = labels.firstOrNull { it.first === node.over }?.second
        val under = labels.lastOrNull { it.first === node.under }?.second
        val up = axis + head + 0.1f * size + (over?.descent ?: 0f)
        val down = head + 0.1f * size - axis + (under?.ascent ?: 0f)
        return Box(width, if (over == null) axis + head else up + over.ascent, if (under == null) max(0f, head - axis) else down + under.descent) {
                canvas, x, y, ink ->
            arrow(canvas, x + 0.05f * size, x + width - 0.05f * size, y - axis, head, RULE * size, ink, node.head)
            over?.let { it.draw(canvas, x + (width - it.width) / 2, y - up, ink) }
            under?.let { it.draw(canvas, x + (width - it.width) / 2, y + down, ink) }
        }
    }

    private fun grid(node: MathNode.Grid, outer: MathStyle, em: Float): Box {
        val style = if (outer.isScript()) outer else node.style
        val size = em * style.scale
        val cells = node.rows.map { row -> row.map { layout(it, style, em) } }
        val columns = cells.maxOf { it.size }
        val widths = FloatArray(columns) { c -> cells.maxOf { it.getOrNull(c)?.width ?: 0f } }
        // In an aligned block the two halves of an equation touch, and pairs of columns stand apart.
        fun gapBefore(c: Int) = when {
            c == 0 -> 0f
            node.loose -> if (c % 2 == 1) 0.2778f * size else 2f * size
            node.bars.contains(c) -> 1.2f * size
            else -> 1f * size
        }
        val lefts = FloatArray(columns)
        var x0 = 0f
        for (c in 0 until columns) {
            x0 += gapBefore(c)
            lefts[c] = x0
            x0 += widths[c]
        }
        val edge = if (node.bars.isNotEmpty() || node.lines.isNotEmpty()) 0.4f * size else 0f
        val width = x0 + 2 * edge
        val lead = (if (node.loose) 0.3f else 0.12f) * size
        val baselines = FloatArray(cells.size)
        val tops = FloatArray(cells.size + 1)
        var y0 = 0f
        cells.forEachIndexed { r, row ->
            tops[r] = y0
            val ascent = max(row.maxOf { it.ascent }, 0.84f * size)
            val descent = max(row.maxOf { it.descent }, 0.36f * size)
            baselines[r] = y0 + ascent + if (r == 0) 0f else lead
            y0 = baselines[r] + descent + (if (r < cells.size - 1) node.gaps.getOrElse(r) { 0f } * size else 0f)
        }
        tops[cells.size] = y0
        val axis = AXIS * size
        val up = y0 / 2 + axis
        val body = Box(width, up, y0 - up) { canvas, x, y, ink ->
            val top = y - up
            cells.forEachIndexed { r, row ->
                row.forEachIndexed { c, cell ->
                    val free = widths[c] - cell.width
                    val shift = when (node.align[c % node.align.size]) {
                        MdAlign.START -> 0f
                        MdAlign.CENTER -> free / 2
                        MdAlign.END -> free
                    }
                    cell.draw(canvas, x + edge + lefts[c] + shift, top + baselines[r], ink)
                }
            }
            for (r in node.lines) if (r <= cells.size) {
                val at = top + tops[r] + if (r in 1 until cells.size) lead / 2 else 0f
                line(canvas, x, at, x + width, at, RULE * size, ink)
            }
            for (c in node.bars) {
                val at = when {
                    c <= 0 -> x
                    c >= columns -> x + width
                    else -> x + edge + lefts[c] - gapBefore(c) / 2
                }
                line(canvas, at, top, at, top + y0, RULE * size, ink)
            }
        }
        return if (node.open.isEmpty() && node.close.isEmpty()) body else between(node.open, body, node.close, size)
    }

    private companion object {
        /** How far above the baseline minus signs and fraction lines sit, and how thick lines are, in em. */
        const val AXIS = 0.25f
        const val RULE = 0.045f
        const val MAX_EMS = 400f
        const val INTEGRALS = "∫∮∬∭"
        const val SLANTED = "fdlVWYTUPFEKHNMXZψβΓ"
        val DELIMITER_HEIGHTS = floatArrayOf(1f, 1.2f, 1.8f, 2.4f, 3f)
        val NOT_BEFORE_BINARY = setOf(MathKind.BIN, MathKind.OP, MathKind.REL, MathKind.OPEN, MathKind.PUNCT)
        val NOT_AFTER_BINARY = setOf(MathKind.REL, MathKind.CLOSE, MathKind.PUNCT)
    }
}
