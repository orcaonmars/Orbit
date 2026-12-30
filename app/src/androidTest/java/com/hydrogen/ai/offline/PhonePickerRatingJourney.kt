package com.hydrogen.ai.offline

import android.content.res.Resources
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.hydrogen.ai.R
import com.hydrogen.ai.SyntheticUi
import java.text.NumberFormat
import java.text.ParsePosition

/** Reads what a person sees in the real installed picker. No mocked ranking or measured speed. */
internal class PhonePickerRatingJourney(
    private val ui: SyntheticUi,
    private val res: Resources,
    private val file: String,
) {
    private fun lines(node: AccessibilityNodeInfo) = sequenceOf(node.text, node.contentDescription)
        .filterNotNull().flatMap { it.toString().lineSequence() }.map { it.trim() }

    private fun visible(name: String, back: Boolean = false, match: (String) -> Boolean) {
        ui.waitFor(name, scroll = !back, scrollBack = back) { node -> lines(node).any(match) }
    }

    private fun selected(choice: Int) {
        val label = res.getString(choice)
        ui.waitFor("selected priority", scrollBack = true) { node ->
            lines(node).any { it == label } &&
                generateSequence(node) { it.parent }.take(5).any { it.isChecked || it.isSelected }
        }
    }

    private fun recommendation(reason: Int) {
        val title = res.getString(R.string.phone_rating_recommended, file)
        visible("recommended installed file", back = true) { it == title }
        visible("recommendation for current preference") { it == res.getString(reason) }
    }

    private fun ratings(measured: Boolean) {
        val formats = listOf(if (measured) R.string.phone_rating_speed else R.string.phone_rating_speed_approx,
            R.string.phone_rating_speed_low)
        val bands = listOf(R.string.phone_rating_fast, R.string.phone_rating_steady, R.string.phone_rating_slow)
        val locale = res.configuration.locales[0]
        val numbers = NumberFormat.getNumberInstance(locale)
        visible("speed with a positive localized words-per-second rate") { line ->
            bands.flatMap { band -> formats.map { res.getString(it, res.getString(band), "NUMBER") } }.any { template ->
                val pattern = template.split("NUMBER")
                if (pattern.size != 2 || !line.startsWith(pattern[0]) || !line.endsWith(pattern[1])) false
                else {
                    val number = line.removePrefix(pattern[0]).removeSuffix(pattern[1])
                    val pos = ParsePosition(0)
                    val value = numbers.parse(number, pos)?.toDouble()
                    value != null && value.isFinite() && value > 0 && pos.index == number.length
                }
            }
        }
        val source = if (measured) R.string.phone_rating_source_measured else R.string.phone_rating_source_estimate
        visible("local speed provenance") { it == res.getString(source) }
        // The finite 5K-parameter F32 fixture is intentionally in the lowest quality band.
        visible("separate quality estimate") { it == res.getString(R.string.phone_rating_quality, 1) }
    }

    fun beforeFirstAnswer(leaveSettings: () -> Unit, captureSettings: () -> Unit) {
        selected(R.string.phone_rating_balanced)
        recommendation(R.string.phone_rating_why_balanced)
        ratings(measured = false)
        ui.click(res.getString(R.string.switcher_manage), scroll = true)
        val compare = res.getString(R.string.phone_model_compare)
        val row = ui.waitFor("compare on-phone models in settings", scroll = true) { node -> lines(node).any { it == compare } }
        val button = generateSequence(row) { it.parent }.first { it.isClickable }
        check(button.isEnabled && button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        selected(R.string.phone_rating_balanced)
        ui.click(res.getString(R.string.phone_rating_fastest), scrollBack = true)
        selected(R.string.phone_rating_fastest)
        recommendation(R.string.phone_rating_why_fast)
        ratings(measured = false)
        captureSettings()
        ui.click(res.getString(R.string.ui_close), scrollBack = true)
        visible("returned to the provider chooser", back = true) { it == res.getString(R.string.ui_choose_a_provider) }
        leaveSettings()
        ui.click(res.getString(R.string.top_bar_choose_model))
        selected(R.string.phone_rating_fastest)
        recommendation(R.string.phone_rating_why_fast)
        for ((choice, why) in listOf(
            R.string.phone_rating_balanced to R.string.phone_rating_why_balanced,
            R.string.phone_rating_quality_first to R.string.phone_rating_why_quality,
        )) {
            ui.click(res.getString(choice), scrollBack = true)
            selected(choice)
            recommendation(why)
        }
        // Leave best quality selected across the real chat and subsequent recreation.
    }

    fun afterReopening(onMeasured: () -> Unit) {
        selected(R.string.phone_rating_quality_first)
        recommendation(R.string.phone_rating_why_quality)
        ratings(measured = true)
        onMeasured()
        ui.click(res.getString(R.string.phone_rating_test_speed_named, file), scroll = true)
        val saved = res.getString(R.string.phone_speed_test_saved)
        val failed = res.getString(R.string.phone_speed_test_empty)
        // UI lookups are short. A genuine offline inference has its own 60 s deadline.
        val deadline = SystemClock.uptimeMillis() + 65_000L
        while (true) {
            val states = ui.nodes().asSequence().flatMap(::lines).filter { it == saved || it == failed }.toSet()
            check(failed !in states) { "The local speed test reported that no measurement was saved" }
            if (saved in states) break
            check(SystemClock.uptimeMillis() < deadline) { "No completion from the local speed test" }
            SystemClock.sleep(100)
        }
        visible("new offline benchmark completed") { it == saved }
        ratings(measured = true)
    }
}
