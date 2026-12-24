package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitNote
import com.hydrogen.ai.ui.components.orbitToggle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydrogen.ai.R
import com.hydrogen.ai.mcp.McpNote
import com.hydrogen.ai.mcp.McpServer
import com.hydrogen.ai.mcp.McpServers
import com.hydrogen.ai.mcp.McpState
import com.hydrogen.ai.mcp.McpTrouble
import com.hydrogen.ai.mcp.SavedTool
import com.hydrogen.ai.mcp.SignInTrouble
import com.hydrogen.ai.mcp.ToolChoice
import com.hydrogen.ai.mcp.start
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonSize
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDivider
import com.hydrogen.ai.ui.components.OrbitIconButton
import com.hydrogen.ai.ui.components.OrbitListRow
import com.hydrogen.ai.ui.components.OrbitTextField
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Settings, Tools: which servers a model may use tools from, and what it may do without asking. */
@Composable
internal fun ToolServersDialog(servers: McpServers, onDismiss: () -> Unit) {
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    val state by servers.state.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<McpServer?>(null) }
    LaunchedEffect(servers) { servers.load() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = OrbitTheme.width.sheet).fillMaxWidth().padding(space.l).imePadding(),
            color = colors.surface, contentColor = colors.text, shape = OrbitTheme.shapes.xl) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = space.l),
                verticalArrangement = Arrangement.spacedBy(space.s)) {
                Row(Modifier.fillMaxWidth().padding(start = space.l, end = space.s, top = space.s),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.tools), Modifier.weight(1f).semantics { heading() }, style = OrbitTheme.type.titleMedium)
                    OrbitIconButton(OrbitIcons.Close, stringResource(R.string.ui_close), onDismiss)
                }
                OrbitNote(stringResource(R.string.tools_note), stringResource(R.string.tools_note_details),
                    Modifier.padding(horizontal = space.l))
                state.servers.forEach { server ->
                    OrbitListRow(server.name, { open = if (open == server.id) null else server.id },
                        subtitle = serverStatus(server, state), leadingIcon = OrbitIcons.Web, selected = open == server.id)
                    if (open == server.id) ServerPanel(server, state, servers) { removing = server }
                    OrbitDivider(Modifier.padding(horizontal = space.l))
                }
                if (state.loaded && state.servers.size < McpServers.MAX_SERVERS) AddServer(servers) { open = it }
            }
        }
    }
    removing?.let { server ->
        OrbitDialog(
            visible = true,
            title = stringResource(R.string.tools_remove_title, server.name),
            message = stringResource(R.string.tools_remove_note),
            confirmLabel = stringResource(R.string.tools_remove),
            dismissLabel = stringResource(R.string.saved_prompts_cancel),
            destructive = true,
            onConfirm = { removing = null; open = null; servers.start { remove(server.id) } },
            onDismiss = { removing = null }
        )
    }
}

@Composable
private fun serverStatus(server: McpServer, state: McpState): String = when {
    server.id in state.busy -> stringResource(R.string.tools_checking)
    state.notes[server.id] != null -> stringResource(R.string.tools_needs_attention)
    !server.enabled -> stringResource(R.string.tools_off)
    else -> pluralStringResource(R.plurals.tools_count, server.tools.size, server.tools.size)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ServerPanel(server: McpServer, state: McpState, servers: McpServers, onRemove: () -> Unit) {
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    val context = LocalContext.current
    val idle = server.id !in state.busy
    val note = state.notes[server.id]
    var noBrowser by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = space.l), verticalArrangement = Arrangement.spacedBy(space.s)) {
        // Only the part that names the server: what follows a question mark can be a secret.
        Text(server.url.substringBefore('?'), style = OrbitTheme.type.bodySmall, color = colors.muted)
        val problem = if (noBrowser) stringResource(R.string.tools_no_browser) else note?.let { stringResource(noteText(it, server)) }
        problem?.let {
            Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = OrbitTheme.type.bodyMedium, color = colors.negative)
        }
        Row(Modifier.fillMaxWidth().heightIn(min = space.row).orbitToggle(server.enabled, enabled = idle, role = Role.Switch) { on ->
            servers.start { setEnabled(server.id, on) }
        }, verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.tools_use_server), Modifier.weight(1f), style = OrbitTheme.type.bodyLarge)
            Switch(server.enabled, onCheckedChange = null, enabled = idle)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(space.s), verticalArrangement = Arrangement.spacedBy(space.s)) {
            val asked = note == McpNote.Server(McpTrouble.SIGN_IN) || note is McpNote.SignIn
            if (asked || !server.signedIn && !server.hasKey) OrbitButton(stringResource(R.string.tools_sign_in), {
                servers.start {
                    beginSignIn(server.id)?.let { page -> noBrowser = !openWebPage(context, page) }
                }
            }, style = if (asked) OrbitButtonStyle.Primary else OrbitButtonStyle.Secondary, size = OrbitButtonSize.M, enabled = idle)
            OrbitButton(stringResource(R.string.tools_check), { servers.start { check(server.id) } },
                style = OrbitButtonStyle.Secondary, size = OrbitButtonSize.M, enabled = idle)
            if (server.signedIn) OrbitButton(stringResource(R.string.tools_sign_out), { servers.start { signOut(server.id) } },
                style = OrbitButtonStyle.Ghost, size = OrbitButtonSize.M, enabled = idle)
            OrbitButton(stringResource(R.string.tools_remove), onRemove,
                style = OrbitButtonStyle.Ghost, size = OrbitButtonSize.M, enabled = idle)
        }
        server.tools.forEach { tool -> ToolRow(tool, idle) { choice -> servers.start { setChoice(server.id, tool.name, choice) } } }
    }
}

@Composable
private fun ToolRow(tool: SavedTool, enabled: Boolean, onChoice: (ToolChoice) -> Unit) {
    val space = OrbitTheme.space
    val name = tool.title ?: tool.name
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(space.s)) {
        Column(Modifier.weight(1f)) {
            Text(name, style = OrbitTheme.type.bodyMedium)
            if (tool.description.isNotEmpty()) Text(tool.description, style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Box {
            val now = stringResource(choiceText(tool.choice))
            val spoken = stringResource(R.string.tools_choice_named, name, now)
            OrbitButton(now, { menu = true }, Modifier.semantics { contentDescription = spoken },
                style = OrbitButtonStyle.Secondary, size = OrbitButtonSize.M, enabled = enabled)
            OrbitMenu(menu, { menu = false }) {
                ToolChoice.entries.forEach { choice ->
                    OrbitMenuItem({ Text(stringResource(choiceText(choice))) }, { menu = false; onChoice(choice) },
                        Modifier.semantics { selected = choice == tool.choice },
                        trailingIcon = if (choice == tool.choice) ({ Icon(OrbitIcons.Check, contentDescription = null) }) else null)
                }
            }
        }
    }
}

@Composable
private fun AddServer(servers: McpServers, onAdded: (String) -> Unit) {
    val space = OrbitTheme.space
    // The key is not saved with the screen, so it can't end up in Android's saved state.
    var address by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var refused by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = space.l), verticalArrangement = Arrangement.spacedBy(space.s)) {
        Text(stringResource(R.string.tools_add_title), Modifier.semantics { heading() }, style = OrbitTheme.type.titleSmall)
        OrbitTextField(address, { address = it.take(2048); refused = false }, stringResource(R.string.tools_address), Modifier.fillMaxWidth(),
            enabled = !working, placeholder = "https://", isError = refused,
            supportingText = if (refused) stringResource(R.string.tools_bad_address) else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
        OrbitTextField(name, { name = it.take(McpServers.MAX_NAME) }, stringResource(R.string.tools_name), Modifier.fillMaxWidth(), enabled = !working)
        OrbitTextField(key, { key = it.take(16_384) }, stringResource(R.string.tools_key), Modifier.fillMaxWidth(), enabled = !working,
            supportingText = stringResource(R.string.tools_key_note),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            visualTransformation = PasswordVisualTransformation())
        OrbitButton(stringResource(R.string.tools_add), {
            working = true
            servers.start {
                val before = state.value.servers.map { it.id }.toSet()
                val added = add(address, name, key)
                working = false
                refused = !added
                if (added) {
                    address = ""; name = ""; key = ""
                    state.value.servers.firstOrNull { it.id !in before }?.let { onAdded(it.id) }
                }
            }
        }, style = OrbitButtonStyle.Secondary, enabled = !working && address.isNotBlank(), loading = working)
    }
}

internal fun choiceText(choice: ToolChoice): Int = when (choice) {
    ToolChoice.ASK -> R.string.tools_ask
    ToolChoice.ALLOW -> R.string.tools_allow
    ToolChoice.DENY -> R.string.tools_deny
}

private fun noteText(note: McpNote, server: McpServer): Int = when (note) {
    is McpNote.Server -> troubleText(note.trouble, server.hasKey && !server.signedIn)
    is McpNote.SignIn -> when (note.trouble) {
        SignInTrouble.UNREACHABLE -> R.string.tools_sign_in_unreachable
        SignInTrouble.NOT_OFFERED -> R.string.tools_sign_in_not_offered
        SignInTrouble.NO_PKCE -> R.string.tools_sign_in_unsafe
        SignInTrouble.REFUSED -> R.string.tools_sign_in_refused
        SignInTrouble.CANCELLED -> R.string.tools_sign_in_cancelled
        SignInTrouble.EXPIRED -> R.string.tools_sign_in_expired
    }
    McpNote.Storage -> R.string.tools_not_saved
}

internal fun troubleText(trouble: McpTrouble, withKey: Boolean = false): Int = when (trouble) {
    McpTrouble.ADDRESS -> R.string.tools_bad_address
    McpTrouble.UNREACHABLE -> R.string.tools_unreachable
    McpTrouble.TIMEOUT -> R.string.tools_timeout
    McpTrouble.SIGN_IN -> if (withKey) R.string.tools_key_refused else R.string.tools_sign_in_needed
    McpTrouble.REFUSED -> R.string.tools_refused
    McpTrouble.NOT_FOUND -> R.string.tools_not_found
    McpTrouble.MOVED -> R.string.tools_moved
    McpTrouble.SERVER -> R.string.tools_server_error
    McpTrouble.UNREADABLE -> R.string.tools_unreadable
    McpTrouble.TOO_MUCH -> R.string.tools_too_much
    McpTrouble.DECLINED -> R.string.tools_declined
}
