package com.hydrogen.ai.model.offline

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelFitTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Original metadata-only fixture; no model, tokenizer or external corpus. */
    private fun fixture(big: Boolean = false, extra: Map<String, Int> = emptyMap()): ByteArray {
        val buf = ByteArrayOutputStream()
        val order = if (big) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
        fun i(n: Int) = buf.write(ByteBuffer.allocate(4).order(order).putInt(n).array())
        fun l(n: Long) = buf.write(ByteBuffer.allocate(8).order(order).putLong(n).array())
        fun s(str: String) { val bytes = str.toByteArray(); l(bytes.size.toLong()); buf.write(bytes) }
        buf.write("GGUF".toByteArray()); i(3); l(0); l(8L + extra.size)
        // Architecture is deliberately last. Skip irrelevant arrays of strings and integers.
        s("tokens.example"); i(9); i(8); l(2); s("alpha"); s("beta")
        s("weights.example"); i(9); i(4); l(2); i(3); i(5)
        for ((field, value) in mapOf("block_count" to 24, "embedding_length" to 1024,
            "attention.head_count" to 16, "attention.head_count_kv" to 4, "context_length" to 8192)) {
            s("unit.$field"); i(4); i(value)
        }
        for ((key, value) in extra) { s(key); i(4); i(value) }
        s("general.architecture"); i(8); s("unit")
        return buf.toByteArray()
    }
    private fun file(bytes: ByteArray) = File(tmp.root, "tiny.gguf").also { it.writeBytes(bytes) }

    @Test fun readsBothByteOrdersAndIgnoresTokenizerData() {
        for (big in listOf(false,true)) {
            val h = GgufHeader.read(file(fixture(big)))
            assertEquals("unit", h.architecture)
            assertEquals(24L, h.layers); assertEquals(8192L, h.trainingContext)
            val fit = FitCheck.assess(h, 1024, 4096, 4L shl 30, 2L shl 30, visionBytes = 2048)
            assertEquals(1024L + 2048 + FitCheck.WORKING_BYTES + 24L * 4096 * 4 * 64 * 4, fit.requiredBytes)
            assertEquals(FitVerdict.RUNS_WELL, fit.verdict)
        }
    }

    @Test fun rejectsWrongMagicTruncationAndUnboundedCounts() {
        val source = fixture()
        for (length in 0 until source.size) {
            assertThrows(IOException::class.java) { GgufHeader.read(file(source.copyOf(length))) }
        }
        assertThrows(IOException::class.java) { GgufHeader.read(file(source.clone().also { it[0] = 0 })) }
        assertThrows(IOException::class.java) { GgufHeader.read(file(source.clone().also { it[23] = 127 })) }
    }

    @Test fun readsOnlyValidScalarExpertsForThisArchitecture() {
        val counts = mapOf("unit.expert_count" to 64, "unit.expert_used_count" to 4)
        for (big in listOf(false, true)) {
            assertEquals(MoeExperts(64, 4), GgufHeader.read(file(fixture(big, counts))).experts)
        }
        assertNull(GgufHeader.read(file(fixture())).experts)
        assertNull(GgufHeader.read(file(fixture(extra = counts - "unit.expert_used_count"))).experts)
        assertNull(GgufHeader.read(file(fixture(extra = counts + ("unit.expert_used_count" to 65)))).experts)
        assertNull(GgufHeader.read(file(fixture(extra = counts + ("unit.expert_used_count" to 0)))).experts)
        assertNull(GgufHeader.read(file(fixture(extra = mapOf("other.expert_count" to 64, "other.expert_used_count" to 4)))).experts)
    }

    @Test fun considersAvailableAndTotalRamWithSeparateTightAndOversizeVerdicts() {
        val h = GgufHeader.read(file(fixture())).copy(keyLength = 64, valueLength = 96)
        val mib = 1024L * 1024
        fun assess(total: Long, available: Long, vision: Long = 0) =
            FitCheck.assess(h, 100 * mib, 100, total * mib, available * mib, vision * mib)
        assertEquals(400 * mib + 24L * 4 * (64 + 96) * 2 * 100, assess(1024,900).requiredBytes)
        assertEquals(FitVerdict.TIGHT, assess(1024,450).verdict)
        assertEquals(FitVerdict.WONT_FIT, assess(1024,450,100).verdict)
        assertEquals(FitVerdict.WONT_FIT, assess(450,440).verdict)
        assertEquals(FitVerdict.WONT_FIT, FitCheck.assess(h.copy(layers=Long.MAX_VALUE), 1, 4096, 1000, 1000).verdict)
        assertNull(FitCheck.assess(h.copy(layers=null), 1, 4096, 1000, 1000).requiredBytes)
        assertNull(FitCheck.assess(h, 1, 8193, 1000, 1000).requiredBytes)
    }

    @Test fun speedPriorityIsRecentReplyMedianThenTenSecondBenchmarkThenSeed() {
        val p = 2_000_000_000L
        assertEquals(SpeedEstimate(2.0, SpeedSource.SOC_ESTIMATE), SpeedEstimator.estimate(null, p))
        assertEquals(6.0, SpeedEstimator.estimate("sm8750", p).tokensPerSecond, 0.0)
        assertEquals(6.0, SpeedEstimator.estimate("SM8750", p * 8, activeParameters=p).tokensPerSecond, 0.0)
        assertEquals(SpeedSource.SOC_ESTIMATE, SpeedEstimator.estimate("other", p, benchmark=DecodeTiming(50,9999)).source)
        val bench = DecodeTiming(60,10_000)
        assertEquals(SpeedEstimate(6.0, SpeedSource.BENCHMARK), SpeedEstimator.estimate(null, p, benchmark=bench))
        val replies = listOf(DecodeTiming(2,1000), DecodeTiming(600,1000), DecodeTiming(4,1000), DecodeTiming(6,1000))
        assertEquals(SpeedEstimate(5.0, SpeedSource.REPLIES), SpeedEstimator.estimate(null, p, benchmark=bench, replies=replies))
        assertThrows(IllegalArgumentException::class.java) { SpeedEstimator.estimate(null, p, p+1) }
    }
}
