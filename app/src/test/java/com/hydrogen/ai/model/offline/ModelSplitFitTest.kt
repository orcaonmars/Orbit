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

class ModelSplitFitTest {
    @get:Rule val temp = TemporaryFolder()

    // Original metadata-only header: shard metadata follows the model dimensions.
    private fun header(count: Int?, index: Int?, order: ByteOrder, countType: Int = 2,
                       repeatCount: Boolean = false): GgufHeader {
        val out = ByteArrayOutputStream()
        fun word(n: Long, bytes: Int) {
            val b = ByteBuffer.allocate(bytes).order(order)
            when (bytes) { 2 -> b.putShort(n.toShort()); 4 -> b.putInt(n.toInt()); 8 -> b.putLong(n) }
            out.write(b.array())
        }
        fun string(s: String) { val bytes = s.toByteArray(); word(bytes.size.toLong(),8); out.write(bytes) }
        fun field(k: String, t: Int, v: Int) { string(k); word(t.toLong(),4); word(v.toLong(),if (t == 2) 2 else 4) }
        out.write("GGUF".toByteArray()); word(3,4); word(0,8)
        val countFields = if (count == null) 0 else if (repeatCount) 2 else 1
        word((4 + countFields + (if (index == null) 0 else 1)).toLong(),8)
        string("general.architecture"); word(8,4); string("sample")
        field("sample.block_count",4,1); field("sample.attention.head_count",4,1)
        field("sample.embedding_length",4,16)
        if (count != null) repeat(countFields) { field("split.count", countType, count) }
        index?.let { field("split.no",2,it) }
        return GgufHeader.read(File(temp.root,"sample.gguf").also { it.writeBytes(out.toByteArray()) })
    }

    @Test fun oneShardCannotEarnAFitVerdictForAllTheWeights() {
        for (order in listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) {
            fun fit(count: Int?, index: Int?) =
                FitCheck.assess(header(count,index,order),512L shl 20,1024,8L shl 30,5L shl 30)
            assertEquals(FitVerdict.RUNS_WELL,fit(null,null).verdict)
            // A merged, standalone GGUF can retain a zero shard count.
            assertEquals(fit(null,null),fit(0,0))
            assertEquals(fit(null,null),fit(1,0))
            for (part in listOf(0,2)) assertEquals(FitResult(FitVerdict.WONT_FIT,null),fit(3,part))
        }
    }

    @Test fun contradictoryOrUnrecognizedShardMetadataIsNotTreatedAsASingleFile() {
        val order = ByteOrder.LITTLE_ENDIAN
        assertThrows(IOException::class.java) { header(null,0,order) }
        assertThrows(IOException::class.java) { header(null,1,order) }
        assertThrows(IOException::class.java) { header(2,2,order) }
        assertThrows(IOException::class.java) { header(3,0,order,countType=4) }
        assertThrows(IOException::class.java) { header(1,0,order,repeatCount=true) }
    }
}
