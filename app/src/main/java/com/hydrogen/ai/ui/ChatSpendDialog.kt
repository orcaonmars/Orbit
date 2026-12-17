package com.hydrogen.ai.ui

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
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.math.BigDecimal

private fun BigDecimal.shown() = stripTrailingZeros().toPlainString()
private fun Long.shown() = BigDecimal.valueOf(this, 9).shown()

@Composable
internal fun ChatSpendDialog(chat: Conversation, onDismiss: () -> Unit) {
    // A snapshot, not a scan of the transcript for each incoming streaming chunk.
    val spend = remember(chat.id) { ChatSpend(chat.messages) }
    val times = remember(chat.id, chat.createdAtEpochMs, chat.updatedAtEpochMs) {
        ChatTimes.lines(chat, System.currentTimeMillis())
    }
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val type = OrbitTheme.type
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn
    )) {
        Surface(
            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(space.l)
                .onPreviewKeyEvent {
                    if (it.key == Key.Escape && it.type == KeyEventType.KeyDown) { onDismiss(); true } else false
                },
            color = colors.surface, contentColor = colors.text, shape = OrbitTheme.shapes.xl
        ) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = space.l, end = space.s, top = space.s),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Chat info", Modifier.weight(1f).semantics { heading() }, style = type.titleMedium)
                    IconButton(onClick = onDismiss, modifier = Modifier.size(space.touch)) {
                        Icon(OrbitIcons.Close, contentDescription = "Close chat info")
                    }
                }
                LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(),
                    contentPadding = PaddingValues(space.l), verticalArrangement = Arrangement.spacedBy(space.m)) {
                    if (times.isNotEmpty()) item {
                        Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
                            times.forEach { Text(it, Modifier.fillMaxWidth(), style = type.bodyMedium) }
                        }
                    }
                    item { Text("Spend", Modifier.fillMaxWidth().semantics { heading() }, style = type.labelLarge) }
                    if (spend.rows.isEmpty()) {
                        item { Text("No finished requests yet. Check again after a reply.", Modifier.fillMaxWidth(), style = type.bodyMedium) }
                    } else {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(space.s)) {
                                spend.estimated?.let {
                                    Text("Estimated token cost: US$${it.shown()}", Modifier.fillMaxWidth(), style = type.titleSmall)
                                }
                                spend.reported?.let {
                                    Text("OpenRouter reported: ${it.shown()} credits", Modifier.fillMaxWidth(), style = type.titleSmall)
                                }
                                if (spend.priced == 0) Text("No cost available", Modifier.fillMaxWidth(), style = type.titleSmall)
                                Text("Cost available for ${spend.priced} of ${spend.rows.size} requests.",
                                    Modifier.fillMaxWidth(), style = type.bodyMedium, color = colors.muted)
                                val difference = spend.cacheDifference
                                if (difference == null) {
                                    Text("Cache savings unavailable.", Modifier.fillMaxWidth(), style = type.bodyMedium)
                                } else {
                                    val label = if (difference.signum() < 0) "Estimated extra cache cost" else "Estimated net cache savings"
                                    Text("$label: US$${difference.abs().shown()}", Modifier.fillMaxWidth(), style = type.bodyMedium)
                                    Text("Reads and writes priced for ${spend.savingsKnown} of ${spend.rows.size} requests.",
                                        Modifier.fillMaxWidth(), style = type.bodySmall, color = colors.muted)
                                }
                                Text("This is a snapshot of the visible chat, not a bill. Unknown costs aren’t zero. " +
                                    "Stopped attempts, earlier versions and the first part of an interrupted reply can cost extra.",
                                    Modifier.fillMaxWidth(), style = type.bodySmall, color = colors.muted)
                                if (spend.estimated != null) Text("Estimates use standard paid rates. Unreported cache reads get no discount. " +
                                    "Free tiers, discounts and other fees can change your bill.",
                                    Modifier.fillMaxWidth(), style = type.bodySmall, color = colors.muted)
                                if (chat.temporary) Text("Not saved after this temporary chat closes.", Modifier.fillMaxWidth(), style = type.bodySmall)
                            }
                        }
                        item { Text("Newest first", Modifier.fillMaxWidth().semantics { heading() }, style = type.labelLarge) }
                        items(spend.rows) { row ->
                            val receipt = row.receipt
                            Surface(color = colors.surface2, contentColor = colors.text, shape = OrbitTheme.shapes.m) {
                                Column(Modifier.fillMaxWidth().padding(space.m),
                                    verticalArrangement = Arrangement.spacedBy(space.xs)) {
                                    Text("${row.label}, ${receipt.service}", Modifier.fillMaxWidth(), style = type.titleSmall)
                                    val cost = when {
                                        receipt.reportedNanoCredits != null -> "${receipt.reportedNanoCredits.shown()} credits reported"
                                        receipt.estimatedNanoUsd != null -> "Estimated US$${receipt.estimatedNanoUsd.shown()}"
                                        else -> "Cost unavailable"
                                    }
                                    Text(cost, Modifier.fillMaxWidth(), style = type.bodyMedium)
                                    val details = listOfNotNull(
                                        receipt.input?.let { "$it input" },
                                        receipt.output?.let { "$it output" },
                                        receipt.cacheRead?.let { "$it cached" },
                                        receipt.cacheWrite?.let { "$it written to cache" }
                                    )
                                    Text(if (details.isEmpty()) "Tokens not reported" else "Tokens: " + details.joinToString(),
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
