package com.hydrogen.ai.ui

import android.net.Uri
import android.webkit.WebMessage
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import com.hydrogen.ai.ui.diagram.DiagramFiles
import com.hydrogen.ai.ui.diagram.DiagramPage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowWebView

@Implements(WebView::class)
class DrawingWebView : ShadowWebView() {
    val targets = mutableListOf<Uri>()

    @Implementation
    fun postWebMessage(message: WebMessage, targetOrigin: Uri) {
        assertEquals("port", message.data)
        assertEquals(1, message.ports?.size)
        targets.add(targetOrigin)
    }
}

/** Exercise the actual page client and settings without starting a device or connecting to a server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiagramPageTest {
    private fun page(onScreen: Boolean = false, check: (WebView) -> Unit) {
        val page = DiagramPage(RuntimeEnvironment.getApplication(), onScreen)
        try {
            check(page.web)
        } finally {
            page.close(stuck = false)
        }
    }

    @Suppress("DEPRECATION")
    @Test fun bothTheSnapshotAndZoomPageUseOnlyBundledContent() {
        for (zoom in listOf(false, true)) page(zoom) { web ->
            assertEquals(DiagramFiles.PAGE, shadowOf(web).lastLoadedUrl)
            with(web.settings) {
                assertTrue(javaScriptEnabled)
                assertTrue(blockNetworkLoads)
                assertTrue(blockNetworkImage)
                assertFalse(allowFileAccess)
                assertFalse(allowContentAccess)
                assertFalse(allowFileAccessFromFileURLs)
                assertFalse(allowUniversalAccessFromFileURLs)
                assertFalse(domStorageEnabled)
                assertFalse(javaScriptCanOpenWindowsAutomatically)
                assertFalse(supportMultipleWindows())
                assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, mixedContentMode)
                assertEquals(WebSettings.LOAD_NO_CACHE, cacheMode)
            }
        }
    }

    @Test
    @Config(shadows = [DrawingWebView::class])
    fun thePageReceivesItsPortOnlyAtTheAssetOrigin() {
        val page = DiagramPage(RuntimeEnvironment.getApplication())
        try {
            val shadow = shadowOf(page.web) as DrawingWebView
            val client = shadow.webViewClient
            client.onPageFinished(page.web, DiagramFiles.PAGE)
            runBlocking { withTimeout(2_000) { page.open() } }
            assertEquals(listOf(Uri.parse(DiagramFiles.ORIGIN)), shadow.targets)
        } finally {
            page.close(stuck = false)
        }
    }

    private class Request(private val address: String, private val verb: String = "GET") : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(address)
        override fun getMethod() = verb
        override fun isForMainFrame() = address == DiagramFiles.PAGE
        override fun isRedirect() = false
        override fun hasGesture() = false
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    @Test fun thePageGetsTheBundledScriptsAndFont() = page { web ->
        val client = shadowOf(web).webViewClient
        for ((file, type) in mapOf(
            "page.html" to "text/html", "draw.js" to "text/javascript", "chart.js" to "text/javascript",
            "mermaid.min.js" to "text/javascript", "orbit.ttf" to "font/ttf"
        )) {
            val response = checkNotNull(client.shouldInterceptRequest(web, Request("${DiagramFiles.ORIGIN}/$file")))
            assertEquals(file, type, response.mimeType)
            response.data.use { assertTrue(file, it.read() >= 0) }
        }
    }

    @Test fun aMissReturnsAnEmptyResponseInsteadOfFallingThroughToTheNetwork() = page { web ->
        val client = shadowOf(web).webViewClient
        for (request in listOf(
            Request(DiagramFiles.PAGE, "POST"), Request(DiagramFiles.PAGE + "?other"),
            Request("${DiagramFiles.ORIGIN}/%64raw.js"), Request("${DiagramFiles.ORIGIN}/SOURCE.txt"),
            Request("https://example.com/draw.js"), Request("file:///android_asset/diagram/page.html")
        )) {
            val response = checkNotNull(client.shouldInterceptRequest(web, request))
            assertEquals(403, response.statusCode)
            response.data.use { assertEquals(-1, it.read()) }
            assertTrue(client.shouldOverrideUrlLoading(web, request))
        }
    }
}
