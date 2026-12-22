package com.hydrogen.ai.ui

import android.content.res.Resources
import androidx.compose.ui.platform.LocalResources

import com.hydrogen.ai.ui.components.OrbitEmptyState
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.model.LocalServerPresets
import com.hydrogen.ai.model.ModelCatalogSearch
import com.hydrogen.ai.model.ModelDisplayName
import com.hydrogen.ai.model.ProviderPresets
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.model.SavedConnections
import com.hydrogen.ai.ui.components.OrbitSearchField
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * Opened by tapping the model name in the header. Two levels, like a desktop model menu:
 * 1. Favorites, the three most recent models and the list of providers.
 * 2. Every saved model for one provider.
 * Rows stay quiet: a name, where it runs and a check on the one in use. Favorite, rename and delete sit behind one
 * "more" button per row, and a provider has its own "more" button to delete it with all its models, so the sheet
 * reads as a list of choices rather than a toolbar. Deleting always asks first. Deleting what is in use switches to
 * another saved model first, and is refused when nothing else is saved. A hidden model stays saved and searchable, and
 * is listed only after "Show hidden models".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionSwitcherSheet(
    current: RelayConfig,
    connections: List<SavedConnection>,
    loading: Boolean,
    problem: String?,
    onRetry: () -> Unit,
    onSwitch: (SavedConnection) -> Unit,
    /** The model already in use was tapped. That settles a chat still waiting for a choice and changes nothing else. */
    onKeepCurrent: () -> Unit,
    /** Confirmed: drop one saved model. [replacement] is set when it was in use and Orbit must switch first. */
    onRemove: (connection: SavedConnection, replacement: SavedConnection?) -> Unit,
    /** Confirmed: drop every saved model on one provider and the key saved for it. */
    onRemoveProvider: (models: List<SavedConnection>, replacement: SavedConnection?) -> Unit,
    onRename: (SavedConnection) -> Unit,
    onPin: (SavedConnection) -> Unit,
    onHide: (SavedConnection) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val uiResources = LocalResources.current
    val haptics = LocalHapticFeedback.current
    val orbit = OrbitTheme.colors
    val motion = OrbitTheme.motion
    val space = OrbitTheme.space
    var query by rememberSaveable { mutableStateOf("") }
    var selectedServer by rememberSaveable { mutableStateOf<String?>(null) }
    var showHidden by rememberSaveable { mutableStateOf(false) }
    val shown = remember(connections, current) { SavedConnections.shown(connections, current) }
    val groups = remember(connections, current) { orderProviders(groupByServer(connections), current) }
    var deletingModel by remember { mutableStateOf<SavedConnection?>(null) }
    var deletingProvider by remember { mutableStateOf<Pair<String, List<SavedConnection>>?>(null) }
    val chosen = groups.firstOrNull { it.first == selectedServer }
    val searchable = chosen?.second ?: connections
    val matches = remember(searchable, query) { searchConnections(searchable, query) }
    val serverOf = remember(groups) {
        groups.flatMap { (server, models) -> models.map { it.key to server } }.toMap()
    }
    val multipleLocalServers = remember(groups) {
        groups.count { isLocalConnection(it.second.first()) } > 1
    }
    val goBack = { selectedServer = null; query = "" }
    ModalBottomSheet(
        modifier = Modifier.orbitLift(),
        onDismissRequest = { if (chosen != null) goBack() else onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = space.l)
                .padding(bottom = space.xxl)
                .animateContentSize(motion.panel())
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().heightIn(min = OrbitTheme.space.touch)
            ) {
                AnimatedVisibility(visible = chosen != null, enter = fadeIn(motion.enter()), exit = fadeOut(motion.tap())) {
                    IconButton(modifier = Modifier.size(OrbitTheme.space.touch), onClick = goBack) {
                        Icon(
                            OrbitIcons.ArrowBack,
                            contentDescription = stringResource(R.string.switcher_back_services),
                            tint = orbit.text,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Text(
                    chosen?.let { providerName(it.first, isLocalConnection(it.second.first()), multipleLocalServers, uiResources) }
                        ?: stringResource(R.string.switcher_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = OrbitTheme.space.xs)
                        .semantics { heading() }
                )
                if (chosen != null) {
                    ProviderMenu(
                        name = providerName(chosen.first, isLocalConnection(chosen.second.first()), multipleLocalServers, uiResources),
                        onDelete = { deletingProvider = chosen }
                    )
                }
            }
            SwitcherStatus(loading, problem, connections.isEmpty(), onRetry)
            if (searchable.size > 5 || query.isNotEmpty()) {
                Spacer(Modifier.height(space.s))
                OrbitSearchField(
                    value = query,
                    onValueChange = { query = it },
                    label = stringResource(R.string.switcher_search),
                    clearDescription = stringResource(R.string.switcher_clear_search)
                )
            }
            if (searchable.isNotEmpty() && matches.isEmpty()) {
                Text(
                    stringResource(R.string.switcher_no_matches),
                    style = MaterialTheme.typography.bodyMedium,
                    color = orbit.muted,
                    modifier = Modifier.padding(vertical = space.xxl, horizontal = space.xs)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            val showModels: @Composable (List<SavedConnection>, Boolean) -> Unit = { models, withServer ->
                models.forEach { connection ->
                    val selected = SavedConnections.isCurrent(connection, current)
                    ModelRow(
                        connection = connection,
                        selected = selected,
                        caption = if (withServer) {
                            serverOf[connection.key]?.let { providerName(it, isLocalConnection(connection), multipleLocalServers, uiResources) }
                        } else null,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            if (selected) onKeepCurrent() else onSwitch(connection)
                            onDismiss()
                        },
                        onRemove = { deletingModel = connection },
                        onRename = { onRename(connection) },
                        onPin = { onPin(connection) },
                        onHide = { onHide(connection) }
                    )
                }
            }
            val showHiddenModels: @Composable (List<SavedConnection>, Boolean) -> Unit = { models, withServer ->
                if (models.isNotEmpty()) {
                    HiddenModelsRow(models.size, showHidden) { showHidden = !showHidden }
                    if (showHidden) showModels(models, withServer)
                }
            }
            AnimatedContent(
                targetState = chosen?.first,
                transitionSpec = {
                    val forward = targetState != null
                    (slideInHorizontally(motion.enter()) { w -> if (forward) w / 30 else -w / 30 } + fadeIn(motion.enter()))
                        .togetherWith(fadeOut(motion.tap()))
                        .using(androidx.compose.animation.SizeTransform { _, _ -> motion.panel() })
                },
                label = "switcher-level"
            ) { server ->
                Column(Modifier.fillMaxWidth()) {
                    val level = groups.firstOrNull { it.first == server }
                    if (level != null) {
                        Spacer(Modifier.height(space.xs))
                        val found = SavedConnections.favoritesFirst(matches.filter { it in level.second })
                        if (query.isNotBlank()) showModels(found, false) else {
                            showModels(found.filter { it in shown }, false)
                            showHiddenModels(found.filterNot { it in shown }, false)
                        }
                    } else if (query.isNotBlank()) {
                        groups.forEach { (name, models) ->
                            val found = models.filter { it in matches }
                            if (found.isNotEmpty()) {
                                val local = isLocalConnection(found.first())
                                ServerLabel(providerName(name, local, multipleLocalServers, uiResources), local)
                                showModels(found, false)
                            }
                        }
                    } else if (connections.isNotEmpty()) {
                        val favorites = shown.filter { it.pinned }
                        if (favorites.isNotEmpty()) {
                            SectionLabel(stringResource(R.string.switcher_favorites))
                            showModels(favorites, true)
                        }
                        val recent = shown.filterNot { it.pinned }.take(3)
                        if (recent.isNotEmpty()) {
                            SectionLabel(stringResource(R.string.switcher_recent))
                            showModels(recent, true)
                        }
                        // A provider whose models are all hidden leaves the list too; they are under the row below it.
                        val providers = groups.filter { (_, models) -> models.any { it in shown } }
                        if (providers.isNotEmpty()) SectionLabel(stringResource(R.string.switcher_services))
                        providers.forEach { (name, models) ->
                            ProviderRow(
                                server = name,
                                local = isLocalConnection(models.first()),
                                multipleLocal = multipleLocalServers,
                                count = models.count { it in shown },
                                favorites = models.count { it.pinned },
                                active = models.any { SavedConnections.isCurrent(it, current) },
                                onClick = { selectedServer = name; query = "" },
                                onDelete = { deletingProvider = name to models }
                            )
                        }
                        showHiddenModels(connections.filterNot { it in shown }, true)
                    }
                }
            }
            Spacer(Modifier.height(space.s))
            HorizontalDivider(thickness = 1.dp, color = orbit.line)
            Spacer(Modifier.height(space.xs))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(OrbitTheme.shapes.m)
                    .clickable(role = Role.Button, onClick = onOpenSettings)
                    .heightIn(min = OrbitTheme.space.row)
                    .padding(horizontal = OrbitTheme.space.m)
            ) {
                Icon(OrbitIcons.Tune, contentDescription = null, tint = orbit.muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(OrbitTheme.space.m))
                Text(
                    stringResource(R.string.switcher_manage),
                    style = MaterialTheme.typography.bodyLarge,
                    color = orbit.text,
                    modifier = Modifier.weight(1f)
                )
                Icon(OrbitIcons.ChevronRight, contentDescription = null, tint = orbit.faint,
                    modifier = Modifier.size(18.dp))
            }
        }
    }

    deletingModel?.let { target ->
        val inUse = SavedConnections.isCurrent(target, current)
        val replacement = if (inUse) SavedConnections.replacementFor(connections, listOf(target)) else null
        val name = displayName(target)
        DeleteDialog(
            title = if (inUse && replacement == null) uiResources.getString(R.string.ui_can_t_delete_this_model) else uiResources.getString(R.string.ui_delete, name),
            body = deleteModelText(uiResources, name, inUse, replacement?.let(::displayName)),
            canDelete = !inUse || replacement != null,
            onConfirm = {
                deletingModel = null
                onRemove(target, replacement)
            },
            onDismiss = { deletingModel = null }
        )
    }

    deletingProvider?.let { (server, models) ->
        val inUse = models.any { SavedConnections.isCurrent(it, current) }
        val replacement = if (inUse) SavedConnections.replacementFor(connections, models) else null
        val name = providerName(server, isLocalConnection(models.first()), multipleLocalServers, uiResources)
        DeleteDialog(
            title = if (inUse && replacement == null) uiResources.getString(R.string.ui_can_t_delete_this_provider) else uiResources.getString(R.string.ui_delete, name),
            body = deleteProviderText(uiResources, name, models.size, inUse, replacement?.let(::displayName)),
            canDelete = !inUse || replacement != null,
            onConfirm = {
                deletingProvider = null
                if (selectedServer == server) goBack()
                onRemoveProvider(models, replacement)
            },
            onDismiss = { deletingProvider = null }
        )
    }
}

@Composable
internal fun SwitcherStatus(loading: Boolean, problem: String?, empty: Boolean, onRetry: () -> Unit) {
    val uiResources = LocalResources.current
    val status = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
    when {
        loading -> Text(uiResources.getString(R.string.ui_opening_saved_models), status, style = OrbitTheme.type.bodyMedium,
            color = OrbitTheme.colors.muted)
        problem != null -> {
            Text(problem, status, style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.negative)
            TextButton(onClick = onRetry) { Text(uiResources.getString(R.string.ui_reload_saved_models)) }
        }
        empty -> OrbitEmptyState(uiResources.getString(R.string.ui_no_saved_models), uiResources.getString(R.string.ui_connect_a_service_to_start_you_can_switch_between))
    }
}

private fun displayName(connection: SavedConnection): String =
    connection.label.ifBlank { ModelDisplayName.friendly(connection.modelId) }

/** Keep model and provider names unchanged while localizing the removal disclosure. */
internal fun deleteModelText(resources: Resources, name: String, inUse: Boolean, replacement: String?): String = when {
    inUse && replacement == null -> resources.getString(R.string.locale_is_the_only_saved_model_and_orbit_needs, name)
    inUse -> resources.getString(R.string.locale_is_in_use_so_orbit_will_switch_to, name, replacement)
    else -> resources.getString(R.string.locale_leaves_this_list_your_chats_and_the_saved, name)
}

internal fun deleteProviderText(resources: Resources, name: String, count: Int, inUse: Boolean, replacement: String?): String = when {
    inUse && replacement == null -> resources.getString(R.string.locale_every_saved_model_is_on_and_orbit_needs, name)
    count == 1 && inUse -> resources.getString(R.string.locale_this_removes_its_saved_model_and_any_api_1bb4c5a, name, replacement)
    count == 1 -> resources.getString(R.string.locale_this_removes_its_saved_model_and_any_api, name)
    inUse -> resources.getString(R.string.locale_this_removes_its_saved_models_and_any_api_266dce1, count, name, replacement)
    else -> resources.getString(R.string.locale_this_removes_its_saved_models_and_any_api, count, name)
}

/** The provider in use comes first; the rest keep most recent first. */
internal fun orderProviders(
    groups: List<Pair<String, List<SavedConnection>>>,
    current: RelayConfig
): List<Pair<String, List<SavedConnection>>> {
    val active = groups.filter { (_, models) -> models.any { SavedConnections.isCurrent(it, current) } }
    return active + groups.filterNot { it in active }
}

@Composable
private fun DeleteDialog(
    title: String,
    body: String,
    canDelete: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val uiResources = LocalResources.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            if (canDelete) {
                TextButton(onClick = onConfirm) { Text(uiResources.getString(R.string.saved_prompts_delete), color = MaterialTheme.colorScheme.error) }
            } else {
                TextButton(onClick = onDismiss) { Text(uiResources.getString(R.string.ui_ok)) }
            }
        },
        dismissButton = if (canDelete) {
            { TextButton(onClick = onDismiss) { Text(uiResources.getString(R.string.saved_prompts_cancel)) } }
        } else null
    )
}

@Composable
private fun ProviderMenu(name: String, onDelete: () -> Unit) {
    val uiResources = LocalResources.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(modifier = Modifier.size(OrbitTheme.space.touch), onClick = { open = true }) {
            Icon(OrbitIcons.MoreHorizontal, contentDescription = uiResources.getString(R.string.ui_options_for, name), tint = OrbitTheme.colors.muted,
                modifier = Modifier.size(20.dp))
        }
        OrbitMenu(expanded = open, onDismissRequest = { open = false }) {
            DeleteMenuItem(uiResources.getString(R.string.ui_delete_provider), uiResources.getString(R.string.ui_delete_6f9c757, name)) { open = false; onDelete() }
        }
    }
}

@Composable
private fun DeleteMenuItem(label: String, description: String, onClick: () -> Unit) {
    OrbitMenuItem(
        text = { Text(label, color = MaterialTheme.colorScheme.error) },
        leadingIcon = {
            Icon(OrbitIcons.Delete, contentDescription = description, tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(18.dp))
        },
        onClick = onClick
    )
}

/**
 * A single private address reads as "Local server", not as an IP the owner has to decode. When multiple local
 * servers are saved, each keeps its distinct server label so rows and menus don't collide.
 */
internal fun providerName(server: String, local: Boolean, multipleLocal: Boolean = false, resources: Resources? = null): String {
    if (local && !multipleLocal) return resources?.getString(R.string.ui_local_server) ?: "Local server"
    if (resources == null) return server
    val web = server.endsWith(", web search")
    val name = server.removeSuffix(", web search")
    val label = when {
        name == "Server" -> resources.getString(R.string.ui_server)
        name.startsWith("Relay, ") -> resources.getString(R.string.ui_relay, name.removePrefix("Relay, "))
        else -> name
    }
    return if (web) resources.getString(R.string.ui_web_search, label) else label
}

internal fun searchConnections(connections: List<SavedConnection>, query: String): List<SavedConnection> {
    return connections.filter { connection ->
        ModelCatalogSearch.matches(
            listOfNotNull(
                connection.label,
                connection.modelId,
                ModelDisplayName.friendly(connection.modelId),
                SavedConnections.serverLabel(connection),
                savedProviderEndpoint(connection),
                "Local server".takeIf { isLocalConnection(connection) }
            ),
            query
        )
    }
}

/** Group by actual route and endpoint, not a display hostname that could conceal separate services. */
internal fun groupByServer(connections: List<SavedConnection>): List<Pair<String, List<SavedConnection>>> {
    val endpoints = connections.groupBy { connection ->
        connection.route to if (connection.route == ProviderRoute.GOOGLE_AI_STUDIO_DIRECT) {
            "google-direct"
        } else ProviderPresets.endpointIdentity(connection.baseUrl)
    }.values.toList()
    val baseLabels = endpoints.map { SavedConnections.serverLabel(it.first()) }
    val baseCounts = baseLabels.groupingBy { it }.eachCount()
    // When distinct endpoints share a host label, show the actual safe endpoint rather than
    // arbitrary numbers that change whenever the recently-used order changes.
    val labels = endpoints.mapIndexed { index, models ->
        if ((baseCounts[baseLabels[index]] ?: 0) > 1) savedProviderEndpoint(models.first())
        else baseLabels[index]
    }
    val labelCounts = labels.groupingBy { it }.eachCount()
    val seen = mutableMapOf<String, Int>()
    return endpoints.mapIndexed { index, models ->
        val label = labels[index]
        val occurrence = (seen[label] ?: 0) + 1
        seen[label] = occurrence
        val distinctLabel = if ((labelCounts[label] ?: 0) > 1) "$label ($occurrence)" else label
        distinctLabel to models
    }
}

private fun isLocalConnection(connection: SavedConnection): Boolean =
    connection.route != ProviderRoute.GOOGLE_AI_STUDIO_DIRECT &&
        LocalServerPresets.isPrivateServer(connection.baseUrl)

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = OrbitTheme.colors.muted,
        modifier = Modifier
            .padding(start = OrbitTheme.space.m, top = OrbitTheme.space.l, bottom = OrbitTheme.space.xs)
            .semantics { heading() }
    )
}

@Composable
private fun ServerLabel(server: String, local: Boolean) {
    val uiResources = LocalResources.current
    val orbit = OrbitTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = OrbitTheme.space.m, end = OrbitTheme.space.m, top = OrbitTheme.space.l, bottom = OrbitTheme.space.xs)
            .semantics(mergeDescendants = true) { heading() }
    ) {
        Icon(
            if (local) OrbitIcons.Computer else OrbitIcons.Cloud,
            contentDescription = if (local) uiResources.getString(R.string.ui_on_your_network) else uiResources.getString(R.string.ui_remote_server),
            tint = orbit.faint,
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(OrbitTheme.space.s))
        Text(
            server,
            style = MaterialTheme.typography.labelMedium,
            color = orbit.faint
        )
    }
}

@Composable
private fun ProviderRow(
    server: String,
    local: Boolean,
    multipleLocal: Boolean,
    count: Int,
    favorites: Int,
    active: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val uiResources = LocalResources.current
    val orbit = OrbitTheme.colors
    val title = providerName(server, local, multipleLocal, uiResources)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(OrbitTheme.shapes.m)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = OrbitTheme.space.row)
            .padding(start = OrbitTheme.space.m, top = OrbitTheme.space.s, bottom = OrbitTheme.space.s)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(36.dp)
                .clip(OrbitTheme.shapes.s)
                .background(orbit.surface2)
        ) {
            Icon(
                if (local) OrbitIcons.Computer else OrbitIcons.Cloud,
                contentDescription = if (local) uiResources.getString(R.string.ui_on_your_network) else uiResources.getString(R.string.ui_remote_server),
                tint = orbit.muted,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(OrbitTheme.space.m))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = orbit.text
            )
            val detail = listOfNotNull(
                server.takeIf { local && title != server },
                pluralStringResource(R.plurals.switcher_model_count, count, count),
                (if (favorites == 1) "1 favorite" else "$favorites favorites").takeIf { favorites > 0 },
                stringResource(R.string.switcher_in_use).takeIf { active }
            ).joinToString(", ")
            Text(detail, style = MaterialTheme.typography.labelMedium, color = orbit.muted)
        }
        ProviderMenu(name = title, onDelete = onDelete)
    }
}

/** Opens and closes the hidden models of the list it ends. */
@Composable
internal fun HiddenModelsRow(count: Int, open: Boolean, onToggle: () -> Unit) {
    val orbit = OrbitTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(OrbitTheme.shapes.m)
            .clickable(role = Role.Button, onClick = onToggle)
            .heightIn(min = OrbitTheme.space.row)
            .padding(horizontal = OrbitTheme.space.m)
    ) {
        Icon(if (open) OrbitIcons.EyeOff else OrbitIcons.Eye, contentDescription = null, tint = orbit.muted,
            modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(OrbitTheme.space.m))
        Text(
            if (open) stringResource(R.string.switcher_hide_hidden)
            else pluralStringResource(R.plurals.switcher_show_hidden, count, count),
            style = MaterialTheme.typography.bodyMedium,
            color = orbit.muted,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
internal fun ModelRow(
    connection: SavedConnection,
    selected: Boolean,
    caption: String?,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    onRename: () -> Unit,
    onPin: () -> Unit,
    onHide: () -> Unit
) {
    val uiResources = LocalResources.current
    val orbit = OrbitTheme.colors
    val name = ModelDisplayName.friendly(connection.modelId)
    val title = displayName(connection)
    var menuOpen by remember { mutableStateOf(false) }
    // The sheet sits on the sidebar color. In Paper, surface-2 is within a shade of it, so the selected row uses the
    // lighter surface there; in Night and Midnight surface-2 is the step up.
    val selectedBand = if (orbit.dark) orbit.surface2 else orbit.surface
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(OrbitTheme.shapes.m)
            .background(if (selected) selectedBand else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = OrbitTheme.space.row)
            .padding(start = OrbitTheme.space.m)
    ) {
        Column(modifier = Modifier.weight(1f).padding(vertical = OrbitTheme.space.s)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = orbit.text,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (connection.pinned) {
                    Spacer(Modifier.width(OrbitTheme.space.xs))
                    Icon(OrbitIcons.StarFilled, contentDescription = uiResources.getString(R.string.ui_favorite), tint = orbit.faint,
                        modifier = Modifier.size(12.dp))
                }
                if (connection.needsKey) {
                    Spacer(Modifier.width(OrbitTheme.space.xs))
                    Icon(OrbitIcons.Key, contentDescription = uiResources.getString(R.string.ui_uses_a_key), tint = orbit.faint,
                        modifier = Modifier.size(12.dp))
                }
            }
            val detail = listOfNotNull(
                name.takeIf { connection.label.isNotBlank() },
                caption,
                uiResources.getString(R.string.switcher_hidden).takeIf { connection.hidden },
                connection.reasoningMode.label.takeIf { connection.reasoningMode != ReasoningMode.AUTO }
            ).joinToString(", ")
            if (detail.isNotBlank()) {
                Text(detail, style = MaterialTheme.typography.labelMedium, color = orbit.muted)
            }
        }
        if (selected) {
            Icon(OrbitIcons.Check, contentDescription = uiResources.getString(R.string.switcher_in_use), tint = orbit.accent,
                modifier = Modifier.size(18.dp))
        }
        Box {
            IconButton(modifier = Modifier.size(OrbitTheme.space.touch), onClick = { menuOpen = true }) {
                Icon(OrbitIcons.MoreHorizontal, contentDescription = uiResources.getString(R.string.ui_options_for, title), tint = orbit.muted,
                    modifier = Modifier.size(20.dp))
            }
            OrbitMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                OrbitMenuItem(
                    text = { Text(if (connection.pinned) uiResources.getString(R.string.ui_remove_from_favorites) else uiResources.getString(R.string.ui_add_to_favorites)) },
                    leadingIcon = {
                        Icon(
                            if (connection.pinned) OrbitIcons.StarFilled else OrbitIcons.StarOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    onClick = { menuOpen = false; onPin() }
                )
                OrbitMenuItem(
                    text = { Text(uiResources.getString(R.string.ui_rename)) },
                    leadingIcon = {
                        Icon(OrbitIcons.Edit, contentDescription = uiResources.getString(R.string.ui_rename_9b09e0, title), modifier = Modifier.size(18.dp))
                    },
                    onClick = { menuOpen = false; onRename() }
                )
                OrbitMenuItem(
                    text = { Text(uiResources.getString(if (connection.hidden) R.string.switcher_show_model else R.string.switcher_hide_model)) },
                    leadingIcon = {
                        Icon(if (connection.hidden) OrbitIcons.Eye else OrbitIcons.EyeOff, contentDescription = null,
                            modifier = Modifier.size(18.dp))
                    },
                    onClick = { menuOpen = false; onHide() }
                )
                DeleteMenuItem(uiResources.getString(R.string.saved_prompts_delete), uiResources.getString(R.string.ui_delete_6f9c757, title)) { menuOpen = false; onRemove() }
            }
        }
    }
}
