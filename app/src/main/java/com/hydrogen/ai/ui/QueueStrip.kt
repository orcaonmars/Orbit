package com.hydrogen.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

private const val ROWS = 3

internal class QueueActions(val edit: (String) -> Unit, val remove: (String) -> Unit, val sendNow: (String) -> Unit)

/** The messages that go after the reply on its way, above the message box: the next three, then how many more. */
@Composable
internal fun QueueStrip(rows: List<QueuedMessage>, actions: QueueActions) {
    if (rows.isEmpty()) return
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    Column(
        Modifier.fillMaxWidth().clip(OrbitTheme.shapes.l).background(colors.surface)
            .semantics { collectionInfo = CollectionInfo(rowCount = rows.size, columnCount = 1) }
    ) {
        rows.take(ROWS).forEach { row ->
            key(row.id) {
                Row(Modifier.fillMaxWidth().heightIn(min = space.touch).padding(start = space.m), verticalAlignment = Alignment.CenterVertically) {
                    Text(row.text.take(200).replace('\n', ' '), Modifier.weight(1f), style = OrbitTheme.type.bodyMedium, color = colors.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val name = row.text.take(40).replace('\n', ' ')
                    QueueButton(OrbitIcons.Edit, uiResources.getString(R.string.queue_edit, name)) { actions.edit(row.id) }
                    QueueButton(OrbitIcons.Close, uiResources.getString(R.string.queue_remove, name)) { actions.remove(row.id) }
                    QueueButton(OrbitIcons.ArrowUpward, uiResources.getString(R.string.queue_send_now, name)) { actions.sendNow(row.id) }
                }
            }
        }
        val more = rows.size - ROWS
        if (more > 0) Text(uiResources.getQuantityString(R.plurals.queue_more, more, more), Modifier.padding(horizontal = space.m).padding(bottom = space.s),
            style = OrbitTheme.type.bodySmall, color = colors.muted)
    }
}

@Composable
private fun QueueButton(icon: ImageVector, label: String, onClick: () -> Unit) = IconButton(onClick, Modifier.size(OrbitTheme.space.touch)) {
    Icon(icon, label, Modifier.size(OrbitTheme.space.xl), tint = OrbitTheme.colors.muted)
}
