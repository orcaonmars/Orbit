package com.hydrogen.ai.desktop

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.theme.OrbitCodeStyle
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

@Composable
internal fun DeskFilePanel(
    pc: String,
    page: DeskFilePage,
    busy: Boolean,
    onClose: () -> Unit,
    onFolders: () -> Unit,
    onChoose: (DeskFilePage.Options, DeskFileChoice) -> Unit,
    onCheck: (DeskFilePage.Waiting) -> Unit
) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val scroll = rememberLazyListState()
    LaunchedEffect(page) { scroll.scrollToItem(0) }
    val blocks = remember(page) { (page as? DeskFilePage.Preview)?.text?.previewBlocks().orEmpty() }
    LazyColumn(
        state = scroll, contentPadding = PaddingValues(space.l),
        verticalArrangement = if (page is DeskFilePage.Preview) Arrangement.Top else Arrangement.spacedBy(space.m)
    ) {
        item {
            DeskHeading(uiResources.getString(R.string.ui_shared_files))
            DeskHint(pc)
            if (busy) DeskLoading(uiResources.getString(R.string.ui_checking_with_your_pc))
        }
        when (page) {
            is DeskFilePage.Options -> {
                item {
                    if (page.parent != null) DeskHeading(page.parent.name)
                    when {
                        page.parent == null && page.choices.isEmpty() ->
                            DeskHint(uiResources.getString(R.string.ui_no_folders_are_shared_for_browsing_choose_a_folder))
                        page.choices.isEmpty() -> DeskHint(uiResources.getString(
                            R.string.ui_there_are_no_items_to_show_here, uiResources.getString(R.string.ui_shared_folders)
                        ))
                        else -> DeskHint(uiResources.getString(R.string.ui_keep_orbit_open_on_your_pc_each_folder_and))
                    }
                    if (page.limited) DeskHint(uiResources.getString(R.string.ui_only_part_of_this_folder_is_shown))
                }
                items(page.choices) { choice ->
                    Surface(
                        onClick = { onChoose(page, choice) }, enabled = !busy,
                        shape = OrbitTheme.shapes.l, color = OrbitTheme.colors.surface,
                        modifier = Modifier.fillMaxWidth().heightIn(min = space.touch)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(space.l), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(space.m)
                        ) {
                            Icon(if (choice.directory) OrbitIcons.Folder else OrbitIcons.File, null,
                                tint = OrbitTheme.colors.accent)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                                Text(choice.name, Modifier.fillMaxWidth(), style = OrbitTheme.type.titleMedium)
                                DeskHint(if (choice.directory) uiResources.getString(R.string.ui_request_folder_list) else uiResources.getString(R.string.ui_request_text_preview))
                            }
                        }
                    }
                }
            }
            is DeskFilePage.Waiting -> item {
                var checked by remember(page) { mutableStateOf(false) }
                DeskCard {
                    DeskHeading(page.choice.name)
                    Text(
                        if (checked && !busy) uiResources.getString(R.string.ui_still_waiting_for_your_pc) else uiResources.getString(R.string.ui_approve_on_your_pc),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = OrbitTheme.type.bodyMedium
                    )
                    DeskHint(uiResources.getString(R.string.ui_choose_share_once_in_orbit_desktop_then_check_here))
                    OrbitButton(uiResources.getString(R.string.ui_check_request), { checked = true; onCheck(page) }, Modifier.fillMaxWidth(), enabled = !busy)
                    OrbitButton(uiResources.getString(R.string.ui_cancel_request), onClose, Modifier.fillMaxWidth(),
                        style = OrbitButtonStyle.Secondary, enabled = !busy)
                }
            }
            is DeskFilePage.Preview -> {
                item {
                    Column(Modifier.padding(vertical = space.m), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                        DeskHeading(page.choice.name)
                        DeskHint(uiResources.getString(R.string.ui_read_only_preview_this_text_stays_out_of_chats))
                        if (page.text.isEmpty()) DeskHint(uiResources.getString(R.string.ui_this_file_is_empty))
                    }
                }
                itemsIndexed(blocks) { index, block ->
                    // Adjacent text layouts already provide a line break. Do not insert a blank paragraph.
                    val display = if (index == blocks.lastIndex) block else block.removeSuffix("\n").removeSuffix("\r")
                    Text(display, Modifier.fillMaxWidth(), style = OrbitCodeStyle)
                }
            }
            is DeskFilePage.Problem -> item { DeskProblem(deskProblemCopy(uiResources, page.message)) }
        }
        if (page !is DeskFilePage.Waiting) item {
            val padding = if (page is DeskFilePage.Preview) Modifier.padding(top = space.m) else Modifier
            Column(padding, verticalArrangement = Arrangement.spacedBy(space.s)) {
                val atRoot = page is DeskFilePage.Options && page.parent == null
                OrbitButton(if (atRoot) uiResources.getString(R.string.ui_refresh_folders) else uiResources.getString(R.string.ui_shared_folders), onFolders,
                    Modifier.fillMaxWidth(), style = OrbitButtonStyle.Secondary, enabled = !busy)
                OrbitButton(uiResources.getString(R.string.ui_back_to_projects), onClose, Modifier.fillMaxWidth(),
                    style = OrbitButtonStyle.Tonal, enabled = !busy)
            }
        }
    }
}

/** Keep even a preview with thousands of line breaks scrollable at large font sizes. */
internal fun String.previewBlocks(): List<String> = buildList {
    var start = 0
    var lines = 0
    for (index in this@previewBlocks.indices) {
        val c = this@previewBlocks[index]
        val crlf = c == '\r' && this@previewBlocks.getOrNull(index + 1) == '\n'
        if (c == '\n' || (c == '\r' && !crlf)) lines++
        if ((lines >= 24 || index - start >= 511) && !c.isHighSurrogate() && !crlf) {
            add(substring(start, index + 1))
            start = index + 1
            lines = 0
        }
    }
    if (start < length) add(substring(start))
}
