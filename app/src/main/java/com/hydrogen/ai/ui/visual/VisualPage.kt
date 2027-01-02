package com.hydrogen.ai.ui.visual

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.AssetManager
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.net.toUri
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.hydrogen.ai.model.Visual
import java.io.ByteArrayInputStream
import org.json.JSONException
import org.json.JSONObject

/** What a visual's page told Pagoda. */
internal sealed interface VisualReport {
    data object Ready : VisualReport
    data class Height(val dp: Int) : VisualReport
    /** [line] is counted in the visual's own text, and 0 when it isn't known. */
    data class Problem(val message: String, val line: Int) : VisualReport
    data class Ask(val text: String) : VisualReport

    companion object {
        const val LOWEST = 120
        const val HIGHEST = 720
        private const val MAX_PROBLEM = 300
        private const val MAX_ASK = 500
        private val unseen = Regex("[\\p{Cc}\\p{Cf}\\s]+")

        private fun line(text: String, max: Int): String {
            val whole = unseen.replace(text.take(4 * max), " ").trim().take(max)
            return if (whole.lastOrNull()?.isHighSurrogate() == true) whole.dropLast(1) else whole
        }

        /** The page is not trusted, so every part is checked and cut to size. */
        fun read(data: String?): VisualReport? = try {
            val report = JSONObject(data.orEmpty())
            when (report.optString("is")) {
                "ready" -> Ready
                "height" -> report.optInt("height").takeIf { it in 1..100_000 }?.let { Height(it.coerceIn(LOWEST, HIGHEST)) }
                "problem" -> line(report.optString("message"), MAX_PROBLEM).takeIf { it.isNotEmpty() }
                    ?.let { Problem(it, report.optInt("line").coerceIn(0, 1_000_000)) }
                "ask" -> line(report.optString("text"), MAX_ASK).takeIf { it.isNotEmpty() }?.let(::Ask)
                else -> null
            }
        } catch (_: JSONException) {
            null
        }
    }
}

/** The page's colours, as ARGB. */
internal data class VisualColors(val dark: Boolean, val background: Int, val text: Int, val muted: Int, val line: Int, val accent: Int)

internal object VisualFiles {
    /** The address does not exist on any network. The page there is made in memory. */
    const val PAGE = "https://orbit-visual.invalid/"

    /**
     * A visual writes its own scripts and styles. Everything that has an address is off, and so is eval. Script elements need
     * the page's one-time [code], which a javascript: address can't have: that would run in a frame before [NO_CALLS] does.
     */
    fun policy(code: String) = "sandbox allow-scripts; default-src 'none'; script-src 'nonce-$code'; script-src-attr 'unsafe-inline'; " +
        "style-src 'unsafe-inline'; img-src data: blob:; font-src data:; connect-src 'none'; form-action 'none'; base-uri 'none'"

    fun code(): String = ByteArray(16).also(java.security.SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    private val scriptTag = Regex("<script(?=[\\s>/])", RegexOption.IGNORE_CASE)

    /**
     * No policy covers WebRTC, which could reach a server without a request that Android shows to Pagoda. So it is taken out
     * of every frame, before any other script of that frame runs. [ClosedNetwork] stops the rest.
     */
    const val NO_CALLS = "for (const name of ['RTCPeerConnection', 'webkitRTCPeerConnection', 'WebTransport']) delete globalThis[name];"

    fun page(assets: AssetManager, visual: Visual, colors: VisualColors, code: String): String {
        fun script(name: String) = assets.open("visual/$name").use { it.readBytes().decodeToString() }
        fun hex(color: Int) = "#%06x".format(java.util.Locale.ROOT, color and 0xFFFFFF)
        val style = ":root{color-scheme:${if (colors.dark) "dark" else "light"};--text:${hex(colors.text)};--muted:${hex(colors.muted)};" +
            "--line:${hex(colors.line)};--accent:${hex(colors.accent)};background:${hex(colors.background)}}" +
            "body{margin:0;padding:16px;box-sizing:border-box;color:var(--text);font:14px/1.5 system-ui,sans-serif}"
        val libraries = visual.libraries.joinToString("") { "<script nonce=\"$code\">${script(if (it == "chart.js") it else "$it.js")}</script>" }
        fun head(line: Int) = "<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<title>Visual</title><style>$style</style><script nonce=\"$code\" data-line=\"$line\">${script("frame.js")}</script>$libraries</head><body>\n"
        // A mistake is reported with its line in the visual's own text.
        val above = head(0).count { it == '\n' }
        return head(above) + scriptTag.replace(visual.html, "<script nonce=\"$code\"") + "\n</body></html>"
    }
}

/**
 * Sends everything a WebView in Pagoda would connect to, to a closed port. Both kinds of page are made from files in the app
 * and need no network, but a page can open a connection early (preconnect) without a request that could be refused.
 */
private object ClosedNetwork {
    private var closed = false
    private val waiting = mutableListOf<() -> Unit>()

    /** On the main thread, like every WebView. */
    fun whenClosed(then: () -> Unit) {
        if (closed) return then()
        waiting += then
        if (waiting.size > 1) return
        val nowhere = ProxyConfig.Builder().addProxyRule("127.0.0.1:1").removeImplicitRules().build()
        ProxyController.getInstance().setProxyOverride(nowhere, { Handler(Looper.getMainLooper()).post(it) }) {
            closed = true
            waiting.toList().also { waiting.clear() }.forEach { it() }
        }
    }
}

/**
 * A page a model wrote, running on screen. It has an opaque origin and no network, files, storage, navigation, pop-ups or
 * way into Pagoda: it only sends the short messages in [VisualReport] through a port.
 */
@SuppressLint("SetJavaScriptEnabled")
internal class VisualPage(context: Context, visual: Visual, colors: VisualColors, private val onReport: (VisualReport?) -> Unit) {
    val web = WebView(context)
    private val port: WebMessagePort
    private var closed = false
    private var gone = false

    init {
        web.settings.apply {
            javaScriptEnabled = true
            blockNetworkLoads = true
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            domStorageEnabled = false
            @Suppress("DEPRECATION")
            databaseEnabled = false
            setGeolocationEnabled(false)
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_NO_CACHE
            // Safe Browsing would ask a Google service about addresses. This page has none to ask about.
            safeBrowsingEnabled = false
            setSupportZoom(false)
        }
        web.setBackgroundColor(Color.TRANSPARENT)
        WebViewCompat.addDocumentStartJavaScript(web, VisualFiles.NO_CALLS, setOf("*"))
        val code = VisualFiles.code()
        val page = VisualFiles.page(context.applicationContext.assets, visual, colors, code).toByteArray()
        val ports = web.createWebMessageChannel()
        port = ports[0]
        port.setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
            override fun onMessage(port: WebMessagePort, message: WebMessage) {
                if (!closed) VisualReport.read(message.data)?.let(onReport)
            }
        })
        var sent = false
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val mine = request.isForMainFrame && request.method == "GET" && request.url.toString() == VisualFiles.PAGE
                return if (!mine) WebResourceResponse("text/plain", "utf-8", 403, "Refused", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                else WebResourceResponse("text/html", "utf-8", 200, "OK", mapOf("Content-Security-Policy" to VisualFiles.policy(code),
                    "X-DNS-Prefetch-Control" to "off", "Referrer-Policy" to "no-referrer", "Cache-Control" to "no-store"), ByteArrayInputStream(page))
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

            override fun onPageFinished(view: WebView, url: String) {
                if (sent || closed || url != VisualFiles.PAGE) return
                sent = true
                // The page's origin is opaque, so it has no name to send to.
                view.postWebMessage(WebMessage("port", arrayOf(ports[1])), "*".toUri())
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                gone = true
                if (!closed) onReport(null)
                // True keeps Pagoda running: only the visual is lost.
                return true
            }
        }
        ClosedNetwork.whenClosed { if (!closed) web.loadUrl(VisualFiles.PAGE) }
    }

    /** Frees the page. [stuck] also ends the process a visual keeps busy, where Android lets an app do that. */
    fun close(stuck: Boolean = false) {
        if (closed) return
        closed = true
        if (stuck && !gone && Build.VERSION.SDK_INT >= 29) web.webViewRenderProcess?.terminate()
        web.destroy()
    }

    companion object {
        /** Without a usable WebView the code can still be read. */
        val supported: Boolean get() = supportsVisuals(WebViewFeature::isFeatureSupported)

        fun supportsVisuals(hasFeature: (String) -> Boolean): Boolean = try {
            hasFeature(WebViewFeature.DOCUMENT_START_SCRIPT) && hasFeature(WebViewFeature.PROXY_OVERRIDE)
        } catch (_: RuntimeException) {
            false
        } catch (_: LinkageError) {
            // A missing provider can fail AndroidX initialization, then leave its feature class unavailable.
            false
        }
    }
}
