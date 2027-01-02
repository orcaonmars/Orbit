package com.hydrogen.ai.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.hydrogen.ai.R

/**
 * Pagoda's typefaces, all bundled under the SIL Open Font License (licenses in assets/licenses).
 *
 * - [Sans]: Schibsted Grotesk, for everything people read: titles, controls, captions and body text.
 * - [Mono]: Commit Mono, for code, keys and other exact text. One weight; a bold one is drawn from it.
 *
 * Schibsted Grotesk ships as a variable font. Each weight below pins its axis value, so 400, 500 and 600 render the
 * intended weight on every Android version Pagoda supports (API 26 and up).
 */
object OrbitFonts {
    val Sans: FontFamily = FontFamily(
        variableWeight(R.font.schibsted_grotesk_variable, FontWeight.Normal, 400),
        variableWeight(R.font.schibsted_grotesk_variable, FontWeight.Medium, 500),
        variableWeight(R.font.schibsted_grotesk_variable, FontWeight.SemiBold, 600)
    )

    val Mono: FontFamily = FontFamily(
        Font(R.font.commit_mono_regular, FontWeight.Normal, loadingStrategy = FontLoadingStrategy.OptionalLocal)
    )

    @OptIn(ExperimentalTextApi::class)
    private fun variableWeight(resId: Int, weight: FontWeight, axis: Int): Font =
        // Fall through to the system face on a device that cannot load a variable axis.
        Font(
            resId, weight = weight, loadingStrategy = FontLoadingStrategy.OptionalLocal,
            variationSettings = FontVariation.Settings(FontVariation.weight(axis))
        )
}
