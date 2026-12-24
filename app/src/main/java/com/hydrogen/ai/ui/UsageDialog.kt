package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitNote
import com.hydrogen.ai.ui.components.OrbitFilterChip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ChatSpend
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.Usage
import com.hydrogen.ai.model.UsageRange
import com.hydrogen.ai.ui.components.OrbitIconButton
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Settings, Usage: what the saved chats cost, by model and by chat. Nothing is fetched for it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UsageDialog(chats: List<Conversation>, now: () -> Long = System::currentTimeMillis, onDismiss: () -> Unit) {
    val space = OrbitTheme.space
    val type = OrbitTheme.type
    val colors = OrbitTheme.colors
    val resources = LocalResources.current
    var range by rememberSaveable { mutableStateOf(UsageRange.MONTH) }
    // A snapshot from when the page opened. A reply that arrives meanwhile counts the next time.
    val snapshot = remember { chats }
    val usage by produceState<Usage?>(null, range, resources) {
        value = withContext(Dispatchers.Default) { Usage(snapshot, range.since(now(), ZoneId.systemDefault()), chatSpendLabels(resources)) }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.widthIn(max = OrbitTheme.width.sheet).fillMaxWidth().padding(space.l),
            color = colors.surface, contentColor = colors.text, shape = OrbitTheme.shapes.xl) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = space.l, end = space.s, top = space.s),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.usage), Modifier.weight(1f).semantics { heading() }, style = type.titleMedium)
                    OrbitIconButton(OrbitIcons.Close, stringResource(R.string.ui_close), onDismiss)
                }
                LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(),
                    contentPadding = PaddingValues(start = space.l, end = space.l, bottom = space.l),
                    verticalArrangement = Arrangement.spacedBy(space.s)) {
                    item {
                        FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(space.s)) {
                            UsageRange.entries.forEach { choice ->
                                OrbitFilterChip(selected = range == choice, onClick = { range = choice }, label = {
                                    Text(choice.days?.let { stringResource(R.string.usage_days, it.toInt()) } ?: stringResource(R.string.usage_all))
                                })
                            }
                        }
                    }
                    usage?.let { report ->
                        if (report.total.rows.isEmpty() && report.earlier.rows.isEmpty()) {
                            item { Text(stringResource(R.string.usage_empty), Modifier.fillMaxWidth(), style = type.bodyMedium) }
                        } else {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
                                    amounts(report.total).forEach { Text(it, Modifier.fillMaxWidth(), style = type.titleSmall) }
                                    Text(stringResource(R.string.ui_cost_available_for_of_requests, report.total.priced, report.total.rows.size),
                                        Modifier.fillMaxWidth(), style = type.bodyMedium, color = colors.muted)
                                    if (report.total.unfinished + report.earlier.unfinished > 0)
                                        Text(stringResource(R.string.chat_spend_failed_may_be_charged), Modifier.fillMaxWidth(), style = type.bodyMedium)
                                }
                            }
                            if (report.earlier.priced > 0) item {
                                Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
                                    Text(stringResource(R.string.usage_earlier), Modifier.fillMaxWidth(), style = type.bodyMedium)
                                    amounts(report.earlier).forEach { Text(it, Modifier.fillMaxWidth(), style = type.bodySmall, color = colors.muted) }
                                }
                            }
                            if (report.models.isNotEmpty()) {
                                item { Heading(R.string.usage_by_model) }
                                items(report.models, key = { "model " + it.id }) { PartRow(it) }
                                item { Heading(R.string.usage_by_chat) }
                                items(report.chats, key = { "chat " + it.id }) { PartRow(it) }
                            }
                            item {
                                OrbitNote(stringResource(R.string.usage_note), stringResource(R.string.usage_note_details), Modifier.padding(top = space.s))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Heading(text: Int) = Text(stringResource(text), Modifier.fillMaxWidth().padding(top = OrbitTheme.space.s).semantics { heading() },
    style = OrbitTheme.type.labelMedium)

/** The same words and digits as in Chat info. */
@Composable
private fun amounts(spend: ChatSpend): List<String> = listOfNotNull(
    spend.estimated?.let { stringResource(R.string.ui_estimated_token_cost_us, it.shown()) },
    spend.reported?.let { stringResource(R.string.ui_openrouter_reported_credits, it.shown()) }
).ifEmpty { listOf(stringResource(R.string.ui_no_cost_available)) }

@Composable
private fun PartRow(part: Usage.Part) {
    val type = OrbitTheme.type
    val muted = OrbitTheme.colors.muted
    Surface(color = OrbitTheme.colors.surface2, contentColor = OrbitTheme.colors.text, shape = OrbitTheme.shapes.m) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }.padding(OrbitTheme.space.m),
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
            Text(part.service?.let { stringResource(R.string.ui_, part.name, it) } ?: part.name, Modifier.fillMaxWidth(), style = type.titleSmall)
            amounts(part.spend).forEach { Text(it, Modifier.fillMaxWidth(), style = type.bodyMedium) }
            Text(stringResource(R.string.ui_cost_available_for_of_requests, part.spend.priced, part.spend.rows.size),
                Modifier.fillMaxWidth(), style = type.bodySmall, color = muted)
        }
    }
}
