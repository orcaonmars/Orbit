package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitSwitch
import com.hydrogen.ai.ui.components.orbitToggle
import com.hydrogen.ai.ui.components.OrbitNoticesOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydrogen.ai.data.LocalCrashReports
import com.hydrogen.ai.update.LocalUpdateCheck
import com.hydrogen.ai.update.UpdateCheck

import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.Flow
import kotlin.coroutines.cancellation.CancellationException
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.model.SettingsSearch
import com.hydrogen.ai.ui.components.OrbitDivider
import com.hydrogen.ai.ui.components.OrbitEmptyState
import com.hydrogen.ai.ui.components.OrbitListRow
import com.hydrogen.ai.ui.components.OrbitSearchField
import com.hydrogen.ai.ui.components.OrbitSectionHeader
import com.hydrogen.ai.ui.theme.OrbitTheme

internal object StudioSettingsSearchKeywords {
    val PERSONAL = listOf("profile", "instructions", "prompt", "name")
    val PROFILES = listOf("work", "private", "account", "switch", "separate")
    val MEMORY = listOf("remember", "facts", "context")
    val APPEARANCE = listOf("theme", "dark", "light", "font", "text", "follow-up questions", "followup", "suggestions", "chips", "voice", "full-screen")
    val MODELS = listOf("provider", "providers", "api", "key", "openai", "anthropic", "claude", "gemini", "ollama", "local")
    val DESKTOP = listOf("pc", "pair", "qr", "computer", "fleet", "tasks", "review", "plan", "approvals",
        "companion", "sharing", "lan", "local", "server", "address", "browse", "files", "folders")
    val TOOLS = listOf("mcp", "server", "servers", "plugins", "connectors", "permissions", "allow")
    val PRIVACY = listOf("data", "delete", "clear", "security")
    val BACKUP = listOf("save", "archive", "zip")
    val RESTORE = listOf("import", "recover", "unarchive")
    val EXPORT = listOf("markdown", "md", "share", "chats")
    val ABOUT = listOf("version", "license", "orbit")
    val UPDATES = listOf("update", "updates", "upgrade", "release", "github", "notification")
}

private data class SettingsDestination(
    val title: String,
    val subtitle: String? = null,
    val icon: ImageVector? = null,
    val open: () -> Unit,
    /** Opens a picker or a dialog right here instead of another page, so the row has no chevron. */
    val actsHere: Boolean = false,
    val searchKeywords: List<String> = emptyList(),
    /** Set for a row that is a switch. */
    val checked: Boolean? = null
)

internal fun settingsQueryMatches(query: TextFieldValue, vararg labels: String): Boolean {
    val composition = query.composition
    return if (composition == null) SettingsSearch.matches(query.text, *labels)
    else SettingsSearch.matchesComposing(query.text, composition.min, composition.max, *labels)
}

/** Searchable settings hub. All entries invoke existing pages, not placeholder actions. */
@Composable
fun StudioSettingsScreen(
    query: TextFieldValue,
    onQueryChange: (TextFieldValue) -> Unit,
    onPersonal: () -> Unit,
    onMemory: () -> Unit,
    onProfiles: (() -> Unit)? = null,
    onModels: () -> Unit,
    onBackups: (() -> Unit)? = null,
    onAppearance: (() -> Unit)?,
    onPrivacy: () -> Unit,
    onTools: (() -> Unit)? = null,
    onDesktop: () -> Unit,
    onAbout: () -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onOnlineBackup: (() -> Unit)? = null,
    onUsage: (() -> Unit)? = null,
    onSchedule: (() -> Unit)? = null,
    onImportHistory: (() -> Unit)? = null,
    onPasteChatCode: (() -> Unit)? = null,
    onExportMarkdown: () -> Unit,
    /** Off while the page slides away, so a second Back reaches what is under it. */
    backEnabled: Boolean = true,
    onDismiss: () -> Unit
) {
    val uiResources = LocalResources.current
    val lectureContext = LocalContext.current
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    val settingsTitle = stringResource(R.string.studio_settings)
    val updateRows = LocalUpdateCheck.current?.let { updateDestinations(it) }.orEmpty()
    val preferences = listOfNotNull(
        SettingsDestination(stringResource(R.string.studio_settings_personal),
            stringResource(R.string.studio_settings_personal_hint), OrbitIcons.Person, onPersonal,
            searchKeywords = StudioSettingsSearchKeywords.PERSONAL),
        SettingsDestination(stringResource(R.string.studio_settings_memory),
            stringResource(R.string.studio_settings_memory_hint), OrbitIcons.Memory, onMemory,
            searchKeywords = StudioSettingsSearchKeywords.MEMORY),
        if (onAppearance != null) SettingsDestination(stringResource(R.string.studio_settings_appearance),
            stringResource(R.string.studio_settings_appearance_hint), OrbitIcons.Contrast, onAppearance,
            searchKeywords = StudioSettingsSearchKeywords.APPEARANCE) else null,
        onProfiles?.let {
            SettingsDestination(stringResource(R.string.profiles), stringResource(R.string.profiles_hint), OrbitIcons.Folder, it,
                searchKeywords = StudioSettingsSearchKeywords.PROFILES)
        }
    )
    val sections = listOf(
        stringResource(R.string.studio_settings_preferences) to preferences,
        stringResource(R.string.studio_settings_connections) to listOfNotNull(
            SettingsDestination(stringResource(R.string.studio_settings_models),
                stringResource(R.string.studio_settings_models_hint), OrbitIcons.Key, onModels,
                searchKeywords = StudioSettingsSearchKeywords.MODELS),
            onBackups?.let {
                SettingsDestination(stringResource(R.string.studio_settings_backups),
                    stringResource(R.string.studio_settings_backups_hint), OrbitIcons.Refresh, it,
                    searchKeywords = listOf("fallback", "relay", "switch", "busy", "quota", "rate limit"))
            },
            onTools?.let {
                SettingsDestination(stringResource(R.string.tools), stringResource(R.string.tools_hint), OrbitIcons.Tune, it,
                    searchKeywords = StudioSettingsSearchKeywords.TOOLS)
            },
            onSchedule?.let {
                SettingsDestination(stringResource(R.string.schedule), stringResource(R.string.schedule_hint), OrbitIcons.Calendar, it,
                    searchKeywords = listOf("automatic", "daily", "morning", "reminder", "timer", "repeat"))
            },
            SettingsDestination(stringResource(R.string.lecture_title), stringResource(R.string.lecture_settings_hint), OrbitIcons.Book,
                { lectureContext.startActivity(android.content.Intent(lectureContext, com.hydrogen.ai.lecture.LectureActivity::class.java)) },
                actsHere = true, searchKeywords = listOf("lecture", "class", "recording", "transcript", "notes", "flashcards")),
            SettingsDestination(stringResource(R.string.studio_settings_desktop),
                stringResource(R.string.studio_settings_desktop_hint), OrbitIcons.Computer, onDesktop,
                searchKeywords = StudioSettingsSearchKeywords.DESKTOP)
        ),
        stringResource(R.string.studio_settings_data) to listOfNotNull(
            SettingsDestination(stringResource(R.string.studio_settings_privacy),
                stringResource(R.string.studio_settings_privacy_hint), OrbitIcons.Shield, onPrivacy,
                searchKeywords = StudioSettingsSearchKeywords.PRIVACY),
            LocalCrashReports.current?.let { reports ->
                SettingsDestination(stringResource(R.string.crash_report_setting),
                    stringResource(R.string.crash_report_setting_hint), OrbitIcons.File, { reports.allow(!reports.enabled) },
                    searchKeywords = listOf("crash", "report", "diagnostics", "privacy"), checked = reports.enabled)
            },
            onUsage?.let {
                SettingsDestination(stringResource(R.string.usage), stringResource(R.string.usage_hint), OrbitIcons.Info, it,
                    searchKeywords = listOf("cost", "spend", "money", "tokens", "bill", "price"))
            },
            SettingsDestination(stringResource(R.string.studio_settings_backup),
                stringResource(R.string.studio_settings_backup_hint), OrbitIcons.Archive, onBackup, actsHere = true,
                searchKeywords = StudioSettingsSearchKeywords.BACKUP),
            SettingsDestination(stringResource(R.string.studio_settings_restore),
                stringResource(R.string.studio_settings_restore_hint), OrbitIcons.Unarchive, onRestore, actsHere = true,
                searchKeywords = StudioSettingsSearchKeywords.RESTORE),
            onOnlineBackup?.let {
                SettingsDestination(stringResource(R.string.online_backup), stringResource(R.string.online_backup_hint), OrbitIcons.Web, it,
                    searchKeywords = listOf("webdav", "nextcloud", "cloud", "encrypted", "restore"))
            },
            onImportHistory?.let {
                SettingsDestination(uiResources.getString(R.string.ui_import_chats), uiResources.getString(R.string.ui_choose_conversations_json_from_a_chatgpt_export_or_a),
                    OrbitIcons.Book, it, actsHere = true, searchKeywords = listOf("history", "transfer", "migrate", "zip"))
            },
            onPasteChatCode?.let {
                SettingsDestination(uiResources.getString(R.string.ui_paste_a_share_code), uiResources.getString(R.string.ui_add_a_chat_copied_from_orbit_desktop_text_only),
                    OrbitIcons.Copy, it, actsHere = true, searchKeywords = listOf("history", "transfer", "desktop", "import"))
            },
            SettingsDestination(stringResource(R.string.studio_settings_export),
                stringResource(R.string.studio_settings_export_hint), OrbitIcons.File, onExportMarkdown, actsHere = true,
                searchKeywords = StudioSettingsSearchKeywords.EXPORT)
        ),
        stringResource(R.string.studio_settings_information) to updateRows + listOf(
            SettingsDestination(stringResource(R.string.studio_settings_about), icon = OrbitIcons.Info, open = onAbout,
                searchKeywords = StudioSettingsSearchKeywords.ABOUT)
        )
    ).map { (section, rows) ->
        section to rows.filter {
            settingsQueryMatches(query, section, it.title, it.subtitle.orEmpty(), *it.searchKeywords.toTypedArray())
        }
    }.filter { it.second.isNotEmpty() }

    // Drawn in the activity window rather than a Dialog: a full-screen Dialog window on Android 15 (enforced
    // edge-to-edge) was sized to the display while its frame started below the status bar, clipping the last rows.
    // Predictive back: the page shrinks and fades with the swipe, and a cancelled swipe springs it back.
    var backProgress by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(backEnabled) { progress: Flow<BackEventCompat> ->
        try {
            progress.collect { backProgress = it.progress }
            onDismiss()
        } catch (cancelled: CancellationException) {
            backProgress = 0f
            throw cancelled
        }
    }
    Surface(
        modifier = Modifier.fillMaxSize().semantics { paneTitle = settingsTitle }.graphicsLayer {
            val scale = 1f - 0.1f * backProgress
            scaleX = scale
            scaleY = scale
            alpha = 1f - 0.3f * backProgress
        },
        color = colors.bg,
        contentColor = colors.text
    ) {
        OrbitNoticesOver { SettingsViewport { results ->
            Row(Modifier.widthIn(max = OrbitTheme.width.page).fillMaxWidth().padding(horizontal = space.l, vertical = space.s),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(space.s)) {
                Text(settingsTitle, style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).semantics { heading() })
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.studio_settings_done)) }
            }
            OrbitSearchField(query, onQueryChange, stringResource(R.string.studio_settings_search),
                stringResource(R.string.studio_settings_clear_search),
                modifier = Modifier.widthIn(max = OrbitTheme.width.page).padding(horizontal = space.l, vertical = space.s))
            Column(results.widthIn(max = OrbitTheme.width.page).fillMaxWidth()
                .padding(horizontal = space.l, vertical = space.s),
                verticalArrangement = Arrangement.spacedBy(space.xs)) {
                if (sections.isEmpty()) {
                    OrbitEmptyState(stringResource(R.string.studio_settings_no_results),
                        stringResource(R.string.studio_settings_search_hint),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
                sections.forEach { (title, rows) ->
                    Column {
                        OrbitSectionHeader(label = title, modifier = Modifier.padding(horizontal = space.xs))
                        Surface(shape = OrbitTheme.shapes.l, color = colors.surface,
                            modifier = Modifier.fillMaxWidth()) {
                            Column {
                                rows.forEachIndexed { index, destination ->
                                    if (index > 0) OrbitDivider(Modifier.padding(horizontal = space.l))
                                    if (destination.checked != null) SettingsSwitchRow(destination, destination.checked)
                                    else OrbitListRow(destination.title, destination.open,
                                        subtitle = destination.subtitle, leadingIcon = destination.icon, showChevron = !destination.actsHere)
                                }
                            }
                        }
                    }
                }
            }
        } }
    }
}

@Composable
private fun updateDestinations(updates: UpdateCheck): List<SettingsDestination> {
    val context = LocalContext.current
    val state by updates.state.collectAsStateWithLifecycle()
    val allowed = state.allowed == true
    return listOfNotNull(
        state.available?.takeIf { allowed }?.let {
            SettingsDestination(stringResource(R.string.update_available, it), stringResource(R.string.update_open_page),
                OrbitIcons.Info, { openReleasePage(context) }, searchKeywords = StudioSettingsSearchKeywords.UPDATES)
        },
        SettingsDestination(stringResource(R.string.update_setting), stringResource(R.string.update_setting_hint),
            OrbitIcons.Refresh, { updates.allow(!allowed) }, searchKeywords = StudioSettingsSearchKeywords.UPDATES, checked = allowed)
    )
}

/** Laid out like [OrbitListRow], with the switch where the chevron would be. */
@Composable
private fun SettingsSwitchRow(row: SettingsDestination, checked: Boolean) {
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = space.row)
            .orbitToggle(value = checked, role = Role.Switch) { row.open() }
            .padding(horizontal = space.l, vertical = space.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(space.m)
    ) {
        row.icon?.let {
            Box(Modifier.size(36.dp).clip(CircleShape).background(colors.surface2), contentAlignment = Alignment.Center) {
                Icon(it, contentDescription = null, modifier = Modifier.size(OrbitTheme.icon.m), tint = colors.muted)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(space.xxs)) {
            Text(row.title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge)
            row.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.muted) }
        }
        OrbitSwitch(checked)
    }
}

/** Keep search pinned only when the title, field and a useful part of the list fit together. */
@Composable
private fun SettingsViewport(content: @Composable (Modifier) -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
    ) {
        // The title, the search field and about five rows of text, at the reader's text size.
        val pinnedHeight = with(LocalDensity.current) { OrbitTheme.type.bodyLarge.lineHeight.toDp() } * 8
        val short = maxHeight < pinnedHeight
        val page = rememberScrollState()
        val list = rememberScrollState()
        Column(
            modifier = Modifier.fillMaxSize().then(if (short) Modifier.verticalScroll(page) else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            content(if (short) Modifier else Modifier.weight(1f).verticalScroll(list))
        }
    }
}
