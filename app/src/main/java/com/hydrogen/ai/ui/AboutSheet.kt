package com.hydrogen.ai.ui



import com.hydrogen.ai.ui.components.OrbitSheet
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.foundation.Image
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.fillMaxSize
import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.BuildConfig
import com.hydrogen.ai.R
import com.hydrogen.ai.model.AboutOrbit
import com.hydrogen.ai.data.InstallOrigin
import com.hydrogen.ai.ui.components.OrbitDisclosure
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.theme.OrbitCodeStyle
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * About Pagoda: the app mark as it looks on the home screen, the version, what Pagoda promises and the way to What's
 * new, Privacy & data and the open source licenses. Display labels come from the current locale.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutSheet(
    onDismiss: () -> Unit,
    onWhatsNew: () -> Unit,
    onPrivacy: () -> Unit,
    onLicenses: () -> Unit
) = AboutSheet(onDismiss, onWhatsNew, onPrivacy, onLicenses, LocalContext.current.let { context -> remember(context) { InstallOrigin.read(context) } })

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AboutSheet(
    onDismiss: () -> Unit,
    onWhatsNew: () -> Unit,
    onPrivacy: () -> Unit,
    onLicenses: () -> Unit,
    origin: InstallOrigin
) {
    val uiResources = LocalResources.current
    val orbit = OrbitTheme.colors
    OrbitSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = OrbitTheme.space.xl)
                .padding(bottom = OrbitTheme.space.xxl),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AppMarkTile()
            Spacer(Modifier.height(OrbitTheme.space.m))
            Text(
                AboutOrbit.NAME,
                style = MaterialTheme.typography.headlineSmall,
                color = orbit.text,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                if (BuildConfig.VERSION_NAME.isBlank()) uiResources.getString(R.string.about_version_unknown)
                else uiResources.getString(R.string.about_version_number, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodyMedium,
                color = orbit.muted
            )
            Spacer(Modifier.height(OrbitTheme.space.s))
            Text(
                uiResources.getString(R.string.about_tagline),
                style = MaterialTheme.typography.bodyLarge,
                color = orbit.text,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(OrbitTheme.space.xl))

            AboutCard {
                val icons = listOf(OrbitIcons.Phone, OrbitIcons.EyeOff, OrbitIcons.Lock)
                AboutOrbit.PROMISES.forEachIndexed { index, line ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = OrbitTheme.space.l, vertical = OrbitTheme.space.s),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            icons.getOrElse(index) { OrbitIcons.Lock },
                            contentDescription = null,
                            tint = orbit.accent,
                            modifier = Modifier.size(OrbitTheme.icon.m)
                        )
                        Spacer(Modifier.width(OrbitTheme.space.m))
                        Text(line, style = MaterialTheme.typography.bodyMedium, color = orbit.text)
                    }
                }
            }
            Spacer(Modifier.height(OrbitTheme.space.m))

            AboutCard {
                AboutLinkRow(OrbitIcons.Info, uiResources.getString(R.string.about_whats_new), onWhatsNew)
                HorizontalDivider(color = orbit.line, modifier = Modifier.padding(start = OrbitTheme.space.l + OrbitTheme.space.xl + OrbitTheme.space.m))
                AboutLinkRow(OrbitIcons.Shield, uiResources.getString(R.string.studio_settings_privacy), onPrivacy)
                HorizontalDivider(color = orbit.line, modifier = Modifier.padding(start = OrbitTheme.space.l + OrbitTheme.space.xl + OrbitTheme.space.m))
                AboutLinkRow(OrbitIcons.File, uiResources.getString(R.string.about_open_source_licenses), onLicenses)
            }
            Spacer(Modifier.height(OrbitTheme.space.m))
            InstallNote(origin)
            Spacer(Modifier.height(OrbitTheme.space.xl))

            Text(
                uiResources.getString(R.string.ui_answers_can_be_wrong_double_check_anything_important),
                style = MaterialTheme.typography.bodySmall,
                color = orbit.muted,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(OrbitTheme.space.xs))
            Text(
                uiResources.getString(R.string.about_backup_reminder),
                style = MaterialTheme.typography.bodySmall,
                color = orbit.muted,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(OrbitTheme.space.xs))
            Text(
                uiResources.getString(R.string.about_app_license),
                style = MaterialTheme.typography.bodySmall,
                color = orbit.muted,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * Open source licenses: who made each library Pagoda ships, and the full texts of Pagoda's own license, the Apache
 * License 2.0 and the SIL Open Font License, reflowed so they read like a page instead of a fixed-width file. Back returns to About.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicensesSheet(onDismiss: () -> Unit, onBack: () -> Unit) {
    val uiResources = LocalResources.current
    val orbit = OrbitTheme.colors
    val assets = LocalContext.current.assets

    OrbitSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = OrbitTheme.space.xl)
                .padding(bottom = OrbitTheme.space.xxl)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.padding(end = OrbitTheme.space.xs)) {
                    Icon(OrbitIcons.ArrowBack, contentDescription = uiResources.getString(R.string.ui_to_about_orbit))
                }
                Text(
                    uiResources.getString(R.string.about_open_source_licenses),
                    style = MaterialTheme.typography.titleLarge,
                    color = orbit.text,
                    modifier = Modifier.semantics { heading() }
                )
            }
            Spacer(Modifier.height(OrbitTheme.space.xs))
            Text(uiResources.getString(R.string.about_licenses_intro), style = MaterialTheme.typography.bodyMedium, color = orbit.muted)
            Spacer(Modifier.height(OrbitTheme.space.l))

            AboutCard {
                AboutOrbit.LIBRARIES.forEachIndexed { index, library ->
                    if (index > 0) HorizontalDivider(color = orbit.line, modifier = Modifier.padding(start = OrbitTheme.space.l))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clearAndSetSemantics {
                                contentDescription = "${library.name}. ${library.by}. ${library.license}."
                            }
                            .padding(horizontal = OrbitTheme.space.l, vertical = OrbitTheme.space.m),
                        verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xxs)
                    ) {
                        Text(library.name, style = MaterialTheme.typography.titleSmall, color = orbit.text)
                        Text(
                            "${library.by}, ${library.license}",
                            style = MaterialTheme.typography.bodySmall,
                            color = orbit.muted
                        )
                    }
                }
            }
            Spacer(Modifier.height(OrbitTheme.space.m))

            Text(
                uiResources.getString(R.string.about_typefaces),
                style = MaterialTheme.typography.titleSmall,
                color = orbit.text,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(Modifier.height(OrbitTheme.space.xs))
            AboutCard {
                AboutOrbit.TYPEFACES.forEachIndexed { index, face ->
                    if (index > 0) HorizontalDivider(color = orbit.line, modifier = Modifier.padding(start = OrbitTheme.space.l))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clearAndSetSemantics {
                                contentDescription = "${face.name}. ${face.by}. ${face.license}."
                            }
                            .padding(horizontal = OrbitTheme.space.l, vertical = OrbitTheme.space.m),
                        verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xxs)
                    ) {
                        Text(face.name, style = MaterialTheme.typography.titleSmall, color = orbit.text)
                        Text(
                            "${face.by}, ${face.license}",
                            style = MaterialTheme.typography.bodySmall,
                            color = orbit.muted
                        )
                    }
                }
            }
            Spacer(Modifier.height(OrbitTheme.space.m))

            LicenseText(uiResources.getString(R.string.about_read_orbit_license)) {
                AboutOrbit.reflow(uiResources.openRawResource(R.raw.agpl_3_0).bufferedReader().use { it.readText() })
            }
            Spacer(Modifier.height(OrbitTheme.space.m))
            LicenseText(uiResources.getString(R.string.about_read_font_license)) {
                AboutOrbit.fontLicense(AboutOrbit.FONT_LICENSES.map { name -> assets.open(name).bufferedReader().use { it.readText() } })
            }
            Spacer(Modifier.height(OrbitTheme.space.m))
            LicenseText(uiResources.getString(R.string.about_read_apache_license)) {
                AboutOrbit.reflow(uiResources.openRawResource(R.raw.apache_license_2_0).bufferedReader().use { it.readText() })
            }
            Spacer(Modifier.height(OrbitTheme.space.l))
            Text(uiResources.getString(R.string.about_app_license), style = MaterialTheme.typography.bodySmall, color = orbit.muted)
        }
    }
}

/** A row that opens one full license text below itself. */
@Composable
private fun LicenseText(title: String, read: () -> List<String>) {
    val uiResources = LocalResources.current
    val orbit = OrbitTheme.colors
    var showLicense by rememberSaveable { mutableStateOf(false) }
    // The text is read off the main thread only once someone opens it. The row that opens it never waits for the read.
    var licenseAttempt by rememberSaveable { mutableIntStateOf(0) }
    val currentRead by rememberUpdatedState(read)
    val licenseText by androidx.compose.runtime.produceState<List<String>?>(null, uiResources, licenseAttempt, showLicense) {
        if (!showLicense) return@produceState
        value = null
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { currentRead() }.getOrDefault(emptyList()) }
    }
    AboutCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = OrbitTheme.space.row)
                .clickable(role = Role.Button) { showLicense = !showLicense }
                .semantics { stateDescription = if (showLicense) uiResources.getString(R.string.ui_shown) else uiResources.getString(R.string.ui_hidden) }
                .padding(horizontal = OrbitTheme.space.l),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = orbit.text,
                modifier = Modifier.weight(1f)
            )
            Icon(
                if (showLicense) OrbitIcons.ChevronUp else OrbitIcons.ChevronDown,
                contentDescription = null,
                tint = orbit.muted
            )
        }
        if (showLicense) {
            HorizontalDivider(color = orbit.line)
            Column(
                modifier = Modifier.padding(OrbitTheme.space.l),
                verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
            ) {
                val paragraphs = licenseText
                when {
                    paragraphs == null -> Text(uiResources.getString(R.string.ui_opening_the_license),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = OrbitTheme.type.bodyMedium, color = orbit.muted)
                    paragraphs.isEmpty() -> {
                        OrbitProblem(uiResources.getString(R.string.ui_couldn_t_open_the_license_on_this_phone))
                        TextButton(onClick = { licenseAttempt++ }) { Text(uiResources.getString(R.string.reply_try_again)) }
                    }
                    else -> paragraphs.forEach { paragraph ->
                        Text(paragraph, style = MaterialTheme.typography.bodySmall, color = orbit.muted)
                    }
                }
            }
        }
    }
}

/** Where this copy came from and whether Pagoda's release key signed it, with the certificate to compare behind Details. */
@Composable
private fun InstallNote(origin: InstallOrigin) {
    val type = OrbitTheme.type
    val colors = OrbitTheme.colors
    var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
        Text(origin.store?.let { stringResource(R.string.about_installed_from, it) } ?: stringResource(R.string.about_installed_file),
            style = type.bodyMedium, color = colors.text)
        if (origin.signedByOrbit) Text(stringResource(R.string.about_signed), style = type.bodyMedium, color = colors.text)
        else OrbitProblem(stringResource(R.string.about_signed_other), warning = true)
        OrbitDisclosure(stringResource(R.string.ui_details), open) { open = !open }
        if (open) {
            Text(stringResource(R.string.about_certificate), style = type.labelMedium, color = colors.text)
            origin.certificate?.let { SelectionContainer { Text(it, style = OrbitCodeStyle, color = colors.text) } }
                ?: Text(stringResource(R.string.about_certificate_missing), style = type.bodySmall, color = colors.muted)
            Text(stringResource(R.string.about_certificate_details), style = type.bodySmall, color = colors.muted)
        }
    }
}

/** The launcher icon, drawn with the same colors as the adaptive icon (res/drawable/ic_launcher_*.xml). */
@Composable
private fun AppMarkTile() {
    // Always the dark launcher tile. The hairline keeps its edge visible on the Night sheet, which is nearly the
    // same colour.
    val shape = OrbitTheme.shapes.xl
    Box(
        modifier = Modifier
            .size(76.dp)
            .clip(shape)
            .background(colorResource(R.color.orbit_night_background))
            .border(1.dp, OrbitTheme.colors.line, shape),
        contentAlignment = Alignment.Center
    ) {
        // The adaptive foreground includes the launcher safe zone. Fill the tile, keeping that margin.
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun AboutCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(OrbitTheme.shapes.l)
            .background(OrbitTheme.colors.surface2)
    ) {
        content()
    }
}

@Composable
private fun AboutLinkRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    val orbit = OrbitTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = OrbitTheme.space.row)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = OrbitTheme.space.l),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = orbit.muted, modifier = Modifier.size(OrbitTheme.icon.m))
        Spacer(Modifier.width(OrbitTheme.space.m))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = orbit.text, modifier = Modifier.weight(1f))
        Icon(OrbitIcons.ChevronRight, contentDescription = null, tint = orbit.faint)
    }
}
