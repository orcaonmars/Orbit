package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitButtonStyle
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

/** One made-up receipt. It is drawn from text, so the example needs no file, network or photo access. */
private class ExampleReceipt(@param:StringRes val shop: Int, @param:StringRes val lines: Int, @param:StringRes val total: Int)

private val exampleReceipts = listOf(
    ExampleReceipt(R.string.example_receipt_1_shop, R.string.example_receipt_1_lines, R.string.example_receipt_1_total),
    ExampleReceipt(R.string.example_receipt_2_shop, R.string.example_receipt_2_lines, R.string.example_receipt_2_total),
    ExampleReceipt(R.string.example_receipt_3_shop, R.string.example_receipt_3_lines, R.string.example_receipt_3_total)
)

/**
 * What an answer about photos looks like, before any setup. Fixed text from the app's resources: it asks no model,
 * saves nothing and says so first. A photo number opens its receipt in place, as it does in a real answer.
 * [onTry] is the way on to your own photos. It sends nothing.
 */
@Composable
internal fun FirstRunExample(onTry: () -> Unit, onDismiss: () -> Unit) {
    val res = LocalResources.current
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    var open by rememberSaveable { mutableIntStateOf(-1) }
    val receipt = exampleReceipts.getOrNull(open)
    // Back closes the receipt first, then the example.
    Dialog(onDismissRequest = { if (open >= 0) open = -1 else onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = OrbitTheme.width.sheet).fillMaxWidth().padding(space.l),
            color = colors.surface, contentColor = colors.text, shape = OrbitTheme.shapes.xl
        ) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = space.l, end = space.s, top = space.s),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (receipt == null) res.getString(R.string.example_title) else res.getString(R.string.example_photo, open + 1),
                        Modifier.weight(1f).semantics { heading() }, style = OrbitTheme.type.titleMedium
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(space.touch)) {
                        Icon(OrbitIcons.Close, contentDescription = res.getString(R.string.example_close))
                    }
                }
                // A new scroll position for each page, so a receipt opens at its top.
                key(open) {
                    Column(
                        Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(space.l),
                        verticalArrangement = Arrangement.spacedBy(space.m)
                    ) {
                        Text(res.getString(R.string.example_label), Modifier.fillMaxWidth(),
                            style = OrbitTheme.type.bodySmall, color = colors.muted)
                        if (receipt == null) ExampleAnswer(onTry) { open = it } else {
                            ExampleReceiptPage(receipt)
                            TextButton(onClick = { open = -1 }, modifier = Modifier.heightIn(min = space.touch)) {
                                Text(res.getString(R.string.example_back))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExampleAnswer(onTry: () -> Unit, onOpen: (Int) -> Unit) {
    val res = LocalResources.current
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    Surface(color = colors.surface2, contentColor = colors.text, shape = OrbitTheme.shapes.l) {
        Text(res.getString(R.string.example_question), Modifier.fillMaxWidth().padding(space.m), style = OrbitTheme.type.bodyMedium)
    }
    val links = remember { PhotoLinks(exampleReceipts.size) { onOpen(it) } }
    CompositionLocalProvider(LocalPhotoLinks provides links) {
        MarkdownMessage(res.getString(R.string.example_answer) + "\n" + res.getString(R.string.example_answer_unread), Modifier.fillMaxWidth())
    }
    Text(res.getString(R.string.example_sources), Modifier.fillMaxWidth().semantics { heading() }, style = OrbitTheme.type.labelMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(space.s), verticalArrangement = Arrangement.spacedBy(space.s)) {
        exampleReceipts.indices.forEach { index ->
            OrbitButton(
                res.getString(R.string.example_open_photo, index + 1),
                onClick = { onOpen(index) },
                modifier = Modifier.heightIn(min = space.touch),
                style = OrbitButtonStyle.Secondary
            )
        }
    }
    Text(res.getString(R.string.example_check), Modifier.fillMaxWidth(), style = OrbitTheme.type.bodySmall, color = colors.muted)
    OrbitButton(res.getString(R.string.example_try), onTry, Modifier.fillMaxWidth())
}

@Composable
private fun ExampleReceiptPage(receipt: ExampleReceipt) {
    val res = LocalResources.current
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    Surface(color = colors.surface2, contentColor = colors.text, shape = OrbitTheme.shapes.m,
        border = BorderStroke(1.dp, colors.line)) {
        Column(Modifier.fillMaxWidth().padding(space.l), verticalArrangement = Arrangement.spacedBy(space.m)) {
            Text(res.getString(receipt.shop), Modifier.fillMaxWidth(), style = OrbitTheme.type.titleSmall)
            Text(res.getString(receipt.lines), Modifier.fillMaxWidth(), style = OrbitTheme.type.bodyMedium)
            HorizontalDivider(color = colors.line)
            Text(res.getString(receipt.total), Modifier.fillMaxWidth(), style = OrbitTheme.type.titleSmall)
        }
    }
}
