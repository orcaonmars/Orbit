package com.hydrogen.ai.network

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hydrogen.ai.desktop.PcModelEvent
import com.hydrogen.ai.desktop.PcModelFailure
import com.hydrogen.ai.desktop.PcModelIssue
import com.hydrogen.ai.desktop.PcModelReason
import com.hydrogen.ai.desktop.pcModelEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class PcModelReasonTest {
    private val resources get() = ApplicationProvider.getApplicationContext<Context>().resources
    private val english = "Ollama took too long to respond. Try again in a moment."

    private fun failed(reason: String?): PcModelEvent.Failed {
        val extra = if (reason == null) "" else ""","reason":"$reason""""
        return Json.parseToJsonElement("""{"event":"model","run":"r1","error":"$english"$extra}""").jsonObject
            .pcModelEvent("r1") as PcModelEvent.Failed
    }

    private fun shown(reason: String?) = failed(reason).let {
        pcModelProblem(resources, PcModelFailure(PcModelIssue.EMPTY, it.text, it.reason))
    }

    @Test @Config(qualifiers = "zh-rCN")
    fun everyReasonIsSaidInChinese() {
        val texts = PcModelReason.entries.map { shown(it.id) }
        assertEquals(texts.size, texts.toSet().size)
        texts.forEach { text ->
            assertTrue(text, text.any { it in '一'..'鿿' })
            assertFalse(text, text.contains("too long"))
        }
    }

    @Test @Config(qualifiers = "en")
    fun anOlderPcOrAnUnknownReasonKeepsThePcsOwnWords() {
        assertEquals(english, shown(null))
        assertEquals(english, shown("made-up-later"))
        assertEquals("The model on your PC took too long to answer. Try again, or choose a smaller model.", shown("slow"))
    }
}
