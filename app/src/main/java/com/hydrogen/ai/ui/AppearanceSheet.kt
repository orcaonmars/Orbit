package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitSwitch
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import com.hydrogen.ai.ui.theme.toggled
import com.hydrogen.ai.ui.components.orbitChoice
import com.hydrogen.ai.ui.components.orbitToggle
import com.hydrogen.ai.ui.components.OrbitSheet
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R
import androidx.annotation.StringRes

import androidx.compose.ui.platform.LocalWindowInfo
import com.hydrogen.ai.ui.theme.OrbitIcons
import android.os.Build
import androidx.compose.ui.platform.LocalContext
import com.hydrogen.ai.ui.theme.resolveAccent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.AccentId
import com.hydrogen.ai.model.AppearancePrefs
import com.hydrogen.ai.model.ThemeMode
import com.hydrogen.ai.ui.components.OrbitSectionHeader
import com.hydrogen.ai.ui.theme.AppearanceController
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitAccents
import com.hydrogen.ai.ui.theme.OrbitPalette
import com.hydrogen.ai.ui.theme.OrbitPalettes
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.ui.theme.accentEdge
import com.hydrogen.ai.ui.theme.edgeFor
import com.hydrogen.ai.ui.theme.fillFor
import com.hydrogen.ai.ui.theme.onFillFor

/**
 * Theme, accent and pure black, with a live preview. The whole app (this sheet included) re-themes the
 * moment you tap, so the preview and the screen behind it show exactly what you picked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceSheet(controller: AppearanceController, onDismiss: () -> Unit) {
    OrbitSheet(onDismiss = onDismiss) {
        AppearancePanel(
            controller = controller,
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = OrbitTheme.space.xl)
                .padding(top = OrbitTheme.space.xs, bottom = OrbitTheme.space.xxl)
        )
    }
}

/**
 * The appearance settings body, kept separate from the sheet so it can be previewed and measured.
 * Every choice writes through [AppearanceController.onChange]; nothing is held in local state.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppearancePanel(controller: AppearanceController, modifier: Modifier = Modifier) {
    val uiResources = LocalResources.current
    val prefs = controller.prefs
    val haptics = LocalHapticFeedback.current
    // Turning haptics on is felt once they are on: until then the switch's own tap is still silent.
    var turnedOn by remember { mutableStateOf(false) }
    LaunchedEffect(prefs.haptics) {
        if (prefs.haptics && turnedOn) haptics.toggled(true)
        turnedOn = false
    }
    val systemDark = isSystemInDarkTheme()
    val dark = prefs.isDark(systemDark)
    val space = OrbitTheme.space
    val shapes = OrbitTheme.shapes

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(space.s)) {
        Column(verticalArrangement = Arrangement.spacedBy(space.xxs)) {
            Text(
                uiResources.getString(R.string.studio_settings_appearance),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }.fillMaxWidth()
            )
            Text(
                uiResources.getString(R.string.ui_theme_accent_and_pure_black_changes_apply_right_away),
                style = MaterialTheme.typography.bodyMedium,
                color = OrbitTheme.colors.muted
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(space.xxs)
            ) {
                Text(
                    uiResources.getString(R.string.ui_live_preview),
                    style = MaterialTheme.typography.labelMedium,
                    color = OrbitTheme.colors.muted
                )
                Text(
                    uiResources.getString(previewStateLabel(prefs.themeMode, systemDark, prefs.pureBlack)),
                    style = MaterialTheme.typography.bodySmall,
                    color = OrbitTheme.colors.muted
                )
            }
            AppearancePreview()
        }

        Column {
            OrbitSectionHeader(uiResources.getString(R.string.appearance_theme))
            ThemeChooser(
                prefs = prefs,
                systemDark = systemDark,
                onSelect = { mode ->
                    controller.onChange(prefs.copy(themeMode = mode))
                }
            )
        }

        Column {
            OrbitSectionHeader(uiResources.getString(R.string.appearance_accent))
            Surface(
                shape = shapes.l,
                color = OrbitTheme.colors.surface,
                border = BorderStroke(1.dp, OrbitTheme.colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = space.s, vertical = space.m),
                    verticalArrangement = Arrangement.spacedBy(space.xs)
                ) {
                    Text(
                        uiResources.getString(R.string.ui_used_for_links_selections_and_the_send_button),
                        style = MaterialTheme.typography.bodySmall,
                        color = OrbitTheme.colors.muted,
                        modifier = Modifier.padding(horizontal = space.xs)
                    )
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(space.xs),
                        verticalArrangement = Arrangement.spacedBy(space.xs)
                    ) {
                        val themeDark = OrbitTheme.colors.dark
                        val accentContext = LocalContext.current
                        // Wallpaper is offered only where the system can supply a colour (Android 12+).
                        AccentId.values().filter { it != AccentId.WALLPAPER || Build.VERSION.SDK_INT >= 31 }.forEach { id ->
                            val accent = resolveAccent(accentContext, id)
                            AccentSwatch(
                                label = uiResources.getString(accentLabel(id)),
                                fill = accent.fillFor(themeDark),
                                onFill = accent.onFillFor(themeDark),
                                edge = accent.edgeFor(themeDark),
                                selected = id == prefs.accent,
                                onClick = {
                                    controller.onChange(prefs.copy(accent = id))
                                }
                            )
                        }
                    }
                }
            }
        }

        Column {
            OrbitSectionHeader(uiResources.getString(R.string.appearance_display))
            Surface(
                shape = shapes.l,
                color = OrbitTheme.colors.surface,
                border = BorderStroke(1.dp, OrbitTheme.colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = space.touch)
                        .orbitToggle(
                            value = prefs.pureBlack,
                            role = Role.Switch,
                            onValueChange = {
                                controller.onChange(prefs.copy(pureBlack = it))
                            }
                        )
                        .padding(horizontal = space.l, vertical = space.m),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(space.xxs)
                    ) {
                        Text(uiResources.getString(R.string.ui_pure_black), Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (dark) uiResources.getString(R.string.ui_true_black_for_oled_screens_easier_on_the_eyes)
                            else uiResources.getString(R.string.ui_takes_effect_whenever_the_dark_theme_is_on),
                            style = MaterialTheme.typography.bodySmall,
                            color = OrbitTheme.colors.muted
                        )
                    }
                    Spacer(Modifier.width(space.m))
                    OrbitSwitch(prefs.pureBlack)
                }
            }
        }

        Column {
            Surface(
                shape = shapes.l,
                color = OrbitTheme.colors.surface,
                border = BorderStroke(1.dp, OrbitTheme.colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = space.touch)
                        .orbitToggle(
                            value = prefs.haptics,
                            role = Role.Switch,
                            onValueChange = { on ->
                                turnedOn = on
                                controller.onChange(prefs.copy(haptics = on))
                            }
                        )
                        .padding(horizontal = space.l, vertical = space.m),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(space.xxs)
                    ) {
                        Text(uiResources.getString(R.string.ui_haptics), Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleSmall)
                        Text(
                            uiResources.getString(R.string.ui_light_taps_when_you_send_pick_something_or_a),
                            style = MaterialTheme.typography.bodySmall,
                            color = OrbitTheme.colors.muted
                        )
                    }
                    Spacer(Modifier.width(space.m))
                    OrbitSwitch(prefs.haptics)
                }
            }
        }

        Surface(
            shape = shapes.l,
            color = OrbitTheme.colors.surface,
            border = BorderStroke(1.dp, OrbitTheme.colors.line),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = space.touch)
                    .orbitToggle(value = prefs.followUpQuestions, role = Role.Switch) {
                        controller.onChange(prefs.copy(followUpQuestions = it))
                    }
                    .padding(horizontal = space.l, vertical = space.m),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(space.xxs)) {
                    Text(uiResources.getString(R.string.ui_follow_up_questions), style = MaterialTheme.typography.titleSmall)
                    Text(
                        uiResources.getString(R.string.ui_show_suggestions_under_replies_pick_one_to_draft_it),
                        style = MaterialTheme.typography.bodySmall,
                        color = OrbitTheme.colors.muted
                    )
                }
                Spacer(Modifier.width(space.m))
                OrbitSwitch(prefs.followUpQuestions)
            }
        }

        Surface(
            shape = shapes.l,
            color = OrbitTheme.colors.surface,
            border = BorderStroke(1.dp, OrbitTheme.colors.line),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = space.touch)
                    .orbitToggle(value = prefs.voiceFullScreen, role = Role.Switch) {
                        controller.onChange(prefs.copy(voiceFullScreen = it))
                    }
                    .padding(horizontal = space.l, vertical = space.m),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(space.xxs)) {
                    Text(uiResources.getString(R.string.appearance_voice_full), style = MaterialTheme.typography.titleSmall)
                    Text(
                        uiResources.getString(R.string.appearance_voice_full_details),
                        style = MaterialTheme.typography.bodySmall,
                        color = OrbitTheme.colors.muted
                    )
                }
                Spacer(Modifier.width(space.m))
                OrbitSwitch(prefs.voiceFullScreen)
            }
        }

        Spacer(Modifier.height(space.s))
    }
}

/** The resolved theme palette for a choice card, so each card previews the real tokens. */
internal fun themePaletteFor(
    mode: ThemeMode,
    systemDark: Boolean,
    pureBlack: Boolean,
    accent: AccentId
): OrbitPalette {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    return OrbitPalettes.of(dark = dark, pureBlack = pureBlack, accent = OrbitAccents.of(accent))
}

/** The name of each theme choice. */
@StringRes
internal fun themeLabel(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.appearance_theme_system
    ThemeMode.LIGHT -> R.string.appearance_theme_light
    ThemeMode.DARK -> R.string.appearance_theme_dark
}

/** The name and accessible label of each accent swatch. */
@StringRes
internal fun accentLabel(id: AccentId): Int = when (id) {
    AccentId.WALLPAPER -> R.string.appearance_accent_wallpaper
    AccentId.SUN -> R.string.appearance_accent_sun
    AccentId.SIGNAL -> R.string.appearance_accent_signal
    AccentId.TIDE -> R.string.appearance_accent_tide
    AccentId.NEBULA -> R.string.appearance_accent_nebula
    AccentId.EMBER -> R.string.appearance_accent_ember
    AccentId.GLACIER -> R.string.appearance_accent_glacier
}

/** Short, quiet copy under each theme choice. */
@StringRes
internal fun themeDescription(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.appearance_theme_system_note
    ThemeMode.LIGHT -> R.string.appearance_theme_light_note
    ThemeMode.DARK -> R.string.appearance_theme_dark_note
}

/** A truthful one-line summary of what the preview is showing right now. */
@StringRes
internal fun previewStateLabel(mode: ThemeMode, systemDark: Boolean, pureBlack: Boolean): Int = when (mode) {
    ThemeMode.SYSTEM -> when {
        !systemDark -> R.string.appearance_preview_system_light
        pureBlack -> R.string.appearance_preview_system_black
        else -> R.string.appearance_preview_system_dark
    }
    ThemeMode.LIGHT -> R.string.appearance_theme_light
    ThemeMode.DARK -> if (pureBlack) R.string.appearance_preview_dark_black else R.string.appearance_theme_dark
}

/**
 * A row of three cards normally. At large system fonts the cards stack full width instead, so titles
 * and descriptions never get squeezed into a third of the screen.
 */
@Composable
private fun ThemeChooser(
    prefs: AppearancePrefs,
    systemDark: Boolean,
    onSelect: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val modes = ThemeMode.values()
    val space = OrbitTheme.space
    if (LocalDensity.current.fontScale >= 1.3f || LocalWindowInfo.current.containerDpSize.width < 360.dp) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(space.s)
        ) {
            modes.forEach { mode ->
                ThemeChoiceCard(
                    mode = mode,
                    selected = prefs.themeMode == mode,
                    systemDark = systemDark,
                    pureBlack = prefs.pureBlack,
                    accent = prefs.accent,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onSelect(mode) }
                )
            }
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(space.s)
        ) {
            modes.forEach { mode ->
                ThemeChoiceCard(
                    mode = mode,
                    selected = prefs.themeMode == mode,
                    systemDark = systemDark,
                    pureBlack = prefs.pureBlack,
                    accent = prefs.accent,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onClick = { onSelect(mode) }
                )
            }
        }
    }
}

/**
 * A theme choice with a miniature of the real palette. System shows both the light and dark halves
 * so the "follows your phone" behaviour is visible before it is selected.
 */
@Composable
private fun ThemeChoiceCard(
    mode: ThemeMode,
    selected: Boolean,
    systemDark: Boolean,
    pureBlack: Boolean,
    accent: AccentId,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val orbit = OrbitTheme.colors
    val space = OrbitTheme.space
    val shape = OrbitTheme.shapes.l
    val palette = themePaletteFor(mode, systemDark, pureBlack, accent)
    val alternate = if (mode == ThemeMode.SYSTEM) {
        themePaletteFor(mode, !systemDark, pureBlack, accent)
    } else {
        null
    }
    val borderColor by animateColorAsState(
        if (selected) orbit.accent else orbit.line,
        animationSpec = OrbitTheme.motion.tap(),
        label = "theme-card-border"
    )
    Surface(
        shape = shape,
        color = if (selected) orbit.surface2 else orbit.surface,
        contentColor = orbit.text,
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        modifier = modifier
            .clip(shape)
            .orbitChoice(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) { }
    ) {
        Column(
            modifier = Modifier.padding(space.s),
            verticalArrangement = Arrangement.spacedBy(space.xs)
        ) {
            ThemeSwatch(
                primary = palette,
                alternate = alternate,
                selected = selected,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(space.huge)
            )
            Text(
                LocalResources.current.getString(themeLabel(mode)),
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) orbit.text else orbit.muted
            )
            Text(
                LocalResources.current.getString(themeDescription(mode)),
                style = MaterialTheme.typography.bodySmall,
                color = orbit.muted
            )
        }
    }
}

@Composable
private fun ThemeSwatch(
    primary: OrbitPalette,
    alternate: OrbitPalette?,
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    val shape = OrbitTheme.shapes.m
    Box(
        modifier = modifier
            .clip(shape)
            .border(1.dp, OrbitTheme.colors.line, shape)
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            if (alternate != null) {
                SwatchPane(alternate, Modifier.weight(1f))
                SwatchPane(primary, Modifier.weight(1f))
            } else {
                SwatchPane(primary, Modifier.fillMaxSize())
            }
        }
        if (selected) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(OrbitTheme.space.xxs)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(primary.accentFill)
                    .accentEdge(primary, CircleShape)
            ) {
                Icon(
                    OrbitIcons.Check,
                    contentDescription = null,
                    tint = primary.onAccent,
                    modifier = Modifier.size(OrbitTheme.icon.s)
                )
            }
        }
    }
}

@Composable
private fun SwatchPane(palette: OrbitPalette, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(palette.bg)
            .padding(OrbitTheme.space.xs),
        verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.55f)
                .height(5.dp)
                .align(Alignment.End)
                .clip(CircleShape)
                .background(palette.bubble)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(0.85f)
                .height(3.dp)
                .clip(CircleShape)
                .background(palette.line)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(0.65f)
                .height(3.dp)
                .clip(CircleShape)
                .background(palette.line)
        )
        Spacer(Modifier.weight(1f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(palette.raised)
                    .border(1.dp, palette.line, CircleShape)
            )
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(palette.accentEdge)
            )
        }
    }
}

/** A miniature chat in the current theme: your bubble, a reply with a link, and the composer. */
@Composable
private fun AppearancePreview() {
    val uiResources = LocalResources.current
    val orbit = OrbitTheme.colors
    val space = OrbitTheme.space
    val shapes = OrbitTheme.shapes
    Surface(
        shape = shapes.l,
        color = orbit.bg,
        border = BorderStroke(1.dp, orbit.line),
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = uiResources.getString(R.string.ui_live_chat_preview) }
    ) {
        Column(modifier = Modifier.padding(space.l), verticalArrangement = Arrangement.spacedBy(space.m)) {
            Box(
                modifier = Modifier
                    .align(Alignment.End)
                    .clip(OrbitTheme.shapes.bubble)
                    .background(orbit.bubble)
                    .padding(horizontal = space.m, vertical = space.s)
            ) {
                Text(uiResources.getString(R.string.ui_explain_black_holes_simply), color = orbit.text, style = MaterialTheme.typography.bodyMedium)
            }
            Row(verticalAlignment = Alignment.Top) {
                OrbitMark(size = OrbitTheme.space.l, modifier = Modifier.padding(top = space.xxs))
                Spacer(Modifier.width(space.s))
                Text(
                    buildAnnotatedString {
                        append(LocalResources.current.getString(R.string.appearance_sample_reply) + " ")
                        withStyle(SpanStyle(color = orbit.accent, fontWeight = FontWeight.Medium)) {
                            append(LocalResources.current.getString(R.string.appearance_sample_more))
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = orbit.text
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shapes.xl)
                    .background(orbit.raised)
                    .border(1.dp, orbit.line, shapes.xl)
                    .padding(start = space.l, end = space.xs, top = space.xs, bottom = space.xs)
            ) {
                Text(
                    uiResources.getString(R.string.ui_message_orbit),
                    color = orbit.faint,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                // Decorative: the real button is in the chat. Not focusable, so TalkBack doesn't offer a dead Send.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(space.xxxl)
                        .clip(CircleShape)
                        .background(orbit.accentFill)
                        .accentEdge(orbit, CircleShape)
                ) {
                    Icon(OrbitIcons.ArrowUpward, contentDescription = null, tint = orbit.onAccent, modifier = Modifier.size(space.l))
                }
            }
        }
    }
}

@Composable
private fun AccentSwatch(label: String, fill: Color, onFill: Color, edge: Color, selected: Boolean, onClick: () -> Unit) {
    val orbit = OrbitTheme.colors
    val ring by animateColorAsState(
        if (selected) orbit.text else Color.Transparent,
        animationSpec = OrbitTheme.motion.tap(),
        label = "accent-ring"
    )
    val check by animateFloatAsState(
        if (selected) 1f else 0f,
        animationSpec = OrbitTheme.motion.enter(),
        label = "accent-check"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        // Grows with its label (never below 52dp) so large font sizes wrap whole swatches, not words mid-letter.
        modifier = Modifier
            .widthIn(min = 52.dp)
            .heightIn(min = OrbitTheme.space.touch)
            .clip(OrbitTheme.shapes.m)
            .orbitChoice(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) { }
            .padding(horizontal = OrbitTheme.space.xxs, vertical = OrbitTheme.space.xs)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .border(2.dp, ring, CircleShape)
                .padding(OrbitTheme.space.xs)
                .clip(CircleShape)
                .background(fill)
                .accentEdge(fill, edge, CircleShape)
        ) {
            Icon(
                OrbitIcons.Check,
                contentDescription = null,
                tint = onFill,
                modifier = Modifier
                    .size(OrbitTheme.icon.m)
                    .graphicsLayer { scaleX = check; scaleY = check; alpha = check }
            )
        }
        Spacer(Modifier.height(OrbitTheme.space.xxs))
        Text(
            label,
            modifier = Modifier.width(IntrinsicSize.Max),
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) orbit.text else orbit.muted
        )
    }
}

@Preview(name = "Appearance: Paper", showBackground = true, heightDp = 1000)
@Composable
private fun AppearancePaperPreview() = AppearancePreviewHost(AppearancePrefs(themeMode = ThemeMode.LIGHT))

@Preview(name = "Appearance: Night", showBackground = true, heightDp = 1000)
@Composable
private fun AppearanceNightPreview() = AppearancePreviewHost(AppearancePrefs(themeMode = ThemeMode.DARK, pureBlack = true))

@Preview(name = "Appearance: large text", showBackground = true, heightDp = 1200, fontScale = 1.5f)
@Composable
private fun AppearanceLargeTextPreview() = AppearancePreviewHost(AppearancePrefs(themeMode = ThemeMode.SYSTEM))

@Composable
private fun AppearancePreviewHost(prefs: AppearancePrefs) {
    val controller = AppearanceController(prefs) {}
    HydrogenAITheme(
        appearance = prefs,
        darkTheme = prefs.isDark(isSystemInDarkTheme()),
        controller = controller
    ) {
        AppearancePanel(
            controller = controller,
            modifier = Modifier
                .background(OrbitTheme.colors.bg)
                .padding(OrbitTheme.space.l)
        )
    }
}
