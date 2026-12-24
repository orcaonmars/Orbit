package com.hydrogen.ai.desktop

import com.hydrogen.ai.ui.components.OrbitNote
import com.hydrogen.ai.ui.components.orbitToggle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The switch for the PC the owner is looking at. [pairing] names it, so the choice never carries over to another. */
@Composable
internal fun ChatSyncSection(sync: ChatSync, title: (String) -> String?, pairing: suspend () -> String?) {
    val view by sync.view.collectAsState()
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(sync) { sync.load() }
    ChatSyncCard(view, view.refused.filter { it in view.chosen }.mapNotNull(title), failed) { on ->
        scope.launch {
            failed = try {
                if (on) sync.turnOn(checkNotNull(pairing())) else sync.turnOff()
                false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                true
            }
        }
    }
}

@Composable
internal fun ChatSyncCard(view: ChatSyncView, refused: List<String>, failed: Boolean, onSwitch: (Boolean) -> Unit) {
    val resources = LocalResources.current
    DeskCard {
        Row(
            Modifier.fillMaxWidth().heightIn(min = OrbitTheme.space.touch)
                .orbitToggle(view.on, role = Role.Switch, onValueChange = onSwitch),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)
        ) {
            Text(resources.getString(R.string.chat_sync_title), Modifier.weight(1f), style = OrbitTheme.type.titleMedium)
            Switch(checked = view.on, onCheckedChange = null)
        }
        OrbitNote(resources.getString(R.string.chat_sync_detail), resources.getString(R.string.chat_sync_detail_details), style = OrbitTheme.type.bodyMedium)
        val status = when (view.state) {
            SyncState.OFF -> null
            SyncState.CONNECTING -> resources.getString(R.string.chat_sync_connecting)
            SyncState.ON -> if (view.chosen.isEmpty()) resources.getString(R.string.chat_sync_none)
                else resources.getQuantityString(R.plurals.chat_sync_count, view.chosen.size - refused.size, view.chosen.size - refused.size)
            SyncState.OFF_ON_PC -> resources.getString(R.string.chat_sync_off_on_pc)
            SyncState.UPDATE_PC -> resources.getString(R.string.chat_sync_update_pc)
            SyncState.OFFLINE -> resources.getString(R.string.chat_sync_offline)
        }
        if (status != null) Text(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.text)
        if (view.on && refused.isNotEmpty()) {
            DeskHint(resources.getString(R.string.chat_sync_refused, refused.joinToString(", ")))
        }
        if (failed) DeskProblem(resources.getString(R.string.chat_sync_save_failed))
    }
}
