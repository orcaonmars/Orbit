package com.hydrogen.ai.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.hydrogen.ai.model.AccentId
import com.hydrogen.ai.model.ContrastPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every text/background pair the app draws must meet WCAG AA (4.5:1) in Night, Paper and Midnight with each of
 * the five accents (docs/ORBIT_DESIGN.md). Covers both the Material roles that stock components read and the
 * Pagoda tokens that the chat screen draws with directly.
 */
class ThemeContrastTest {

    private data class Theme(val name: String, val dark: Boolean, val pureBlack: Boolean)

    private val themes = listOf(
        Theme("Night", dark = true, pureBlack = false),
        Theme("Paper", dark = false, pureBlack = false),
        Theme("Midnight", dark = true, pureBlack = true)
    )

    /** (label, palette) for every theme and accent the Appearance sheet can produce. */
    private val everyPalette: List<Pair<String, OrbitPalette>> = themes.flatMap { theme ->
        AccentId.values().map { id ->
            "${theme.name} ${id.label}" to OrbitPalettes.of(theme.dark, theme.pureBlack, OrbitAccents.of(id))
        }
    }

    private fun materialPairs(s: ColorScheme): List<Triple<String, Color, Color>> = listOf(
        Triple("onBackground/background", s.onBackground, s.background),
        Triple("onSurface/surface", s.onSurface, s.surface),
        Triple("onSurface/surfaceContainerLow (sheets)", s.onSurface, s.surfaceContainerLow),
        Triple("onSurface/surfaceContainerHigh", s.onSurface, s.surfaceContainerHigh),
        Triple("onSurface/surfaceVariant", s.onSurface, s.surfaceVariant),
        Triple("onSurfaceVariant/surface", s.onSurfaceVariant, s.surface),
        Triple("onSurfaceVariant/surfaceVariant", s.onSurfaceVariant, s.surfaceVariant),
        Triple("onSurfaceVariant/surfaceContainerLow", s.onSurfaceVariant, s.surfaceContainerLow),
        Triple("onSurfaceVariant/surfaceContainerHigh", s.onSurfaceVariant, s.surfaceContainerHigh),
        Triple("onSurfaceVariant/surfaceContainerHighest", s.onSurfaceVariant, s.surfaceContainerHighest),
        Triple("onPrimary/primary", s.onPrimary, s.primary),
        Triple("onSecondary/secondary", s.onSecondary, s.secondary),
        Triple("onTertiary/tertiary", s.onTertiary, s.tertiary),
        Triple("onPrimaryContainer/primaryContainer", s.onPrimaryContainer, s.primaryContainer),
        Triple("onSecondaryContainer/secondaryContainer", s.onSecondaryContainer, s.secondaryContainer),
        Triple("onTertiaryContainer/tertiaryContainer", s.onTertiaryContainer, s.tertiaryContainer),
        Triple("inverseOnSurface/inverseSurface", s.inverseOnSurface, s.inverseSurface),
        Triple("inversePrimary/inverseSurface", s.inversePrimary, s.inverseSurface),
        Triple("onError/error", s.onError, s.error),
        Triple("onErrorContainer/errorContainer", s.onErrorContainer, s.errorContainer),
        // TextButtons, links and switches read primary/tertiary as text on the page and on sheets.
        Triple("primary/background", s.primary, s.background),
        Triple("primary/surfaceContainerLow", s.primary, s.surfaceContainerLow),
        Triple("primary/surfaceContainerHigh", s.primary, s.surfaceContainerHigh),
        Triple("tertiary/surfaceVariant", s.tertiary, s.surfaceVariant),
        Triple("error/background", s.error, s.background),
        Triple("error/surfaceContainerLow", s.error, s.surfaceContainerLow)
    )

    private fun tokenPairs(p: OrbitPalette): List<Triple<String, Color, Color>> {
        val pairs = mutableListOf<Triple<String, Color, Color>>()
        val text = listOf("bg" to p.bg, "sidebar" to p.sidebar, "surface" to p.surface, "surface2" to p.surface2,
            "raised" to p.raised, "bubble" to p.bubble)
        text.forEach { (name, bg) ->
            pairs += Triple("text/$name", p.text, bg)
            pairs += Triple("muted/$name", p.muted, bg)
        }
        listOf("bg" to p.bg, "sidebar" to p.sidebar, "surface" to p.surface, "raised" to p.raised, "code" to p.code)
            .forEach { (name, bg) -> pairs += Triple("faint/$name", p.faint, bg) }
        // accentSoft is translucent; the expanded cases below also cover sheets and selected containers.
        val soft = p.accentSoft.compositeOver(p.bg)
        listOf("bg" to p.bg, "sidebar" to p.sidebar, "surface" to p.surface, "surface2" to p.surface2,
            "raised" to p.raised, "code" to p.code, "accentSoft" to soft)
            .forEach { (name, bg) -> pairs += Triple("accent/$name", p.accent, bg) }
        listOf("bg" to p.bg, "surface" to p.surface, "raised" to p.raised, "surface2" to p.surface2)
            .forEach { (name, bg) -> pairs += Triple("textReading/$name", p.textReading, bg) }
        listOf("diffAdd" to p.diffAdd, "diffRemove" to p.diffRemove).forEach { (name, bg) ->
            pairs += Triple("text/$name", p.text, bg)
            pairs += Triple("muted/$name (line numbers)", p.muted, bg)
        }
        pairs += Triple("text/code", p.text, p.code)
        pairs += Triple("muted/code", p.muted, p.code)
        pairs += Triple("text/accentSoft (selected chips)", p.text, soft)
        pairs += Triple("onAccent/accentFill (send button, swatches)", p.onAccent, p.accentFill)
        pairs += Triple("negative/bg", p.negative, p.bg)
        pairs += Triple("negative/surface", p.negative, p.surface)
        pairs += Triple("positive/bg", p.positive, p.bg)
        // "Not set up yet" status text, drawn on the page and on sheets.
        pairs += Triple("warning/bg", p.warning, p.bg)
        pairs += Triple("warning/sidebar", p.warning, p.sidebar)
        pairs += Triple("warning/surface", p.warning, p.surface)
        pairs += Triple("warning/surface2", p.warning, p.surface2)
        return pairs
    }

    private fun codePairs(code: CodePalette, p: OrbitPalette) = listOf(
        Triple("code keyword", code.keyword, p.code),
        Triple("code string", code.string, p.code),
        Triple("code comment", code.comment, p.code),
        Triple("code number", code.number, p.code),
        Triple("code punctuation", code.punctuation, p.code)
    )

    private fun failures(theme: String, pairs: List<Triple<String, Color, Color>>): List<String> =
        pairs.mapNotNull { (name, fg, bg) ->
            val ratio = ContrastPolicy.contrastRatio(fg.toArgb(), bg.toArgb())
            if (ratio >= ContrastPolicy.AA_NORMAL) null else "$theme $name = ${"%.2f".format(ratio)}:1"
        }

    @Test fun faintTextMeetsAaOnSelectedRowsAndBubbles() {
        val bad = everyPalette.flatMap { (name, p) -> failures(name, listOf(
            Triple("faint/surface2", p.faint, p.surface2), Triple("faint/bubble", p.faint, p.bubble))) }
        assertTrue("Below 4.5:1 -> $bad", bad.isEmpty())
    }

    @Test fun accentReadsOnSelectedChipOverEveryContainer() {
        val bad = everyPalette.flatMap { (label, p) -> failures(label,
            listOf("sidebar" to p.sidebar, "surface" to p.surface, "surface2" to p.surface2, "raised" to p.raised)
                .map { (name, background) -> Triple("accent/accentSoft@$name", p.accent, p.accentSoft.compositeOver(background)) }) }
        assertTrue("Below 4.5:1 -> $bad", bad.isEmpty())
    }

    @Test fun errorTextReadsOnErrorContainer() {
        val bad = everyPalette.flatMap { (label, p) ->
            val s = orbitColorScheme(p)
            failures(label, listOf(Triple("error/errorContainer", s.error, s.errorContainer)))
        }
        assertTrue("Below 4.5:1 -> $bad", bad.isEmpty())
    }

    @Test fun fieldLinesStandOutOnEverySurface() {
        val bad = everyPalette.flatMap { (label, p) ->
            listOf("bg" to p.bg, "sidebar" to p.sidebar, "surface" to p.surface, "raised" to p.raised, "surface2" to p.surface2)
                .mapNotNull { (name, surface) ->
                    val ratio = ContrastPolicy.contrastRatio(p.fieldLine.toArgb(), surface.toArgb())
                    if (ratio >= 3.0) null else "$label fieldLine/$name=$ratio"
                }
        }
        assertTrue("Below 3:1 -> $bad", bad.isEmpty())
    }

    @Test fun outlineBoundariesMeetNonTextThreeToOne() {
        val bad = everyPalette.flatMap { (label, p) ->
            val s = orbitColorScheme(p)
            listOf("background" to s.background, "sheet" to s.surfaceContainerLow, "raised" to s.surfaceContainerHigh,
                "selected" to s.surfaceContainerHighest).mapNotNull { (name, surface) ->
                val ratio = ContrastPolicy.contrastRatio(s.outline.toArgb(), surface.toArgb())
                if (ratio >= 3.0) null else "$label outline/$name=$ratio"
            }
        }
        assertTrue("Below 3:1 -> $bad", bad.isEmpty())
    }

    @Test fun exactPaperRatiosRetainARoundingMargin() {
        val p = OrbitPalettes.of(false, false, OrbitAccents.of(AccentId.SUN))
        val s = orbitColorScheme(p)
        val accent = ContrastPolicy.contrastRatio(p.accent.toArgb(), p.accentSoft.compositeOver(p.surface2).toArgb())
        val outline = ContrastPolicy.contrastRatio(s.outline.toArgb(), s.surfaceContainerHighest.toArgb())
        val error = ContrastPolicy.contrastRatio(s.error.toArgb(), s.errorContainer.toArgb())
        println("SYNTHETIC_COMPOSE_RATIOS PaperSun accent/softSelected=$accent outline/selected=$outline error/container=$error")
        assertTrue("accent/softSelected=$accent", accent >= 4.52)
        assertTrue("outline/selected=$outline", outline >= 3.02)
        assertTrue("error/container=$error", error >= 4.52)
    }

    @Test fun filledAccentControlsMeetNonTextContrastOnPage() {
        val bad = everyPalette.mapNotNull { (label, p) ->
            // The outline is the fill's own colour unless the fill is too close to the page.
            val ratio = ContrastPolicy.contrastRatio(p.accentEdge.toArgb(), p.bg.toArgb())
            if (ratio >= 3.0) null else "$label accentEdge/bg=$ratio"
        }
        assertTrue("Below 3:1 -> $bad", bad.isEmpty())
    }

    @Test fun onlySignalOnPaperNeedsAnOutline() {
        assertEquals(listOf("Paper Signal"), everyPalette.filter { (_, p) -> p.accentEdge != p.accentFill }.map { it.first })
        assertEquals(OrbitAccents.Signal.paperAccent, OrbitAccents.Signal.edgeFor(dark = false))
        assertEquals(OrbitAccents.Signal.nightFill, OrbitAccents.Signal.edgeFor(dark = true))
    }

    @Test fun amberIsNeverAWarning() {
        assertEquals(Color(0xFFFF9548), OrbitPalettes.Night.warning)
        assertEquals(Color(0xFFA34A00), OrbitPalettes.Paper.warning)
        for ((label, p) in everyPalette) assertTrue(label, p.warning != p.accent && p.warning != p.accentFill)
    }

    @Test
    fun materialRolesMeetWcagAaForEveryThemeAndAccent() {
        val bad = everyPalette.flatMap { (label, palette) -> failures(label, materialPairs(orbitColorScheme(palette))) }
        assertTrue("Below 4.5:1 -> $bad", bad.isEmpty())
    }

    @Test
    fun orbitTokensMeetWcagAaForEveryThemeAndAccent() {
        val bad = everyPalette.flatMap { (label, palette) -> failures(label, tokenPairs(palette)) }
        assertTrue("Below 4.5:1 -> $bad", bad.isEmpty())
    }

    @Test
    fun codeColorsMeetWcagAaOnTheCodeBackground() {
        val bad = everyPalette.flatMap { (label, palette) ->
            failures(label, codePairs(codePaletteFor(palette), palette))
        }
        assertTrue("Below 4.5:1 -> $bad", bad.isEmpty())
    }

    @Test
    fun codeColorsFollowTheAccentAndTheTextTiers() {
        for ((_, palette) in everyPalette) {
            val code = codePaletteFor(palette)
            assertEquals(palette.accent, code.keyword)
            assertEquals(palette.faint, code.comment)
            assertEquals(palette.muted, code.punctuation)
        }
        // Night tokens are light on a dark block and Paper tokens dark on a light one.
        assertTrue(ContrastPolicy.relativeLuminance(OrbitPalettes.Night.code.toArgb()) < 0.5)
        assertTrue(ContrastPolicy.relativeLuminance(OrbitPalettes.Paper.code.toArgb()) >= 0.5)
    }

    @Test
    fun midnightIsTrueBlackAndOnlyChangesTheDarkSurfaces() {
        val midnight = OrbitPalettes.of(dark = true, pureBlack = true)
        assertEquals(Color.Black, midnight.bg)
        assertEquals(Color.Black, orbitColorScheme(midnight).background)
        // Pure black means nothing in the light theme.
        assertEquals(OrbitPalettes.of(dark = false), OrbitPalettes.of(dark = false, pureBlack = true))
        assertEquals(OrbitPalettes.Night.text, midnight.text)
    }

    @Test
    fun wallpaperAccentMustReadOnTintedSelectionsToo() {
        val night = Color(0xFFA1A1A1)
        val paper = Color(0xFF696969)
        for ((primary, palette) in listOf(night to OrbitPalettes.Night, paper to OrbitPalettes.Paper)) {
            assertTrue(ContrastPolicy.meetsAa(primary.toArgb(), palette.bg.toArgb()))
            assertTrue(ContrastPolicy.meetsAa(primary.toArgb(), palette.surface2.toArgb()))
            val selected = primary.copy(alpha = palette.accentSoft.alpha).compositeOver(palette.surface2)
            assertTrue(!ContrastPolicy.meetsAa(primary.toArgb(), selected.toArgb()))
        }
        assertEquals(OrbitAccents.Sun, wallpaperAccent(night, Color.Black))
        assertEquals(OrbitAccents.Sun, wallpaperAccent(Color.White, paper))
    }

    @Test
    fun wallpaperAccentKeepsTextSafePrimariesAndFallsBackToSunOtherwise() {
        // A near-black primary is unreadable on the Night background, so the wallpaper gives way to Sun.
        assertEquals(OrbitAccents.Sun, wallpaperAccent(Color(0xFF2A2724), Color(0xFF6142C2)))
        // Lilac on Night and violet on Paper both clear 4.5:1, so the wallpaper colour is used on both.
        val wallpaper = wallpaperAccent(Color(0xFFB9A2FF), Color(0xFF6142C2))
        assertEquals("Wallpaper", wallpaper.name)
        assertEquals(Color(0xFFB9A2FF), wallpaper.nightAccent)
        assertEquals(Color(0xFF6142C2), wallpaper.paperAccent)
    }

    @Test
    fun everyAccentIdHasItsOwnAccentAndSignalIsTheDefault() {
        // Wallpaper has no fixed colour: it resolves from the system at runtime and is Sun here.
        assertEquals(OrbitAccents.all, AccentId.values().filter { it != AccentId.WALLPAPER }.map(OrbitAccents::of))
        assertEquals(OrbitAccents.Sun, OrbitAccents.of(AccentId.WALLPAPER))
        assertEquals(OrbitAccents.all.size, OrbitAccents.all.map { it.nightFill }.toSet().size)
        assertEquals(OrbitAccents.Signal, OrbitAccents.of(com.hydrogen.ai.model.AppearancePrefs().accent))
        assertEquals(OrbitPalettes.of(dark = true, accent = OrbitAccents.Signal), OrbitPalettes.Night)
        assertEquals(OrbitPalettes.of(dark = false, accent = OrbitAccents.Signal), OrbitPalettes.Paper)
    }

    @Test
    fun tideNeedsItsDarkerFormOnPaper() {
        val tide = OrbitAccents.Tide
        assertEquals(Color(0xFF5FD0BF), tide.nightAccent)
        val paper = OrbitPalettes.of(dark = false, accent = tide)
        // The Night colour could not be read on Paper, as text or as a tinted row's label.
        assertTrue(ContrastPolicy.contrastRatio(tide.nightAccent.toArgb(), paper.bg.toArgb()) < 3.0)
        for (row in listOf(paper.bg, paper.sidebar, paper.surface, paper.surface2, paper.raised)) {
            assertTrue(ContrastPolicy.meetsAa(paper.accent.toArgb(), row.toArgb()))
            assertTrue(ContrastPolicy.meetsAa(paper.accent.toArgb(), paper.accentSoft.compositeOver(row).toArgb()))
            assertTrue(ContrastPolicy.meetsAa(paper.text.toArgb(), paper.accentSoft.compositeOver(row).toArgb()))
        }
        assertTrue(ContrastPolicy.meetsAa(paper.onAccent.toArgb(), paper.accentFill.toArgb()))
    }

    @Test
    fun materialPrimaryIsTheTextSafeAccentNotTheFill() {
        // Paper's fills are too light for text, so stock TextButtons and links must read `accent`, not `accentFill`.
        val paper = OrbitPalettes.of(dark = false, accent = OrbitAccents.Sun)
        val scheme = orbitColorScheme(paper)
        assertEquals(paper.accent, scheme.primary)
        assertEquals(paper.accent, scheme.tertiary)
        assertEquals(paper.bg, scheme.background)
        assertEquals(paper.text, scheme.onSurface)
    }

    /**
     * The reading ring (PhotoBatchUi.kt, PhotoReadingIndicator) draws its track in `outline` and its fill in
     * `primary`, on the raised composer. Each must reach 3:1 (WCAG 1.4.11 non-text contrast) in every theme and
     * accent. The caption must also have text contrast there.
     */
    @Test
    fun photoReadingProgressTrackAndFillMeetNonTextThreeToOne() {
        val bad = mutableListOf<String>()
        for ((label, palette) in everyPalette) {
            val scheme = orbitColorScheme(palette)
            val raised = palette.raised.toArgb()
            val track = ContrastPolicy.contrastRatio(scheme.outline.toArgb(), raised)
            val fill = ContrastPolicy.contrastRatio(scheme.primary.toArgb(), raised)
            val caption = ContrastPolicy.contrastRatio(palette.text.toArgb(), raised)
            if (caption < 4.5) bad += "$label caption=$caption"
            println("SYNTHETIC_PROGRESS_TRACK $label track=${"%.2f".format(track)} fill=${"%.2f".format(fill)}")
            if (track < 3.0) bad += "$label track=$track"
            if (fill < 3.0) bad += "$label fill=$fill"
        }
        assertTrue("Below 3:1 -> $bad", bad.isEmpty())
    }

    @Test
    fun inversePrimaryContrastsOnInverseSurface() {
        for ((label, palette) in everyPalette) {
            val scheme = orbitColorScheme(palette)
            assertEquals(label, palette.bg, scheme.inversePrimary)
            assertEquals(label, palette.text, scheme.inverseSurface)
        }
    }
}
