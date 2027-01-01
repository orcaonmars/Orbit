package com.hydrogen.ai.desktop

import com.hydrogen.ai.R
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskSettingsTest {
    private fun read(json: String) = Json.parseToJsonElement(json).settingsProposal()
    private fun one(setting: String, before: String, after: String) =
        read("""{"proposal":{"id":"c","risk":"low","changes":[{"setting":"$setting","before":$before,"after":$after}],"models":[{"id":"m1","name":"A","model":"a"}]}}""")!!

    @Test fun readsEveryValueExactly() {
        assertNull(read("{}"))
        val change = read(SETTINGS_REPLY)!!
        assertEquals("change-1", change.id)
        assertTrue(change.risky && change.reviewable && !change.forPc)
        assertEquals(DeskSettingChange(DeskSetting.Theme, DeskSettingValue.Choice(R.string.pc_setting_paper), DeskSettingValue.Choice(R.string.pc_setting_night)), change.changes[0])
        assertEquals(DeskSettingValue.Off, change.changes[1].before)
        assertEquals(listOf("Writing", "Reader"), (change.changes[1].after as DeskSettingValue.Models).models.map { it!!.name })
        assertEquals(DeskSettingValue.Percent(110), read(SETTINGS_LOW)!!.changes.single().after)
        assertEquals(DeskSettingValue.Choice(R.string.pc_setting_serif), one("readingFont", "\"sans\"", "\"serif\"").changes.single().after)
        assertEquals(DeskSettingValue.Seconds(300), one("stallSeconds", "60", "300").changes.single().after)
        assertEquals(DeskSettingValue.Words("Short.\nNo lists."), one("replyStyle", "\"\"", "\"Short.\\nNo lists.\"").changes.single().after)
    }

    @Test fun leavesTheYesToThePcWhenAnyPartIsNotShownWhole() {
        val unclear = listOf(
            one("newSetting", "true", "false"), one("theme", "\"dark\"", "\"neon\""), one("reduceMotion", "false", "\"true\""),
            one("defaultModel", "\"m1\"", "\"gone\""), one("defaultModel", "\"m1\"", "null"), one("relay", "null", "[]"),
            one("replyStyle", "\"\"", "\"Hidden\\u202eorder\""), one("replyStyle", "\"\"", "\"${"a".repeat(1501)}\""),
            read(SETTINGS_REPLY.replace("\"high\"", "\"tiny\""))!!, read(SETTINGS_REPLY.replace("\"relay\"", "\"theme\""))!!,
            read(SETTINGS_LOW.replace(Regex("\\[.*]"), "[]"))!!
        )
        unclear.forEachIndexed { index, change -> assertTrue("$index", change.forPc) }
    }

    @Test fun readsAutomaticSwitchingAndItsAmountToTheCent() {
        assertEquals(DeskSettingChange(DeskSetting.RelayDaily, DeskSettingValue.NoPaidModels, DeskSettingValue.Dollars(250)), one("relayDailyUsd", "null", "2.5").changes.single())
        assertEquals(DeskSettingValue.Dollars(29), one("relayDailyUsd", "5", "0.29").changes.single().after)
        assertEquals(DeskSettingValue.Toggle(true), one("relayAuto", "false", "true").changes.single().after)
        assertEquals(DeskSettingValue.Choice(R.string.pc_setting_carry_full), one("relayCarry", "\"light\"", "\"full\"").changes.single().after)
        for (amount in listOf("0", "-1", "2.505", "\"2\"", "true", "1e9")) assertTrue(amount, one("relayDailyUsd", "1", amount).forPc)
        val order = read(SETTINGS_ALONE)!!
        assertTrue(order.reviewable && order.changes[1].stays)
        assertEquals(2, order.changed)
        // A row that stays the same is no change to approve.
        assertTrue(one("relayAuto", "true", "true").forPc)
    }

    @Test fun readsTextsListsAndNumbersOfThePc() {
        assertEquals(DeskSettingChange(DeskSetting.Assistant, DeskSettingValue.Choice(R.string.pc_setting_none), DeskSettingValue.Words("Guide")), one("assistant", "null", "\"Guide\"").changes.single())
        assertEquals(DeskSettingValue.Choice(R.string.pc_setting_chinese), one("language", "\"system\"", "\"zh-CN\"").changes.single().after)
        assertEquals(DeskSettingValue.Pixels(300), one("sidebarWidth", "280", "300").changes.single().after)
        assertEquals(DeskSettingValue.Names(listOf("Outlook")), one("driveNever", "[]", "[\"Outlook\"]").changes.single().after)
        for (bad in listOf("null", "\"Word\"", "[1]", "[\"\"]", "[\"Word\\nExcel\"]", "[\"Wo\u202erd\"]")) assertFalse(bad, one("driveNever", "[]", bad).reviewable)
        for ((setting, value) in listOf("tasksAtOnce" to "0", "tasksAtOnce" to "1.5", "sidebarWidth" to "0", "ownName" to "null")) assertFalse(setting, one(setting, "1", value).reviewable)
    }

    @Test fun onlyThePcLetsDriveOrTasksDoMore() {
        val word = "[\"Word\"]"
        val both = "[\"Word\",\"Excel\"]"
        for ((setting, before, after) in listOf(Triple("driveOnly", word, "[]"), Triple("driveOnly", word, both), Triple("driveNever", both, word), Triple("blockedCommands", word, "[]")))
            assertTrue(setting, one(setting, before, after).let { it.reviewable && it.forPc })
        for ((setting, before, after) in listOf(Triple("driveOnly", "[]", word), Triple("driveOnly", both, word), Triple("driveNever", word, both), Triple("blockedCommands", "[]", word)))
            assertFalse(setting, one(setting, before, after).forPc)
        for (setting in listOf("phoneAccess", "phonePort", "phoneSettings")) assertFalse(setting, one(setting, "false", "true").reviewable)
    }

    @Test fun fullAutonomyIsOnlyTurnedOnOnThePc() {
        assertTrue(one("fullAutonomy", "false", "true").forPc)
        assertFalse(one("fullAutonomy", "true", "false").forPc)
    }

    @Test fun aRemovedModelCanBeWhatItWasButNeverWhatItBecomes() {
        assertFalse(one("defaultModel", "\"gone\"", "\"m1\"").forPc)
        assertEquals(listOf(null), (one("defaultModel", "\"gone\"", "\"m1\"").changes.single().before as DeskSettingValue.Models).models)
        // Without a word on its price a model counts as paid.
        assertTrue((one("defaultModel", "null", "\"m1\"").changes.single().after as DeskSettingValue.Models).models.single()!!.paid)
    }
}
