package com.hydrogen.ai.ui

import android.content.res.Resources
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ModelDisplayName
import com.hydrogen.ai.ui.theme.OrbitFonts
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/**
 * The quiet line under the newest reply: model, tokens, cost and time, "Gemini 2.5 Flash · 7,200 tokens · $0.004 · 3.1 s".
 * It is the one place in the app that joins details with middle dots (docs/ORBIT_DESIGN.md, "Copy").
 */
internal object ReplyTelemetry {
    private const val JOIN = " · "

    /** Null when nothing about the reply was measured, since its header already names the model. */
    fun line(message: ChatMessage, resources: Resources): String? {
        if (message.role != MessageRole.ASSISTANT || message.status != MessageStatus.COMPLETED) return null
        val locale = resources.configuration.locales[0]
        val facts = listOfNotNull(
            tokens(message)?.let { resources.getString(R.string.reply_tokens, NumberFormat.getIntegerInstance(locale).format(it)) },
            cost(message, resources, locale),
            message.replyMs?.let { time(it, resources, locale) }
        )
        if (facts.isEmpty()) return null
        return (listOf(ModelDisplayName.friendly(message.modelId)).filter { message.modelId.isNotBlank() } + facts).joinToString(JOIN)
    }

    /** Every request for this reply, photo reads included. Unknown as soon as one of them did not report its count. */
    private fun tokens(message: ChatMessage): Long? {
        if (message.spend.isEmpty() || message.spend.any { it.input == null || it.output == null }) return null
        return message.spend.sumOf { it.input!!.toLong() + it.output!!.toLong() }
    }

    /** A total only when every request has a cost of the same kind, so a part is never shown as the whole. */
    private fun cost(message: ChatMessage, resources: Resources, locale: Locale): String? {
        val spend = message.spend
        if (spend.isEmpty()) return null
        if (spend.all { it.reportedNanoCredits != null }) {
            return resources.getString(R.string.reply_credits, amount(spend.sumOf { it.reportedNanoCredits!! }, locale))
        }
        if (spend.any { it.estimatedNanoUsd == null || it.reportedNanoCredits != null }) return null
        return "$" + amount(spend.sumOf { it.estimatedNanoUsd!! }, locale)
    }

    /** Cents from one dollar up, two significant digits below it. */
    internal fun amount(nanos: Long, locale: Locale): String {
        val exact = BigDecimal.valueOf(nanos, 9)
        val short = if (exact >= BigDecimal.ONE) exact.setScale(2, RoundingMode.HALF_UP)
            else exact.round(MathContext(2, RoundingMode.HALF_UP)).stripTrailingZeros()
        val digits = short.scale().coerceAtLeast(0)
        return NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = digits
            maximumFractionDigits = digits
        }.format(short)
    }

    private fun time(ms: Long, resources: Resources, locale: Locale): String {
        // Rounded first, so 59.96 seconds is a minute and not "60.0 s".
        val tenths = (ms.coerceAtLeast(0) + 50) / 100
        if (tenths >= 600) {
            val seconds = (tenths + 5) / 10
            return resources.getString(R.string.reply_minutes, (seconds / 60).toInt(), (seconds % 60).toInt())
        }
        val shown = NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 1
            maximumFractionDigits = 1
        }.format(tenths / 10.0)
        return resources.getString(R.string.reply_seconds, shown)
    }
}

@Composable
internal fun ReplyTelemetryLine(message: ChatMessage, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    val line = remember(message, resources) { ReplyTelemetry.line(message, resources) } ?: return
    Text(
        line, modifier,
        style = OrbitTheme.type.bodySmall.copy(fontFamily = OrbitFonts.Mono, fontFeatureSettings = "tnum"),
        color = OrbitTheme.colors.faint
    )
}
