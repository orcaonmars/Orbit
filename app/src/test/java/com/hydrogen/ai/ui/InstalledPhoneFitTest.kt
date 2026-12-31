package com.hydrogen.ai.ui

import com.hydrogen.ai.model.offline.FitVerdict
import com.hydrogen.ai.model.offline.InstalledModel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InstalledPhoneFitTest {
    @get:Rule val tmp = TemporaryFolder()
    private val model = InstalledModel("local/example", "sample.gguf", "a".repeat(64), 1024L, "MIT", "F32", 64)
    private val mib = 1024L * 1024

    private fun modelFile(context: Int) = tmp.newFile().also { file ->
        val out = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN)
        fun text(s: String) { val data = s.toByteArray(); out.putLong(data.size.toLong()); out.put(data) }
        out.put("GGUF".toByteArray()); out.putInt(3); out.putLong(0); out.putLong(5)
        text("general.architecture"); out.putInt(8); text("sample")
        for ((name, n) in mapOf("block_count" to 4, "embedding_length" to 64, "attention.head_count" to 4,
                "context_length" to context)) {
            text("sample.$name"); out.putInt(4); out.putInt(n)
        }
        file.writeBytes(out.array())
    }

    @Test fun appliesActualContextAndAvailableMemoryToVerifiedWeights() {
        val file = modelFile(1024)
        fun fit(free: Long) = installedPhoneFit(model, file, 2L shl 30, free, false)
        assertEquals(FitVerdict.RUNS_WELL, fit(600 * mib))
        assertEquals(FitVerdict.TIGHT, fit(350 * mib))
        assertEquals(FitVerdict.WONT_FIT, fit(200 * mib))
        assertEquals(FitVerdict.WONT_FIT, installedPhoneFit(model, file, 2L shl 30, 600 * mib, true))
    }

    @Test fun missingCorruptShortContextAndUncostedVisionNeverGetPositiveVerdicts() {
        val file = modelFile(127)
        assertNull(installedPhoneFit(model, file, 8L shl 30, 4L shl 30, false))
        assertNull(installedPhoneFit(model, null, 8L shl 30, 4L shl 30, false))
        file.writeText("not model metadata")
        assertNull(installedPhoneFit(model, file, 8L shl 30, 4L shl 30, false))
        assertNull(installedPhoneFit(model.copy(visionFile = "vision.gguf"), modelFile(4096), 8L shl 30, 4L shl 30, false))
    }

    @Test fun aFailedLoadIsNotRecommendedUntilAContextBelowTheMarkerIsUsed() {
        val file = modelFile(1024)
        fun readiness(marker: Int?) = installedPhoneReadiness(model, file, 2L shl 30, 600 * mib, false, marker)
        assertEquals(FitVerdict.RUNS_WELL, readiness(null).fit)
        assertEquals(InstalledPhoneReadiness(null, true), readiness(1024))
        assertEquals(InstalledPhoneReadiness(null, true), readiness(512))
        assertEquals(InstalledPhoneReadiness(FitVerdict.RUNS_WELL), readiness(2048))
    }
}
