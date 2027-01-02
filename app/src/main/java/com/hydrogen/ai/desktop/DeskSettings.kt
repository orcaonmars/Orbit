package com.hydrogen.ai.desktop

import com.hydrogen.ai.R
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

internal const val SETTINGS_GONE = "This settings change is no longer waiting. Ask again on your PC."
internal const val SETTINGS_UNCONFIRMED = "Your answer couldn’t be confirmed. Check Settings on your PC."
private const val SETTINGS_TEXT_LIMIT = 1_500
/** Six settings in a request, and the five that a relay can bring along. */
private const val SETTINGS_ROW_LIMIT = 11

/** The reading fonts of Pagoda Desktop. Their names are its values. This phone only names them. */
private enum class DeskReadingFont(val label: Int) { Sans(R.string.pc_setting_sans), Serif(R.string.pc_setting_serif) }

internal enum class DeskSettingKind { Switch, Choice, Zoom, Seconds, Dollars, Words, Names, Count, Pixels, Model, Models }

/**
 * The settings of Pagoda Desktop this phone can show in full. Anything else is decided on the PC.
 * What only the PC may allow, such as phone access, isn't listed here either.
 * [allows] says in Pagoda's own words what turning a switch on allows, never in the model's.
 */
internal enum class DeskSetting(
    val id: String, val label: Int, val kind: DeskSettingKind, val choices: Map<String, Int> = emptyMap(), val allows: Int? = null,
    /** What an empty text or list, or a size of 0, means. */
    val empty: Int? = null
) {
    Theme("theme", R.string.pc_setting_theme, DeskSettingKind.Choice, mapOf("system" to R.string.pc_setting_system,
        "dark" to R.string.pc_setting_night, "light" to R.string.pc_setting_paper, "midnight" to R.string.pc_setting_midnight)),
    Accent("accent", R.string.pc_setting_accent, DeskSettingKind.Choice, mapOf("signal" to R.string.pc_setting_signal,
        "sun" to R.string.pc_setting_sun, "tide" to R.string.pc_setting_tide, "nebula" to R.string.pc_setting_nebula,
        "ember" to R.string.pc_setting_ember, "glacier" to R.string.pc_setting_glacier)),
    ReadingFont("readingFont", R.string.pc_setting_font, DeskSettingKind.Choice,
        DeskReadingFont.entries.associate { it.name.lowercase() to it.label }),
    Zoom("zoom", R.string.pc_setting_zoom, DeskSettingKind.Zoom),
    NoticeSound("noticeSound", R.string.pc_setting_sound, DeskSettingKind.Choice, mapOf("never" to R.string.pc_setting_never,
        "background" to R.string.pc_setting_background, "always" to R.string.pc_setting_always)),
    ReduceMotion("reduceMotion", R.string.pc_setting_motion, DeskSettingKind.Switch),
    ShowThinking("showThinking", R.string.pc_setting_thinking, DeskSettingKind.Switch),
    FollowUps("followUps", R.string.pc_setting_follow_ups, DeskSettingKind.Switch),
    Spellcheck("spellcheck", R.string.pc_setting_spelling, DeskSettingKind.Switch),
    VimKeys("vimKeys", R.string.pc_setting_vim, DeskSettingKind.Switch),
    Sidebar("sidebarCollapsed", R.string.pc_setting_sidebar, DeskSettingKind.Switch),
    Language("language", R.string.pc_setting_language, DeskSettingKind.Choice, mapOf("system" to R.string.pc_setting_system,
        "en" to R.string.pc_setting_english, "zh-CN" to R.string.pc_setting_chinese)),
    InterfaceFont("interfaceFont", R.string.pc_setting_interface_font, DeskSettingKind.Words, empty = R.string.pc_setting_default),
    CodeFont("codeFont", R.string.pc_setting_code_font, DeskSettingKind.Words, empty = R.string.pc_setting_default),
    CodeSize("codeSize", R.string.pc_setting_code_size, DeskSettingKind.Pixels, empty = R.string.pc_setting_default),
    SidebarWidth("sidebarWidth", R.string.pc_setting_sidebar_width, DeskSettingKind.Pixels),
    QuickAsk("quickAsk", R.string.pc_setting_quick_ask, DeskSettingKind.Switch),
    QuickAskKey("quickAskKey", R.string.pc_setting_quick_ask_key, DeskSettingKind.Words),
    SnipToAsk("snipToAsk", R.string.pc_setting_snip, DeskSettingKind.Switch),
    SnipKey("snipKey", R.string.pc_setting_snip_key, DeskSettingKind.Words),
    OwnName("ownName", R.string.pc_setting_own_name, DeskSettingKind.Words, empty = R.string.pc_setting_none),
    AboutOwner("aboutOwner", R.string.pc_setting_about_owner, DeskSettingKind.Words, empty = R.string.pc_setting_none),
    Assistant("assistant", R.string.pc_setting_assistant, DeskSettingKind.Words, empty = R.string.pc_setting_none),
    ReplyStyle("replyStyle", R.string.pc_setting_reply_style, DeskSettingKind.Words),
    ModelOrder("modelOrder", R.string.pc_setting_model_order, DeskSettingKind.Models),
    Memory("useMemory", R.string.pc_setting_memory, DeskSettingKind.Switch),
    DefaultModel("defaultModel", R.string.pc_setting_default_model, DeskSettingKind.Model),
    Relay("relay", R.string.pc_setting_relay, DeskSettingKind.Models, allows = R.string.pc_setting_allows_relay),
    RelayAuto("relayAuto", R.string.pc_setting_relay_auto, DeskSettingKind.Switch, allows = R.string.pc_setting_allows_relay_auto),
    RelayDaily("relayDailyUsd", R.string.pc_setting_relay_daily, DeskSettingKind.Dollars),
    RelayPcOnly("relayPcOnly", R.string.pc_setting_relay_pc_only, DeskSettingKind.Switch),
    RelayCarry("relayCarry", R.string.pc_setting_relay_carry, DeskSettingKind.Choice, mapOf("light" to R.string.pc_setting_carry_light,
        "balanced" to R.string.pc_setting_carry_balanced, "full" to R.string.pc_setting_carry_full)),
    RelayCache("relayCache", R.string.pc_setting_relay_cache, DeskSettingKind.Switch, allows = R.string.pc_setting_allows_relay_cache),
    AutoContinue("autoContinue", R.string.pc_setting_auto_continue, DeskSettingKind.Switch, allows = R.string.pc_setting_allows_continue),
    Stall("stallSeconds", R.string.pc_setting_stall, DeskSettingKind.Seconds),
    Resend("resendHosted", R.string.pc_setting_resend, DeskSettingKind.Switch, allows = R.string.pc_setting_allows_resend),
    Reads("approveReads", R.string.pc_setting_reads, DeskSettingKind.Switch, allows = R.string.pc_setting_allows_reads),
    Pages("browsePages", R.string.pc_setting_pages, DeskSettingKind.Switch, allows = R.string.pc_setting_allows_pages),
    Drive("driveTasks", R.string.pc_setting_drive, DeskSettingKind.Switch, allows = R.string.pc_setting_allows_drive),
    DriveOnly("driveOnly", R.string.pc_setting_drive_only, DeskSettingKind.Names, empty = R.string.pc_setting_any_app),
    DriveNever("driveNever", R.string.pc_setting_drive_never, DeskSettingKind.Names, empty = R.string.pc_setting_no_entries),
    DriveTray("driveTray", R.string.pc_setting_drive_tray, DeskSettingKind.Switch),
    DriveShortcut("driveShortcut", R.string.pc_setting_drive_shortcut, DeskSettingKind.Switch),
    BlockedCommands("blockedCommands", R.string.pc_setting_blocked, DeskSettingKind.Names, empty = R.string.pc_setting_no_entries),
    TasksAtOnce("tasksAtOnce", R.string.pc_setting_tasks_at_once, DeskSettingKind.Count),
    Updates("checkUpdates", R.string.pc_setting_updates, DeskSettingKind.Switch, allows = R.string.pc_setting_allows_updates),
    Autonomy("fullAutonomy", R.string.pc_setting_autonomy, DeskSettingKind.Switch)
}

/** A saved model as the PC names it. Never a key or an address. */
internal data class DeskSettingModel(val id: String, val name: String, val model: String, val here: Boolean, val paid: Boolean)

internal sealed interface DeskSettingValue {
    data object Off : DeskSettingValue
    data class Toggle(val on: Boolean) : DeskSettingValue
    data class Choice(val label: Int) : DeskSettingValue
    data class Percent(val value: Int) : DeskSettingValue
    data class Seconds(val value: Int) : DeskSettingValue
    /** A daily amount in whole cents, so what is on screen is exactly what is approved. */
    data class Dollars(val cents: Int) : DeskSettingValue
    data object NoPaidModels : DeskSettingValue
    data class Words(val text: String) : DeskSettingValue
    /** Each entry on its own line. One that holds a line break could look like two, so it isn't read. */
    data class Names(val items: List<String>) : DeskSettingValue
    data class Count(val value: Int) : DeskSettingValue
    data class Pixels(val value: Int) : DeskSettingValue
    /** A null entry is a model that was removed on the PC. */
    data class Models(val models: List<DeskSettingModel?>) : DeskSettingValue
}

internal data class DeskSettingChange(val setting: DeskSetting, val before: DeskSettingValue, val after: DeskSettingValue) {
    /** The PC also names what stays the same when the change means something else because of it. */
    val stays get() = before == after
    /** Full autonomy, more apps for Drive and fewer blocked commands need a yes on the PC. */
    val forPc get(): Boolean {
        val old = (before as? DeskSettingValue.Names)?.items.orEmpty()
        val new = (after as? DeskSettingValue.Names)?.items.orEmpty()
        return when (setting) {
            DeskSetting.Autonomy -> after == DeskSettingValue.Toggle(true)
            DeskSetting.DriveNever, DeskSetting.BlockedCommands -> !new.containsAll(old)
            // An empty list means any app.
            DeskSetting.DriveOnly -> old.isNotEmpty() && (new.isEmpty() || !old.containsAll(new))
            else -> false
        }
    }
}

/**
 * One change that waits for the owner. [id] names exactly these values on the PC.
 * Only a proposal this phone shows whole is [reviewable]. The rest can be declined here, never approved.
 */
internal data class DeskSettingsProposal(
    val id: String, val risk: String, val why: String, val changes: List<DeskSettingChange>, val reviewable: Boolean
) {
    val risky get() = risk == "high"
    val changed get() = changes.count { !it.stays }
    /** The value a setting has once this is approved, or null when the PC didn't name it. */
    fun after(setting: DeskSetting) = changes.firstOrNull { it.setting == setting }?.after
    val forPc get() = !reviewable || changes.any { it.forPc }
}

private val HIDDEN = Regex("[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}&&[^\\n\\t]]")
private fun JsonElement?.text(limit: Int) = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
    ?.takeIf { it.length <= limit && !HIDDEN.containsMatchIn(it) }
private fun JsonElement?.isTrue() = this == JsonPrimitive(true)

private fun JsonObject.settingModel() = DeskSettingModel(
    getValue("id").text(128)!!, getValue("name").text(200)!!, getValue("model").text(256)!!, get("here").isTrue(),
    // A model that isn't clearly free counts as paid.
    get("paid") != JsonPrimitive(false)
)

/** Null when the phone can't show this value exactly. */
private fun DeskSetting.value(raw: JsonElement?, models: Map<String, DeskSettingModel>, old: Boolean): DeskSettingValue? {
    val plain = raw as? JsonPrimitive
    fun model(item: JsonElement) = item.text(128)?.let { id -> models[id] to (id in models || old) }
    return when (kind) {
        DeskSettingKind.Switch -> plain?.takeIf { !it.isString }?.booleanOrNull?.let { DeskSettingValue.Toggle(it) }
        DeskSettingKind.Choice -> choices[raw.text(40)]?.let { DeskSettingValue.Choice(it) }
        DeskSettingKind.Zoom -> plain?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it in 0.25..5.0 }?.let { zoom ->
            DeskSettingValue.Percent(Math.round(zoom * 100).toInt())
        }
        DeskSettingKind.Seconds -> plain?.takeIf { !it.isString }?.longOrNull?.takeIf { it in 1..86_400 }?.let { DeskSettingValue.Seconds(it.toInt()) }
        DeskSettingKind.Dollars -> if (raw == JsonNull) DeskSettingValue.NoPaidModels
            else plain?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it > 0 && it <= 100_000 }?.let { usd ->
                Math.round(usd * 100).toInt().takeIf { it > 0 && Math.abs(it / 100.0 - usd) < 1e-9 }?.let { DeskSettingValue.Dollars(it) }
            }
        DeskSettingKind.Words -> if (raw == JsonNull && this == DeskSetting.Assistant) DeskSettingValue.Choice(empty!!)
            else raw.text(SETTINGS_TEXT_LIMIT)?.let { if (it.isEmpty() && empty != null) DeskSettingValue.Choice(empty) else DeskSettingValue.Words(it) }
        DeskSettingKind.Names -> (raw as? JsonArray)?.takeIf { it.size <= 200 }?.map { it.text(300)?.takeIf { name -> name.isNotBlank() && '\n' !in name } }
            ?.takeIf { null !in it }?.let { if (it.isEmpty()) DeskSettingValue.Choice(empty!!) else DeskSettingValue.Names(it.filterNotNull()) }
        DeskSettingKind.Count -> plain?.takeIf { !it.isString }?.longOrNull?.takeIf { it in 1..1_000 }?.let { DeskSettingValue.Count(it.toInt()) }
        DeskSettingKind.Pixels -> plain?.takeIf { !it.isString }?.longOrNull?.takeIf { it in 0..10_000 }?.let {
            if (it > 0) DeskSettingValue.Pixels(it.toInt()) else empty?.let { label -> DeskSettingValue.Choice(label) }
        }
        DeskSettingKind.Model -> if (raw == JsonNull) DeskSettingValue.Off.takeIf { old }
            else raw?.let(::model)?.takeIf { it.second }?.let { DeskSettingValue.Models(listOf(it.first)) }
        DeskSettingKind.Models -> when (raw) {
            JsonNull -> DeskSettingValue.Off
            is JsonArray -> raw.takeIf { it.size in 1..200 }?.map { model(it) }?.takeIf { all -> all.all { it?.second == true } }
                ?.let { all -> DeskSettingValue.Models(all.map { it!!.first }) }
            else -> null
        }
    }
}

/** What waits for a yes, or null. A part this phone doesn't know leaves the whole decision to the PC. */
internal fun JsonElement.settingsProposal(): DeskSettingsProposal? {
    val item = jsonObject["proposal"]?.jsonObject ?: return null
    val id = item.string("id").checkedId()
    val rows = item.getValue("changes").jsonArray
    val changes = runCatching {
        val models = (item["models"] as? JsonArray).orEmpty().map { it.jsonObject.settingModel() }.associateBy { it.id }
        rows.map { row ->
            val setting = DeskSetting.entries.first { it.id == row.jsonObject.string("setting") }
            DeskSettingChange(setting, setting.value(row.jsonObject["before"], models, old = true)!!, setting.value(row.jsonObject["after"], models, old = false)!!)
        }
    }.getOrDefault(emptyList())
    val risk = item["risk"].text(20).orEmpty()
    val why = item["why"]?.let { it.text(160)?.replace(Regex("\\s+"), " ") }
    return DeskSettingsProposal(id, risk, why.orEmpty(), changes,
        reviewable = changes.size in 1..SETTINGS_ROW_LIMIT && changes.any { !it.stays } && changes.distinctBy { it.setting }.size == changes.size &&
            risk in setOf("low", "medium", "high") && (why != null || "why" !in item))
}
