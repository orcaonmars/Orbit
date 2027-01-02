package com.hydrogen.ai.ui.diagram

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.webkit.WebViewAssetLoader
import com.hydrogen.ai.R
import java.io.ByteArrayInputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject

/** The only files the diagram page can get. They come from the APK; the address does not exist on any network. */
internal object DiagramFiles {
    private const val HOST = "orbit-diagram.invalid"
    const val ORIGIN = "https://$HOST"
    const val PAGE = "$ORIGIN/page.html"
    /** The app's own typeface, so words in a drawing look like the words around it. */
    const val FONT = "$ORIGIN/orbit.ttf"
    private val files = mapOf(
        PAGE to ("page.html" to "text/html"),
        "$ORIGIN/draw.js" to ("draw.js" to "text/javascript"),
        "$ORIGIN/mermaid.min.js" to ("mermaid.min.js" to "text/javascript"),
        "$ORIGIN/chart.js" to ("chart.js" to "text/javascript"),
        FONT to ("orbit.ttf" to "font/ttf")
    )

    /** The asset and its type for exactly one of the known addresses, or null for everything else. */
    fun forRequest(method: String, url: String): Pair<String, String>? = if (method == "GET") files[url] else null

    @SuppressLint("ResourceType") // The typeface is a bundled font resource.
    fun loader(context: Context): WebViewAssetLoader = WebViewAssetLoader.Builder()
        .setDomain(HOST)
        .addPathHandler("/") { path ->
            val url = "$ORIGIN/$path"
            val (name, type) = files[url] ?: return@addPathHandler null
            if (url == FONT) {
                WebResourceResponse(type, null, context.resources.openRawResource(R.font.schibsted_grotesk_variable))
            } else {
                WebResourceResponse(type, "utf-8", context.assets.open("diagram/$name"))
            }
        }.build()

    /** Check the exact request before the loader decodes its path. A miss must never fall through to WebView. */
    fun answer(loader: WebViewAssetLoader, request: WebResourceRequest): WebResourceResponse {
        val url = request.url
        if (forRequest(request.method, url.toString()) != null) {
            loader.shouldInterceptRequest(url)?.let { return it }
        }
        return WebResourceResponse("text/plain", "utf-8", 403, "Refused", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }
}

/** For the pages Pagoda makes itself: scripts run, and the network, files, content providers, storage and pop-ups are off. */
@SuppressLint("SetJavaScriptEnabled")
internal fun WebSettings.closeOff() {
    javaScriptEnabled = true
    blockNetworkLoads = true
    blockNetworkImage = true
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
    // Safe Browsing would ask a Google service about addresses. These pages have none to ask about.
    safeBrowsingEnabled = false
}

/**
 * The page that turns Mermaid text or a Vega-Lite chart into a picture. It holds only Pagoda's bundled files: the network,
 * files, content providers, storage and navigation are all off, and every request but the known ones is refused. The
 * drawing goes in as data through a message port, and only "it worked" and a size come back. It is hidden, unless
 * [onScreen] is set: then [show] puts one drawing on it for the reader to zoom.
 */
@SuppressLint("SetJavaScriptEnabled")
internal class DiagramPage(context: Context, onScreen: Boolean = false) {
    class Drawn(val width: Int, val height: Int)

    val web = WebView(if (onScreen) context else context.applicationContext)
    private val loaded = CompletableDeferred<Unit>()
    private val port: WebMessagePort
    private val pagePort: WebMessagePort
    private var answer: CompletableDeferred<Drawn?>? = null
    private var jobs = 0
    var gone = false
        private set

    init {
        web.settings.apply {
            closeOff()
            textZoom = 100
            setSupportZoom(onScreen)
            builtInZoomControls = onScreen
            displayZoomControls = false
        }
        web.setBackgroundColor(Color.TRANSPARENT)
        val loader = DiagramFiles.loader(context.applicationContext)
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                DiagramFiles.answer(loader, request)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

            override fun onPageFinished(view: WebView, url: String) {
                if (url == DiagramFiles.PAGE) loaded.complete(Unit)
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                gone = true
                answer?.complete(null)
                // True keeps Pagoda running: only the diagram is lost.
                return true
            }
        }
        val ports = web.createWebMessageChannel()
        port = ports[0]
        pagePort = ports[1]
        port.setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
            override fun onMessage(port: WebMessagePort, message: WebMessage) = read(message.data)
        })
        if (!onScreen) size(START_SIZE, START_SIZE)
        web.loadUrl(DiagramFiles.PAGE)
    }

    /** Waits until the bundled files have loaded. */
    suspend fun open() {
        loaded.await()
        web.postWebMessage(WebMessage("port", arrayOf(pagePort)), DiagramFiles.ORIGIN.toUri())
    }

    private fun read(data: String?) {
        val waiting = answer ?: return
        val result = try {
            val reply = JSONObject(data.orEmpty())
            if (reply.getInt("id") != jobs) return
            val width = reply.optInt("width")
            val height = reply.optInt("height")
            if (reply.getBoolean("ok") && width in 0..MAX_SIDE && height in 0..MAX_SIDE) Drawn(width, height) else null
        } catch (_: JSONException) {
            null
        }
        waiting.complete(result)
    }

    /** The picture, or null when Mermaid can't draw [job]. The caller sets the time limit. */
    suspend fun draw(job: DiagramJob): Bitmap? {
        val drawn = ask(job.toJson()) ?: return null
        val width = (drawn.width * job.density).toInt()
        val height = (drawn.height * job.density).toInt()
        if (width < 1 || height < 1 || width.toLong() * height > MAX_PIXELS * 11 / 10) return null
        // The page lays itself out in the screen's own pixels. A picture for paper has more, so the canvas is scaled.
        val screen = web.resources.displayMetrics.density
        size((drawn.width * screen).toInt(), (drawn.height * screen).toInt())
        // A pixel less, because the page rounds its own size down.
        ask(JSONObject().put("fits", JSONObject().put("width", drawn.width - 1).put("height", drawn.height - 1))) ?: return null
        val picture = createBitmap(width, height)
        val canvas = Canvas(picture).apply { scale(job.density / screen, job.density / screen) }
        repeat(PAINT_TRIES) {
            painted()
            if (gone) return null
            web.draw(canvas)
            if (picture.hasInk()) return picture
            delay(PAINT_WAIT_MS)
        }
        return null
    }

    /** Draws [job] on the page itself, as large as fits. False when that failed. */
    suspend fun show(job: DiagramJob): Boolean = ask(job.toJson().put("live", true)) != null

    private suspend fun ask(message: JSONObject): Drawn? {
        val waiting = CompletableDeferred<Drawn?>()
        answer = waiting
        jobs++
        port.postMessage(WebMessage(message.put("id", jobs).toString()))
        return waiting.await()
    }

    /** Waits for the page to be ready to paint what is in it now. Some versions never say so for a hidden page. */
    private suspend fun painted() {
        val ready = CompletableDeferred<Unit>()
        web.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) { ready.complete(Unit) }
        })
        withTimeoutOrNull(PAINT_WAIT_MS) { ready.await() }
    }

    private fun size(width: Int, height: Int) {
        web.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        web.layout(0, 0, width, height)
    }

    /** Frees the page. [stuck] also ends the process a diagram keeps busy, where Android lets an app do that. */
    fun close(stuck: Boolean) {
        if (stuck && !gone && Build.VERSION.SDK_INT >= 29) web.webViewRenderProcess?.terminate()
        web.destroy()
    }

    private fun Bitmap.hasInk(): Boolean {
        val row = IntArray(width)
        for (y in 0 until height) {
            getPixels(row, 0, width, 0, y, width, 1)
            if (row.any { it != 0 }) return true
        }
        return false
    }

    companion object {
        /** CSS pixels a side, and pixels in all: about 24 MB for the largest picture. */
        const val MAX_SIDE = 4_096
        const val MAX_PIXELS = 6_000_000L
        private const val START_SIZE = 1_000
        private const val PAINT_TRIES = 10
        private const val PAINT_WAIT_MS = 200L
    }
}

/** Colours of the page around the diagram, as ARGB. */
internal data class DiagramColors(
    val dark: Boolean, val background: Int, val fill: Int, val second: Int, val text: Int, val border: Int, val line: Int
)

/** One drawing. [width] is what a [chart] gets, in dp. */
internal data class DiagramJob(
    val source: String, val colors: DiagramColors, val density: Float, val zoom: Float,
    val chart: Boolean = false, val width: Int = CHART_WIDTH
) {
    fun toJson(): JSONObject = JSONObject()
        .put("source", source).put("dark", colors.dark).put("zoom", zoom.toDouble())
        .put("chart", chart).put("width", width)
        .put("maxChars", com.hydrogen.ai.model.DiagramSource.MAX_CHARS).put("maxEdges", com.hydrogen.ai.model.DiagramSource.MAX_EDGES)
        .put("maxSide", (DiagramPage.MAX_SIDE / density).toInt())
        .put("maxArea", (DiagramPage.MAX_PIXELS / (density * density)).toInt())
        // Smaller than this and the words can't be read, so the source is better.
        .put("minZoom", 0.4)
        .put("colors", JSONObject().put("background", hex(colors.background)).put("fill", hex(colors.fill))
            .put("second", hex(colors.second)).put("text", hex(colors.text)).put("border", hex(colors.border)).put("line", hex(colors.line)))

    companion object {
        /** About the width of a card in a reply on a common phone. */
        const val CHART_WIDTH = 320
    }

    private fun hex(color: Int) = "#%06x".format(java.util.Locale.ROOT, color and 0xFFFFFF)
}
