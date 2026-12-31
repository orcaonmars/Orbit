package com.hydrogen.ai.network.catalog

import java.net.URI
import org.junit.Assert.*
import org.junit.Test

class HuggingFaceCatalogTest {
    // Selected public metadata fields from /api/models/ggml-org/Qwen3-0.6B-GGUF?blobs=true.
    // No model, model-card text, or chat template is included.
    private val sha = "afe8ad3577aa22500b3cd1c880f153b3b0e1cae8"
    private val digest = "da2572f16c06133561ce56accaa822216f2391ef4d37fba427801cd6736417d4"
    private val repo = "ggml-org/Qwen3-0.6B-GGUF"
    private val recorded = """{"id":"$repo","gated":false,"private":false,"sha":"$sha","tags":["gguf"],"gguf":{"total":751632384},"cardData":{"license":"apache-2.0"},"siblings":[{"rfilename":"Qwen3-0.6B-Q4_0.gguf","size":428970080,"lfs":{"sha256":"$digest","size":428970080}}]}"""
    private fun listRow(id: String, downloads: Int) = """{"id":"$id","downloads":$downloads,"tags":["gguf"],"gated":false,"private":false}"""

    @Test fun metadataPinsEveryDownloadAndAppliesTheDeviceLimit() {
        var requests = 0
        val c = HuggingFaceCatalog({ check(it.host == "huggingface.co"); requests++; recorded })
        val choice = c.files(repo, 428970080)!!
        assertEquals(1, choice.files.size); assertEquals("Q4_0",choice.files.single().quant)
        assertEquals(751632384L, choice.parameters); assertEquals("apache-2.0", choice.licence)
        assertEquals(digest,choice.files.single().ref.sha256); assertEquals(sha,choice.files.single().ref.revision)
        assertTrue(c.files(repo, 428970079)!!.files.isEmpty()); assertEquals(1, requests)
    }
    @Test fun gatedPrivateAndUnlabelledRowsDoNotBecomeChoices() {
        val row = listRow("org/one", 10)
        val body = listOf(row, listRow("org/two", 50),row.replace("false","true"),
            row.replace("\"gated\":false,",""),row.replace("false","\"false\""),row.replace("gguf","text"))
        val c = HuggingFaceCatalog({ body.joinToString(prefix="[",postfix="]") })
        assertEquals(listOf("org/two","org/one"),c.search("",2000000000).map { it.id })
    }
    @Test fun queryIsEncodedAndCacheExpiresAfterOneHour() {
        val requests = mutableListOf<URI>()
        var time = 100L
        val c = HuggingFaceCatalog({ requests.add(it); "[]" }, { time })
        c.search("a&gated=true", 1000); time += 3599999; c.search("a&gated=true", 1000)
        assertEquals(1,requests.size); time += 1; c.search("a&gated=true", 1000); assertEquals(2,requests.size)
        assertTrue(requests[0].rawQuery.contains("search=a%26gated%3Dtrue"))
        assertTrue(c.webSearch("a&x", 1000).rawQuery.contains("library=gguf"))
    }
    @Test fun shardMissingDigestOrConflictingSizeCannotBeScheduled() {
        listOf(recorded.replace("Q4_0.gguf","Q4_0-00001-of-00002.gguf"),
            recorded.replace(digest,"bad"),recorded.replace("\"lfs\":{\"sha256\"","\"absent\":{\"sha256\""),
            recorded.replace("428970080}}","12}}")).forEach { body ->
            assertTrue(HuggingFaceCatalog({ body }).files(repo,Long.MAX_VALUE)!!.files.isEmpty())
        }
    }
    @Test fun metadataCannotSwitchRepositoryOrGainPublicStatus() {
        assertNull(HuggingFaceCatalog({ recorded.replace(repo,"other/model") }).files(repo,Long.MAX_VALUE))
        assertNull(HuggingFaceCatalog({ recorded.replace("\"gated\":false","\"gated\":\"manual\"") }).files(repo,Long.MAX_VALUE))
    }
    @Test fun marksUsualQuantSeparatelyFromVisionProjector() {
        val data = recorded.replace("Qwen3-0.6B-Q4_0.gguf","Qwen3-0.6B-Q4_K_M.gguf")
        val primary = HuggingFaceCatalog({data}).files(repo,Long.MAX_VALUE)!!.files.single()
        assertTrue(primary.usualPick)
        val projector = HuggingFaceCatalog({data.replace("Qwen3-0.6B-Q4_K_M.gguf","mmproj-Q4_K_M.gguf")})
            .files(repo,Long.MAX_VALUE)!!.files.single()
        assertTrue(projector.projector); assertFalse(projector.usualPick)
    }
}
