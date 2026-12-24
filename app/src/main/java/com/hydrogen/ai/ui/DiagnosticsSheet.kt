package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitButton
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import com.hydrogen.ai.ui.components.OrbitDialog
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.hydrogen.ai.BuildConfig
import com.hydrogen.ai.model.ErrorExplainer
import com.hydrogen.ai.model.ErrorLogEntry
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Local-only diagnostics. The data store redacts secrets before these entries reach UI. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsSheet(
    entries: List<ErrorLogEntry>,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val uiResources = LocalResources.current
    val copyContext = LocalContext.current
    val errorCopy = remember(copyContext, uiResources.configuration) { ProviderCopy(copyContext, uiResources) }
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var copyProblem by remember { mutableStateOf(false) }
    fun copyReport(report: String) {
        copyProblem = !copyOrbitText(context, "Orbit connection report", report, haptics)
    }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    ModalBottomSheet(
        modifier = Modifier.orbitLift(),
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = OrbitTheme.space.xl).padding(bottom = OrbitTheme.space.xxl),
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)
        ) {
            Text(uiResources.getString(R.string.ui_connection_diagnostics), Modifier.semantics { heading() }, style = OrbitTheme.type.titleLarge)
            Text(
                uiResources.getString(R.string.ui_errors_stay_on_this_phone_reports_never_include_chat),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (entries.isEmpty()) {
                Surface(shape = OrbitTheme.shapes.l, color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.fillMaxWidth().padding(OrbitTheme.space.l)) {
                        Text(uiResources.getString(R.string.ui_no_recent_connection_errors), style = MaterialTheme.typography.titleMedium)
                        Text(
                            uiResources.getString(R.string.ui_if_a_provider_fails_the_reason_and_fixes_show),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                    OrbitButton(
                        uiResources.getString(R.string.ui_copy_report),
                        onClick = {
                        copyReport(ErrorExplainer.reportAll(entries, BuildConfig.VERSION_NAME))
                    },
                        style = OrbitButtonStyle.Secondary
                    )
                    TextButton(onClick = { confirmClear = true }) { Text(uiResources.getString(R.string.ui_clear_history)) }
                }
                if (copyProblem) {
                    Text(uiResources.getString(R.string.ui_couldn_t_copy_the_report_check_clipboard_access_and),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.negative)
                }
                entries.take(50).forEach { entry ->
                    val expanded = expandedId == entry.id
                    Surface(
                        shape = OrbitTheme.shapes.m,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(OrbitTheme.space.m), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
                            Text(if (entry.title == entry.category.title) errorCopy.title(entry.category) else entry.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                uiResources.getString(R.string.ui_,
                                    entry.service ?: entry.serverHost.ifBlank { uiResources.getString(R.string.ui_local_service) },
                                    ErrorExplainer.formatTime(entry.atEpochMs)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(errorCopy.message(entry.message), style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { expandedId = if (expanded) null else entry.id }) {
                                Text(if (expanded) uiResources.getString(R.string.ui_hide_details) else uiResources.getString(R.string.ui_show_fixes_and_details))
                            }
                            if (expanded) {
                                ErrorExplainer.steps(entry, resources = uiResources).forEachIndexed { index, step ->
                                    Text("${index + 1}. $step", style = MaterialTheme.typography.bodySmall)
                                }
                                entry.lastStep?.let { step ->
                                    Text(ErrorExplainer.lastStepText(step, uiResources), style = MaterialTheme.typography.bodySmall)
                                }
                                if (entry.detail.isNotBlank()) {
                                    HorizontalDivider()
                                    Text(entry.detail, style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton(onClick = {
                                    copyReport(ErrorExplainer.report(entry, BuildConfig.VERSION_NAME))
                                }) { Text(uiResources.getString(R.string.ui_copy_this_error)) }
                            }
                        }
                    }
                }
                if (entries.size > 50) {
                    Text(
                        uiResources.getString(R.string.ui_showing_the_newest_50_of_copy_report_includes_every, entries.size),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Spacer(Modifier.height(OrbitTheme.space.s))
            OrbitButton(
                uiResources.getString(R.string.studio_settings_done),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
    OrbitDialog(
        visible = confirmClear,
        title = uiResources.getString(R.string.ui_clear_diagnostic_history),
        message = uiResources.getString(R.string.ui_this_deletes_saved_error_reports_from_this_device_your),
        confirmLabel = uiResources.getString(R.string.ui_clear_history),
        dismissLabel = uiResources.getString(R.string.saved_prompts_cancel),
        destructive = true,
        onConfirm = { confirmClear = false; onClear() },
        onDismiss = { confirmClear = false }
    )
}
