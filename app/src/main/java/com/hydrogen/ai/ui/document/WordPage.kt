package com.hydrogen.ai.ui.document

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.AssetManager
import android.os.Build
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.net.toUri
import com.hydrogen.ai.ui.diagram.closeOff
import java.io.ByteArrayInputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The only files the pages that make Word, PowerPoint and Excel files can get. They come from the APK; the address does not exist on any network. */
internal object WordFiles {
    const val ORIGIN = "https://orbit-document.invalid"
    const val PAGE = "$ORIGIN/page.html"
    const val OFFICE_PAGE = "$ORIGIN/office.html"
    private val files = mapOf(
        PAGE to ("page.html" to "text/html"),
        "$ORIGIN/word.js" to ("word.js" to "text/javascript"),
        OFFICE_PAGE to ("office.html" to "text/html"),
        "$ORIGIN/office.js" to ("office.js" to "text/javascript")
    )

    /** The asset and its type for exactly one of the known addresses, or null for everything else. */
    fun forRequest(method: String, url: String): Pair<String, String>? = if (method == "GET") files[url] else null

    fun answer(assets: AssetManager, method: String, url: String): WebResourceResponse {
        val (name, type) = forRequest(method, url)
            ?: return WebResourceResponse("text/plain", "utf-8", 403, "Refused", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        return WebResourceResponse(type, "utf-8", assets.open("document/$name"))
    }
}

/**
 * The hidden page that puts a Word file together, or with [address] a deck or a workbook. It holds only Pagoda's bundled script. The document goes in as data
 * through a message port and the file comes back the same way; nothing written in the document can run here.
 */
@SuppressLint("SetJavaScriptEnabled")
internal class WordPage(context: Context, address: String = WordFiles.PAGE) {
    val web = WebView(context.applicationContext)
    private val loaded = CompletableDeferred<Unit>()
    private val port: WebMessagePort
    private val pagePort: WebMessagePort
    private var answer: CompletableDeferred<String?>? = null
    private var gone = false

    init {
        web.settings.closeOff()
        val assets = context.applicationContext.assets
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                WordFiles.answer(assets, request.method, request.url.toString())

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

            override fun onPageFinished(view: WebView, url: String) {
                if (url == address) loaded.complete(Unit)
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                gone = true
                answer?.complete(null)
                // True keeps Pagoda running: only the file is lost.
                return true
            }
        }
        val ports = web.createWebMessageChannel()
        port = ports[0]
        pagePort = ports[1]
        port.setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
            override fun onMessage(port: WebMessagePort, message: WebMessage) {
                answer?.complete(message.data)
            }
        })
        web.loadUrl(address)
    }

    suspend fun open() = withContext(Dispatchers.Main) {
        loaded.await()
        web.postWebMessage(WebMessage("port", arrayOf(pagePort)), WordFiles.ORIGIN.toUri())
    }

    /** The page's answer to [job], or null when its process ended. The caller sets the time limit. */
    suspend fun ask(job: String): String? = withContext(Dispatchers.Main) {
        if (gone) return@withContext null
        val waiting = CompletableDeferred<String?>().also { answer = it }
        port.postMessage(WebMessage(job))
        waiting.await()
    }

    /** Frees the page. [stuck] also ends its process, where Android lets an app do that. */
    fun close(stuck: Boolean) {
        if (stuck && !gone && Build.VERSION.SDK_INT >= 29) web.webViewRenderProcess?.terminate()
        web.destroy()
    }
}
