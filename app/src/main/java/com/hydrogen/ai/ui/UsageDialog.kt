package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitDivider
import com.hydrogen.ai.ui.components.OrbitNote
import com.hydrogen.ai.ui.components.OrbitFilterChip
import com.hydrogen.ai.ui.components.OrbitListRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ChatSpend
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.Usage
import com.hydrogen.ai.model.UsageRange
import com.hydrogen.ai.ui.components.OrbitPanel
import com.hydrogen.ai.ui.components.OrbitPanelTitle
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Settings, Usage. All figures come from saved chats on this phone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UsageDialog(chats: List<Conversation>, now: () -> Long = System::currentTimeMillis, onDismiss: () -> Unit) {
    val space = OrbitTheme.space
    val type = OrbitTheme.type
    val colors = OrbitTheme.colors
    val resources = LocalResources.current
    var range by rememberSaveable { mutableStateOf(UsageRange.MONTH) }
    var grouping by rememberSaveable { mutableStateOf(Usage.Grouping.SUMMARY) }
    var expanded by rememberSaveable(range, grouping) { mutableStateOf<String?>(null) }
    // A snapshot from when the page opened. Use the same local midnight for all views.
    val snapshot = remember { chats }
    val opened = remember { now() }
    val zone = remember { ZoneId.systemDefault() }
    val usage by produceState<Usage?>(null, range, grouping, resources) {
        value = withContext(Dispatchers.Default) {
            Usage(snapshot, range.since(opened, zone), chatSpendLabels(resources), grouping, zone)
        }
    }
    val locale = resources.configuration.locales[0]
    val month = remember(locale) {
        DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "yMMMM"), locale)
    }
    val day = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    OrbitPanel(onDismiss, secure = true) {
        Column {
            OrbitPanelTitle(stringResource(R.string.usage), stringResource(R.string.ui_close), onDismiss)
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
                                Text(tokens(report.total), Modifier.fillMaxWidth(), style = type.bodyMedium)
                                Text(costCoverage(report.total),
                                    Modifier.fillMaxWidth(), style = type.bodyMedium, color = colors.muted)
                                if (report.total.unfinished + report.earlier.unfinished > 0)
                                    Text(stringResource(R.string.chat_spend_failed_may_be_charged), Modifier.fillMaxWidth(), style = type.bodyMedium)
                            }
                        }
                        if (report.earlier.priced > 0 || report.earlier.reportedTokens != null) item {
                            Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
                                Text(stringResource(R.string.usage_earlier), Modifier.fillMaxWidth(), style = type.bodyMedium)
                                amounts(report.earlier).forEach { Text(it, Modifier.fillMaxWidth(), style = type.bodySmall, color = colors.muted) }
                                Text(tokens(report.earlier), Modifier.fillMaxWidth(), style = type.bodySmall, color = colors.muted)
                            }
                        }
                        if (report.total.rows.isNotEmpty()) item {
                            FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(space.s)) {
                                Usage.Grouping.entries.forEach { choice ->
                                    val label = when (choice) {
                                        Usage.Grouping.SUMMARY -> R.string.usage_summary
                                        Usage.Grouping.DAY -> R.string.usage_by_day
                                        Usage.Grouping.MONTH -> R.string.usage_by_month
                                    }
                                    OrbitFilterChip(selected = grouping == choice, onClick = { grouping = choice },
                                        label = { Text(stringResource(label)) })
                                }
                            }
                        }
                        if (report.grouping == Usage.Grouping.SUMMARY && report.models.isNotEmpty()) {
                            breakdown(report.summary, "all")
                            item { Heading(R.string.usage_by_chat) }
                            itemsIndexed(report.chats, key = { _, part -> "chat " + part.id }) { index, part -> PartRow(part, index > 0) }
                        } else if (report.periods.isNotEmpty()) {
                            item { Text(stringResource(R.string.usage_period_hint), style = type.bodySmall, color = colors.muted) }
                            val format = if (report.grouping == Usage.Grouping.MONTH) month else day
                            for ((date, part) in report.periods) {
                                val id = date.toString()
                                val open = expanded == id
                                item(key = id) {
                                    OrbitListRow(
                                        title = format.format(date), subtitle = amounts(part.spend).joinToString("\n"),
                                        trailingText = tokens(part.spend), selected = open, showChevron = !open,
                                        onClick = { expanded = if (open) null else id }
                                    )
                                }
                                if (open) breakdown(part, id)
                            }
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

private fun LazyListScope.breakdown(part: Usage.Breakdown, period: String) {
    item { Heading(R.string.usage_by_provider) }
    itemsIndexed(part.providers, key = { _, row -> "$period provider " + row.id }) { index, row -> PartRow(row, index > 0) }
    item { Heading(R.string.usage_by_model) }
    itemsIndexed(part.models, key = { _, row -> "$period model " + row.id }) { index, row -> PartRow(row, index > 0) }
}

@Composable
private fun costCoverage(spend: ChatSpend) = if (spend.rows.size == 1) stringResource(R.string.usage_one_request)
    else stringResource(R.string.ui_cost_available_for_of_requests, spend.priced, spend.rows.size)

@Composable
private fun tokens(spend: ChatSpend): String {
    val total = spend.reportedTokens ?: return stringResource(R.string.ui_tokens_not_reported)
    val detail = listOfNotNull(
        spend.inputTokens?.let { stringResource(R.string.chat_spend_token_input, it) },
        spend.outputTokens?.let { stringResource(R.string.chat_spend_token_output, it) }
    ).joinToString(stringResource(R.string.chat_spend_token_separator))
    return stringResource(if (spend.partialTokens) R.string.usage_partial_tokens else R.string.usage_tokens, total, detail)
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

/** Figures to read, so rows with a line between them and no card. */
@Composable
private fun PartRow(part: Usage.Part, divided: Boolean) {
    val type = OrbitTheme.type
    val space = OrbitTheme.space
    val muted = OrbitTheme.colors.muted
    Column {
        if (divided) OrbitDivider(Modifier.padding(bottom = space.s))
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }.padding(vertical = space.xs),
            verticalArrangement = Arrangement.spacedBy(space.xs)) {
            Text(part.service?.let { stringResource(R.string.ui_, part.name, it) } ?: part.name, Modifier.fillMaxWidth(), style = type.titleSmall)
            amounts(part.spend).forEach { Text(it, Modifier.fillMaxWidth(), style = type.bodyMedium) }
            Text(tokens(part.spend), Modifier.fillMaxWidth(), style = type.bodyMedium)
            Text(costCoverage(part.spend),
                Modifier.fillMaxWidth(), style = type.bodySmall, color = muted)
        }
    }
}
