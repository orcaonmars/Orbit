package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.hydrogen.ai.R
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationBranchTree
import com.hydrogen.ai.ui.components.OrbitPanel
import com.hydrogen.ai.ui.components.OrbitPanelTitle
import com.hydrogen.ai.ui.components.orbitChoice
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

/** A local tree of independent saved chats. Selecting a row only opens the corresponding chat. */
@Composable
internal fun ConversationBranchNavigator(
    conversations: List<Conversation>, activeId: String, onSelect: (String) -> Unit, onDismiss: () -> Unit
) {
    val rows = remember(conversations, activeId) { ConversationBranchTree.rows(conversations, activeId) }
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    OrbitPanel(onDismiss = onDismiss, secure = true) {
        Column {
            OrbitPanelTitle(stringResource(R.string.branch_tree_title), stringResource(R.string.branch_tree_close), onDismiss)
            if (rows.size <= 1) {
                Text(stringResource(R.string.branch_tree_empty), Modifier.padding(horizontal = space.l, vertical = space.s),
                    color = colors.muted, style = OrbitTheme.type.bodyMedium)
            }
            LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth().selectableGroup(),
                contentPadding = PaddingValues(space.m), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                items(rows, key = { it.chatId }) { row ->
                    val level = stringResource(R.string.branch_tree_level, row.depth + 1)
                    val archived = if (row.archived) stringResource(R.string.branch_tree_archived) else null
                    Row(Modifier.fillMaxWidth().padding(start = space.s * row.depth.coerceAtMost(4))
                        .clip(OrbitTheme.shapes.m).orbitChoice(row.active) { onSelect(row.chatId) }
                        .semantics { stateDescription = listOfNotNull(level, archived).joinToString(" · ") }
                        .heightIn(min = space.touch).padding(horizontal = space.s, vertical = space.s),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(space.s)) {
                        if (row.depth > 0) Icon(OrbitIcons.Branch, null, Modifier.size(OrbitTheme.icon.m), tint = colors.muted)
                        Column(Modifier.weight(1f)) {
                            Text(row.title.ifBlank { stringResource(R.string.branch_tree_untitled) }, style = OrbitTheme.type.bodyLarge)
                            if (row.active) Text(stringResource(R.string.branch_tree_current), color = colors.muted, style = OrbitTheme.type.labelMedium)
                            if (archived != null) Text(archived, color = colors.muted, style = OrbitTheme.type.labelMedium)
                        }
                        if (row.active) Icon(OrbitIcons.Check, null, Modifier.size(OrbitTheme.icon.m), tint = colors.text)
                    }
                }
            }
        }
    }
}
