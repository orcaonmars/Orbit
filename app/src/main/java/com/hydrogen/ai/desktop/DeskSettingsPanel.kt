package com.hydrogen.ai.desktop

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitIconButton
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.components.orbitToggle
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.util.Locale

private fun Resources.settingModel(model: DeskSettingModel?) = when {
    model == null -> getString(R.string.pc_setting_removed_model)
    model.here -> getString(R.string.pc_setting_model_here, model.name, model.model)
    else -> getString(R.string.fleet_lead_model, model.name, model.model)
}

internal fun Resources.settingValue(value: DeskSettingValue): String = when (value) {
    DeskSettingValue.Off -> getString(R.string.ui_off)
    is DeskSettingValue.Toggle -> getString(if (value.on) R.string.ui_on else R.string.ui_off)
    is DeskSettingValue.Choice -> getString(value.label)
    is DeskSettingValue.Percent -> getString(R.string.pc_setting_percent, value.value)
    is DeskSettingValue.Seconds -> if (value.value < 120 || value.value % 60 != 0) getQuantityString(R.plurals.pc_setting_seconds, value.value, value.value)
        else getQuantityString(R.plurals.pc_setting_minutes, value.value / 60, value.value / 60)
    is DeskSettingValue.Dollars -> getString(R.string.pc_setting_dollars, String.format(Locale.US, "%.2f", value.cents / 100.0))
    DeskSettingValue.NoPaidModels -> getString(R.string.pc_setting_no_paid)
    is DeskSettingValue.Words -> value.text.ifBlank { getString(R.string.pc_setting_no_words) }
    is DeskSettingValue.Names -> value.items.joinToString("\n", prefix = "\n") { "• $it" }
    is DeskSettingValue.Count -> String.format(Locale.getDefault(), "%d", value.value)
    is DeskSettingValue.Pixels -> getString(R.string.pc_setting_pixels, value.value)
    is DeskSettingValue.Models -> if (value.models.size == 1) settingModel(value.models.single())
        else value.models.withIndex().joinToString("\n") { (index, model) -> getString(R.string.pc_setting_model_place, index + 1, settingModel(model)) }
}

/** What the change allows or can cost, worked out here from the values on screen. */
internal fun Resources.settingAllows(proposal: DeskSettingsProposal): List<String> = proposal.changes.mapNotNull { change ->
    val (setting, before, after) = change
    val alone = proposal.after(DeskSetting.RelayAuto) == DeskSettingValue.Toggle(true)
    if (change.stays) return@mapNotNull null
    if (setting == DeskSetting.Relay && after is DeskSettingValue.Models && alone) {
        // Turning automatic switching on says it in its own row.
        return@mapNotNull getString(R.string.pc_setting_allows_relay_alone).takeIf { proposal.changes.any { it.setting == DeskSetting.RelayAuto && it.stays } }
    }
    if (setting == DeskSetting.RelayDaily) {
        val more = (after as? DeskSettingValue.Dollars)?.takeIf { it.cents > ((before as? DeskSettingValue.Dollars)?.cents ?: 0) }
        return@mapNotNull more?.let { getString(R.string.pc_setting_allows_relay_daily, settingValue(it)) }
    }
    if (setting == DeskSetting.RelayPcOnly) {
        // Off can also mean that the PC asks again, and then nothing new is allowed.
        val asks = proposal.after(DeskSetting.RelayAuto) == DeskSettingValue.Toggle(false) || proposal.after(DeskSetting.Relay) == DeskSettingValue.Off
        return@mapNotNull getString(R.string.pc_setting_allows_relay_away).takeIf { after == DeskSettingValue.Toggle(false) && !asks }
    }
    if (setting == DeskSetting.TasksAtOnce) {
        val more = ((after as? DeskSettingValue.Count)?.value ?: 0) > ((before as? DeskSettingValue.Count)?.value ?: 0)
        return@mapNotNull getString(R.string.pc_setting_allows_tasks).takeIf { more }
    }
    if (setting == DeskSetting.RelayCarry) {
        // While the PC asks before each switch, the owner sees what goes along.
        val order = listOf(R.string.pc_setting_carry_light, R.string.pc_setting_carry_balanced, R.string.pc_setting_carry_full)
        val more = order.indexOf((after as? DeskSettingValue.Choice)?.label) > order.indexOf((before as? DeskSettingValue.Choice)?.label)
        return@mapNotNull getString(R.string.pc_setting_allows_relay_carry).takeIf { more && alone }
    }
    if (setting == DeskSetting.DefaultModel) {
        val next = (after as? DeskSettingValue.Models)?.models?.single() ?: return@mapNotNull null
        val old = (before as? DeskSettingValue.Models)?.models?.single()
        when {
            next.here -> null
            next.paid && old?.paid != true -> getString(R.string.pc_setting_allows_cost, next.name)
            old == null || old.here -> getString(R.string.pc_setting_allows_leave, next.name)
            else -> null
        }
    } else setting.allows?.takeIf { after is DeskSettingValue.Models || after == DeskSettingValue.Toggle(true) }?.let(::getString)
}

private fun Resources.settingsQuestion(proposal: DeskSettingsProposal) =
    if (proposal.changes.isEmpty()) getString(R.string.pc_settings_waiting)
    else getQuantityString(R.plurals.pc_settings_question, proposal.changed, proposal.changed)

/** Says that a change waits, on both lists of a paired PC. The answer is given on its own page. */
@Composable
internal fun DeskSettingsNotice(controller: DeskController) {
    val uiResources = LocalResources.current
    val ready = !controller.busy
    var asking by remember { mutableStateOf<DeskSettingsProposal?>(null) }
    controller.settingsProposal?.let { proposal ->
        DeskCard(highlight = true) {
            Text(uiResources.getString(R.string.pc_settings_title), style = OrbitTheme.type.labelMedium, color = OrbitTheme.colors.muted)
            DeskHeading(uiResources.settingsQuestion(proposal))
            proposal.changes.filter { !it.stays }.forEach { DeskHint(uiResources.getString(it.setting.label)) }
            OrbitButton(uiResources.getString(R.string.pc_settings_review), { asking = proposal }, Modifier.fillMaxWidth(),
                OrbitButtonStyle.Secondary, enabled = ready)
        }
    }
    controller.settingsAnswer?.let {
        Text(uiResources.getString(if (it) R.string.pc_settings_applied else R.string.pc_settings_declined),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.text)
    }
    asking?.let { shown ->
        Dialog(
            onDismissRequest = { asking = null },
            properties = DialogProperties(
                usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
                securePolicy = SecureFlagPolicy.SecureOn, dismissOnClickOutside = false
            )
        ) {
            Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg) {
                DeskSettingsPage(shown, valid = controller.settingsProposal == shown, ready, { asking = null }) { approve, confirmed ->
                    asking = null
                    controller.decideSettings(shown, approve, confirmed)
                }
            }
        }
    }
}

/** One exact change, before and after. Back only closes the page: the change keeps waiting on the PC. */
@Composable
internal fun DeskSettingsPage(
    proposal: DeskSettingsProposal, valid: Boolean, ready: Boolean, dismiss: () -> Unit, decide: (approve: Boolean, confirmedRisk: Boolean) -> Unit
) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    var understood by remember(proposal) { mutableStateOf(false) }
    val wide = Modifier.widthIn(max = OrbitTheme.width.page).fillMaxWidth()
    Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(wide.padding(horizontal = space.s), verticalAlignment = Alignment.CenterVertically) {
            OrbitIconButton(OrbitIcons.ArrowBack, uiResources.getString(R.string.desk_decide_later), dismiss)
            DeskHeading(uiResources.getString(R.string.pc_settings_title))
        }
        Column(wide.weight(1f).verticalScroll(rememberScrollState()).padding(space.l), verticalArrangement = Arrangement.spacedBy(space.l)) {
            if (!valid) {
                OrbitProblem(uiResources.getString(R.string.pc_settings_gone), warning = true)
                return@Column
            }
            DeskHeading(uiResources.settingsQuestion(proposal))
            proposal.changes.forEach { change ->
                Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(space.xs)) {
                    Text(uiResources.getString(change.setting.label), style = OrbitTheme.type.titleSmall, color = OrbitTheme.colors.text)
                    if (change.stays) Text(uiResources.getString(R.string.pc_settings_stays, uiResources.settingValue(change.after)),
                        style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.muted)
                    else Text(uiResources.getString(R.string.pc_settings_before, uiResources.settingValue(change.before)),
                        style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.muted)
                    if (!change.stays) Text(uiResources.getString(R.string.pc_settings_after, uiResources.settingValue(change.after)),
                        style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.text)
                }
            }
            if (proposal.forPc) OrbitProblem(uiResources.getString(R.string.pc_settings_on_pc), warning = true)
            else {
                when (proposal.risk) {
                    "high" -> OrbitProblem(uiResources.getString(R.string.pc_settings_risk_high), warning = true)
                    "medium" -> DeskHint(uiResources.getString(R.string.pc_settings_risk_medium))
                    else -> DeskHint(uiResources.getString(R.string.pc_settings_risk_low))
                }
                uiResources.settingAllows(proposal).forEach { Text(it, style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.text) }
            }
            if (proposal.why.isNotBlank()) DeskHint(uiResources.getString(R.string.pc_settings_why, proposal.why))
            if (proposal.risky && !proposal.forPc) Row(
                Modifier.fillMaxWidth().heightIn(min = space.touch).orbitToggle(understood, ready, Role.Checkbox) { understood = it },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(space.s)
            ) {
                Checkbox(understood, null, enabled = ready)
                Text(uiResources.getString(R.string.pc_settings_understand), Modifier.weight(1f), style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.text)
            }
        }
        if (valid) Column(wide.padding(horizontal = space.l, vertical = space.s), verticalArrangement = Arrangement.spacedBy(space.xs)) {
            if (!proposal.forPc) OrbitButton(uiResources.getString(R.string.pc_settings_approve), { decide(true, understood) }, Modifier.fillMaxWidth(),
                enabled = ready && (understood || !proposal.risky))
            OrbitButton(uiResources.getString(R.string.fleet_lead_decline), { decide(false, false) }, Modifier.fillMaxWidth(),
                OrbitButtonStyle.Ghost, enabled = ready)
        }
    }
}
