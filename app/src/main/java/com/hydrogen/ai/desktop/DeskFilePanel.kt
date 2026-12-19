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
            DeskHeading("Shared files")
            DeskHint(pc)
            if (busy) DeskLoading("Checking with your PC…")
        }
        when (page) {
            is DeskFilePage.Options -> {
                item {
                    if (page.parent != null) DeskHeading(page.parent.name)
                    when {
                        page.parent == null && page.choices.isEmpty() ->
                            DeskHint("No folders are shared for browsing. Choose a folder in Phone on your PC.")
                        page.choices.isEmpty() -> DeskHint("There are no items to show here.")
                        else -> DeskHint("Keep Orbit open on your PC. Each folder and text preview needs approval there.")
                    }
                    if (page.limited) DeskHint("Only part of this folder is shown.")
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
                                DeskHint(if (choice.directory) "Request folder list" else "Request text preview")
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
                    DeskHint("Choose Share once in Orbit Desktop, then check here. The request lasts one minute.")
                    OrbitButton("Check request", { checked = true; onCheck(page) }, Modifier.fillMaxWidth(), enabled = !busy)
                    OrbitButton("Cancel request", onClose, Modifier.fillMaxWidth(),
                        style = OrbitButtonStyle.Secondary, enabled = !busy)
                }
            }
            is DeskFilePage.Preview -> {
                item {
                    Column(Modifier.padding(vertical = space.m), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                        DeskHeading(page.choice.name)
                        DeskHint("Read-only preview. This text stays out of chats.")
                        if (page.text.isEmpty()) DeskHint("This file is empty.")
                    }
                }
                itemsIndexed(blocks) { index, block ->
                    // Adjacent text layouts already provide a line break. Do not insert a blank paragraph.
                    val display = if (index == blocks.lastIndex) block else block.removeSuffix("\n").removeSuffix("\r")
                    Text(display, Modifier.fillMaxWidth(), style = OrbitCodeStyle)
                }
            }
            is DeskFilePage.Problem -> item { DeskProblem(page.message) }
        }
        if (page !is DeskFilePage.Waiting) item {
            val padding = if (page is DeskFilePage.Preview) Modifier.padding(top = space.m) else Modifier
            Column(padding, verticalArrangement = Arrangement.spacedBy(space.s)) {
                val atRoot = page is DeskFilePage.Options && page.parent == null
                OrbitButton(if (atRoot) "Refresh folders" else "Shared folders", onFolders,
                    Modifier.fillMaxWidth(), style = OrbitButtonStyle.Secondary, enabled = !busy)
                OrbitButton("Back to projects", onClose, Modifier.fillMaxWidth(),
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
