package com.hydrogen.ai.network.catalog

import com.hydrogen.ai.model.download.ModelFileRef
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CatalogHeaderPreviewTest {
    @get:Rule val folder = TemporaryFolder()
    private val ref = ModelFileRef("org/phone", "a".repeat(40), "small-Q4_K_M.gguf", 4096, "f".repeat(64))
    private val prefix = 1024
    private val payload = ByteArray(prefix) { (it % 251).toByte() }

    private fun response(r: Request, code: Int, data: ByteArray = byteArrayOf()) =
        Response.Builder().request(r).code(code).message("test").protocol(Protocol.HTTP_1_1).body(data.toResponseBody())

    private fun ok(r: Request, data: ByteArray = payload) = response(r, 206, data)
        .header("Content-Range", "bytes 0-1023/4096").header("Content-Length", "1024")

    private fun redirect(r: Request, location: String) = response(r,302).header("Location",location)
        .header("X-Repo-Commit",ref.revision).header("X-Linked-Etag","\""+ref.sha256+"\"")
        .header("X-Linked-Size",ref.size.toString())

    private fun preview(reply: (Request) -> Response): CatalogHeaderPreview = CatalogHeaderPreview(
        OkHttpClient.Builder().addInterceptor { reply(it.request()) }.build())

    @Test fun usesRevisionAndOnePublicDeliveryRedirectOnlyThenDeletesPrefix() {
        val requests = mutableListOf<Request>()
        val v = preview { r ->
            requests += r
            if (requests.size == 1) redirect(r,"https://cas-bridge.xethub.hf.co/x?sig=key").build()
            else ok(r).build()
        }
        val result = v.read(ref, folder.root) { it.readBytes() }
        assertArrayEquals(payload, result)
        assertEquals(listOf("huggingface.co","cas-bridge.xethub.hf.co"),requests.map { it.url.host })
        assertEquals("/org/phone/resolve/${ref.revision}/small-Q4_K_M.gguf",requests.first().url.encodedPath)
        for (r in requests) {
            assertEquals("bytes=0-1023",r.header("Range"))
            assertEquals("identity",r.header("Accept-Encoding"))
            assertNull(r.header("Authorization")); assertNull(r.header("Cookie"))
        }
        assertTrue(folder.root.list()!!.isEmpty())
    }

    @Test fun refusesIgnoredRangeWrongLengthWrongTotalEncodingAndTruncation() {
        val cases: List<(Request) -> Response.Builder> = listOf({ response(it,200) },
            { ok(it).header("Content-Range","bytes 0-1023/4097") }, { ok(it).header("Content-Range","bytes 10-1033/4096") },
            { ok(it).header("Content-Length","4096") }, { ok(it).removeHeader("Content-Length") },
            { ok(it).header("Content-Encoding","gzip") }, { ok(it,byteArrayOf(1,2,3)) })
        for (make in cases) {
            assertNull(preview { make(it).build() }.read<String>(ref,folder.root) { error("must not parse") })
            assertTrue(folder.root.list()!!.isEmpty())
        }
    }

    @Test fun knowsTheCurrentPublicDeliveryHostWhenTheOriginBindsExactRevisionDigestAndSize() {
        val host = "us.aws.cdn.hf.co"
        var count = 0
        val v = preview { r ->
            count++
            if (count == 1) response(r,302).header("Location","https://$host/fixture?sig=synthetic")
                .header("X-Repo-Commit",ref.revision).header("X-Linked-Etag",ref.sha256)
                .header("X-Linked-Size",ref.size.toString()).build()
            else {
                assertEquals(host,r.url.host); ok(r).build()
            }
        }
        assertArrayEquals(payload,v.read(ref,folder.root){ it.readBytes() })
        assertEquals(2,count)
    }

    @Test fun refusesADeliveryRedirectWithNoIdentityOrTheWrongSize() {
        for (missing in listOf("X-Repo-Commit", "X-Linked-Etag", "X-Linked-Size", "wrong-size")) {
            var count = 0
            val v = preview { r ->
                count++
                if (count != 1) ok(r).build() else {
                    val redirect = response(r,302).header("Location","https://cdn-lfs.hf.co/path")
                        .header("X-Repo-Commit",ref.revision).header("X-Linked-Etag",ref.sha256)
                        .header("X-Linked-Size",if (missing == "wrong-size") "8192" else ref.size.toString())
                    if (missing != "wrong-size") redirect.removeHeader(missing)
                    redirect.build()
                }
            }
            assertNull(v.read(ref,folder.root){ it.readBytes() })
            assertEquals(1,count)
        }
    }

    @Test fun rejectsUnexpectedLocationOrIdentityWithoutFollowing() {
        val targets = listOf("http://huggingface.co/file", "https://huggingface.co.bad.test/file",
            "https://huggingface.co@bad.test/file", "https://cas-bridge.xethub.hf.co:8443/file",
            "https://u@huggingface.co/file", "https://huggingface.co/file#fragment")
        for (target in targets) {
            var count = 0
            val v = preview { count++; redirect(it,target).build() }
            assertNull(v.read<String>(ref,folder.root){ error("must not parse") }); assertEquals(1,count)
        }
        for (key in listOf("X-Repo-Commit","X-Linked-Etag")) {
            var count = 0
            val v = preview { count++; redirect(it,"https://cdn-lfs.hf.co/path").header(key,"stale").build() }
            assertNull(v.read<String>(ref,folder.root){ error("must not parse") }); assertEquals(1,count)
        }
    }

    @Test fun capsVeryLargeFilesAndNeverBeginsWholeModelRead() {
        var requested: String? = null
        val v = preview { requested = it.header("Range"); response(it,200).build() }
        assertNull(v.read<String>(ref.copy(size=Long.MAX_VALUE / 2),folder.root){ error("must not parse") })
        assertEquals("bytes=0-4194303",requested)
        requested = null
        assertNull(v.read<String>(ref.copy(size=80),folder.root){ error("must not parse") })
        assertNull(requested)
    }

    @Test fun malformedHeaderLeavesNoFileAndASecondRedirectDoesNotLoop() {
        assertNull(preview { ok(it).build() }.read<String>(ref,folder.root){ throw IOException("short header") })
        assertTrue(folder.root.list()!!.isEmpty())
        var count = 0
        val v = preview { count++; redirect(it,"https://cdn-lfs.hf.co/path").build() }
        assertNull(v.read<String>(ref,folder.root){ error("must not parse") }); assertEquals(2,count)
    }
}
