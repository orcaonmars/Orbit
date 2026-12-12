package com.hydrogen.ai.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.hydrogen.ai.R

/**
 * Orbit's typefaces, all bundled under the SIL Open Font License (licenses in assets/licenses).
 *
 * - [Sans]: Geist, for every UI and reply style.
 * - [Mono]: Geist Mono, for code, keys and other exact text.
 * - [Serif]: Instrument Serif, for the empty-chat greeting only.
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
        Font(R.font.instrument_serif_regular, FontWeight.Normal)
    )

    @OptIn(ExperimentalTextApi::class)
    private fun variableWeight(resId: Int, weight: FontWeight, axis: Int): Font =
        Font(resId, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(axis)))
}
