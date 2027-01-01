package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.components.OrbitListRow
import com.hydrogen.ai.ui.components.OrbitPanel
import com.hydrogen.ai.ui.components.OrbitPanelTitle
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Comparing or changing a priority doesn't select a model or start a test. */
@Composable
internal fun PhoneModelComparison(selected: String, busy: Boolean, choose: (String) -> Unit) {
    val title = stringResource(R.string.phone_model_compare)
    var open by rememberSaveable { mutableStateOf(false) }
    OrbitListRow(title = title, subtitle = stringResource(R.string.phone_model_compare_hint),
        onClick = { open = true }, showChevron = true)
    if (!open) return
    val close = { open = false }
    OrbitPanel(onDismiss = close) {
        var revision by remember { mutableIntStateOf(0) }
        val inventory = rememberPhoneInventory(revision, replyBusy = busy)
        Column {
            OrbitPanelTitle(title, stringResource(R.string.ui_close), close)
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(OrbitTheme.space.l), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                PhoneBrowserEntry(enabled = !busy)
                InstalledPhoneChoices(inventory, "", selected, allowRemoval = !busy, onRemoved = { revision++ }) { id ->
                    if (!busy) { close(); choose(id) }
                }
            }
        }
    }
}
