package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitNote
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R
import android.content.res.Resources

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hydrogen.ai.model.ChatSpend
import com.hydrogen.ai.model.ChatTimes
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.PhotoJobCost
import com.hydrogen.ai.ui.components.OrbitTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.math.BigDecimal

/** Chat Info's time lines in the phone's language. */
internal fun chatTimeWords(resources: Resources) = ChatTimes.Words(
    today = resources.getString(R.string.chat_time_today),
    yesterday = resources.getString(R.string.chat_time_yesterday),
    started = resources.getString(R.string.chat_time_started),
    lastContinued = resources.getString(R.string.chat_time_last_continued),
    fullPattern = resources.getString(R.string.chat_time_full_pattern),
    locale = resources.configuration.locales[0]
)

internal fun chatSpendLabels(resources: Resources) = ChatSpend.Labels(
    photoRead = resources.getString(R.string.chat_spend_photo_read),
    comparison = resources.getString(R.string.chat_spend_comparison),
    reply = resources.getString(R.string.chat_spend_reply),
    providerNotRecorded = resources.getString(R.string.chat_spend_provider_not_recorded),
    locale = resources.configuration.locales[0]
)

internal fun BigDecimal.shown() = stripTrailingZeros().toPlainString()
private fun Long.shown() = BigDecimal.valueOf(this, 9).shown()

@Composable
internal fun ChatSpendDialog(chat: Conversation, onSetCap: (Long?) -> Unit = {}, onDismiss: () -> Unit) {
    val uiResources = LocalResources.current
    // A snapshot, not a scan of the transcript for each incoming streaming chunk.
    val spend = remember(chat.id, uiResources) { ChatSpend(chat.messages, chatSpendLabels(uiResources)) }
    val times = remember(chat.id, chat.createdAtEpochMs, chat.updatedAtEpochMs, uiResources) {
        ChatTimes.lines(chat, System.currentTimeMillis(), words = chatTimeWords(uiResources))
    }
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val type = OrbitTheme.type
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn
    )) {
        Surface(
            modifier = Modifier.widthIn(max = OrbitTheme.width.sheet).fillMaxWidth().padding(space.l)
                .onPreviewKeyEvent {
                    if (it.key == Key.Escape && it.type == KeyEventType.KeyDown) { onDismiss(); true } else false
                },
            color = colors.surface, contentColor = colors.text, shape = OrbitTheme.shapes.xl
        ) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = space.l, end = space.s, top = space.s),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(uiResources.getString(R.string.ui_chat_info), Modifier.weight(1f).semantics { heading() }, style = type.titleMedium)
                    IconButton(onClick = onDismiss, modifier = Modifier.size(space.touch)) {
                        Icon(OrbitIcons.Close, contentDescription = uiResources.getString(R.string.ui_close_chat_info))
                    }
                }
                LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(),
                    contentPadding = PaddingValues(space.l), verticalArrangement = Arrangement.spacedBy(space.m)) {
                    if (times.isNotEmpty()) item {
                        Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
                            times.forEach { Text(it, Modifier.fillMaxWidth(), style = type.bodyMedium) }
                        }
                    }
                    item { Text(uiResources.getString(R.string.ui_spend), Modifier.fillMaxWidth().semantics { heading() }, style = type.labelMedium) }
                    if (!chat.temporary) item { SpendCapRow(chat.costCapNanoUsd, onSetCap) }
                    if (spend.rows.isEmpty()) {
                        item { Text(uiResources.getString(R.string.ui_no_finished_requests_yet_check_again_after_a_reply), Modifier.fillMaxWidth(), style = type.bodyMedium) }
                    } else {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(space.s)) {
                                spend.estimated?.let {
                                    Text(uiResources.getString(R.string.ui_estimated_token_cost_us, it.shown()), Modifier.fillMaxWidth(), style = type.titleSmall)
                                }
                                spend.reported?.let {
                                    Text(uiResources.getString(R.string.ui_openrouter_reported_credits, it.shown()), Modifier.fillMaxWidth(), style = type.titleSmall)
                                }
                                if (spend.priced == 0) Text(uiResources.getString(R.string.ui_no_cost_available), Modifier.fillMaxWidth(), style = type.titleSmall)
                                Text(uiResources.getString(R.string.ui_cost_available_for_of_requests, spend.priced, spend.rows.size),
                                    Modifier.fillMaxWidth(), style = type.bodyMedium, color = colors.muted)
                                if (spend.unfinished > 0) Text(uiResources.getString(R.string.chat_spend_failed_may_be_charged),
                                    Modifier.fillMaxWidth(), style = type.bodyMedium)
                                val difference = spend.cacheDifference
                                if (difference == null) {
                                    Text(uiResources.getString(R.string.ui_cache_savings_unavailable), Modifier.fillMaxWidth(), style = type.bodyMedium)
                                } else {
                                    val label = if (difference.signum() < 0) R.string.ui_estimated_extra_cache_cost_us else R.string.ui_estimated_net_cache_savings_us
                                    Text(uiResources.getString(label, difference.abs().shown()), Modifier.fillMaxWidth(), style = type.bodyMedium)
                                    Text(uiResources.getString(R.string.ui_reads_and_writes_priced_for_of_requests, spend.savingsKnown, spend.rows.size),
                                        Modifier.fillMaxWidth(), style = type.bodySmall, color = colors.muted)
                                }
                                OrbitNote(uiResources.getString(R.string.ui_this_is_a_snapshot_of_the_visible_chat_not),
                                    uiResources.getString(R.string.ui_this_is_a_snapshot_of_the_visible_chat_not_details))
                                if (spend.estimated != null) OrbitNote(uiResources.getString(R.string.ui_estimates_use_standard_paid_rates_unreported_cache_reads_get),
                                    uiResources.getString(R.string.ui_estimates_use_standard_paid_rates_unreported_cache_reads_get_details))
                                if (chat.temporary) Text(uiResources.getString(R.string.ui_not_saved_after_this_temporary_chat_closes), Modifier.fillMaxWidth(), style = type.bodySmall)
                            }
                        }
                        item { Text(uiResources.getString(R.string.ui_newest_first), Modifier.fillMaxWidth().semantics { heading() }, style = type.labelMedium) }
                        items(spend.rows) { row ->
                            val receipt = row.receipt
                            Surface(color = colors.surface2, contentColor = colors.text, shape = OrbitTheme.shapes.m) {
                                Column(Modifier.fillMaxWidth().padding(space.m),
                                    verticalArrangement = Arrangement.spacedBy(space.xs)) {
                                    Text(uiResources.getString(R.string.ui_, row.label, receipt.service), Modifier.fillMaxWidth(), style = type.titleSmall)
                                    val cost = when {
                                        receipt.reportedNanoCredits != null -> uiResources.getString(R.string.ui_credits_reported, receipt.reportedNanoCredits.shown())
                                        receipt.estimatedNanoUsd != null -> uiResources.getString(R.string.ui_estimated_us, receipt.estimatedNanoUsd.shown())
                                        else -> uiResources.getString(R.string.ui_cost_unavailable)
                                    }
                                    Text(cost, Modifier.fillMaxWidth(), style = type.bodyMedium)
                                    val details = listOfNotNull(
                                        receipt.input?.let { uiResources.getString(R.string.chat_spend_token_input, it) },
                                        receipt.output?.let { uiResources.getString(R.string.chat_spend_token_output, it) },
                                        receipt.cacheRead?.let { uiResources.getString(R.string.chat_spend_token_cache_read, it) },
                                        receipt.cacheWrite?.let { uiResources.getString(R.string.chat_spend_token_cache_write, it) }
                                    )
                                    val tokens = if (details.isEmpty()) uiResources.getString(R.string.ui_tokens_not_reported)
                                        else uiResources.getString(R.string.chat_spend_tokens,
                                            details.joinToString(uiResources.getString(R.string.chat_spend_token_separator)))
                                    Text(tokens,
                                        Modifier.fillMaxWidth(), style = type.bodySmall, color = colors.muted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "Ask before this chat reaches US$…": blank clears the cap. Saved when the person taps Save. */
@Composable
private fun SpendCapRow(capNanoUsd: Long?, onSetCap: (Long?) -> Unit) {
    val res = LocalResources.current
    val space = OrbitTheme.space
    val saved = capNanoUsd?.let { PhotoJobCost.capText(it) }.orEmpty()
    var text by remember(capNanoUsd) { mutableStateOf(saved) }
    val parsed = PhotoJobCost.parseCap(text)
    val invalid = text.isNotBlank() && parsed == null
    Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
        OrbitTextField(
            value = text,
            onValueChange = { text = it.take(12) },
            label = res.getString(R.string.chat_spend_cap_label),
            placeholder = res.getString(R.string.chat_spend_cap_none),
            isError = invalid,
            supportingText = res.getString(if (invalid) R.string.chat_spend_cap_invalid else R.string.chat_spend_cap_help),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
        )
        OrbitNote(null, res.getString(R.string.chat_spend_cap_help_details))
        if (!invalid && text.trim() != saved) {
            TextButton(onClick = { onSetCap(parsed) }) {
                Text(res.getString(if (parsed == null) R.string.chat_spend_cap_clear else R.string.chat_spend_cap_save))
            }
        }
    }
}
