package com.hydrogen.ai.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.hydrogen.ai.R

/**
 * Orbit's typefaces, all bundled under the SIL Open Font License (licenses in assets/licenses).
 *
 * - [Sans]: Geist, for controls, captions and body text.
 * - [Mono]: Geist Mono, for code, keys and other exact text.
 * - [Serif]: Instrument Serif, for greetings, empty states and large headings.
 *
 * Geist ships as a variable font. Each weight below pins its axis value, so 400, 500 and 600 render the
 * intended weight on every Android version Orbit supports (API 26 and up).
 */
object OrbitFonts {
    val Sans: FontFamily = FontFamily(
        variableWeight(R.font.geist_variable, FontWeight.Normal, 400),
        variableWeight(R.font.geist_variable, FontWeight.Medium, 500),
        variableWeight(R.font.geist_variable, FontWeight.SemiBold, 600)
    )

    val Mono: FontFamily = FontFamily(
        variableWeight(R.font.geist_mono_variable, FontWeight.Normal, 400),
        variableWeight(R.font.geist_mono_variable, FontWeight.Medium, 500)
    )

    val Serif: FontFamily = FontFamily(
        Font(R.font.instrument_serif_regular, loadingStrategy = FontLoadingStrategy.OptionalLocal),
        Font(DeviceFontFamilyName("serif"))
    )

    @OptIn(ExperimentalTextApi::class)
    private fun variableWeight(resId: Int, weight: FontWeight, axis: Int): Font =
        // Fall through to the system face on a device that cannot load a variable axis.
        Font(
            resId, weight = weight, loadingStrategy = FontLoadingStrategy.OptionalLocal,
            variationSettings = FontVariation.Settings(FontVariation.weight(axis))
        )
}
