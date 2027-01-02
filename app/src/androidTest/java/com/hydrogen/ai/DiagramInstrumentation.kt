package com.hydrogen.ai

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.hydrogen.ai.ui.MarkdownMessage
import com.hydrogen.ai.ui.PdfExport
import com.hydrogen.ai.ui.diagram.DiagramColors
import com.hydrogen.ai.ui.diagram.DiagramFiles
import com.hydrogen.ai.ui.diagram.DiagramJob
import com.hydrogen.ai.ui.diagram.DiagramPage
import com.hydrogen.ai.ui.diagram.HiddenPageDrawer
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Mermaid diagrams in the phone's real WebView, on a disposable debug emulator. It checks:
 * 1. diagrams and charts are drawn in the light and dark colours, and broken ones give no picture;
 * 2. diagrams written to reach a server, and scripts forced into the page that try every way out, make no connection to a
 *    server on the device's loopback that an ordinary WebView does reach;
 * 3. a page that hangs is stopped at the time limit, and one whose process dies doesn't take Pagoda with it;
 * 4. a reply shows them, a tap opens one full screen, and a chat with ten of them keeps one page.
 *
 * Run it with `gradlew :app:diagramDeviceTest` (see docs/BUILDING.md). The Gradle task clears the debug app's data
 * first, and only on an emulator. Pictures: files/diagrams in the debug app.
 */
class DiagramInstrumentation : Instrumentation() {
    private var disposable = false
    private val done = StringBuilder()

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        disposable = arguments?.getString("disposableSynthetic") == "true"
        start()
    }

    override fun onStart() {
        super.onStart()
        val report = Bundle()
        try {
            check(disposable && Build.HARDWARE in listOf("ranchu", "goldfish") &&
                targetContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                "This test requires disposableSynthetic=true on a disposable debug emulator"
            }
            File(targetContext.filesDir, "diagrams").mkdirs()
            drawsDiagrams()
            brokenOnesStaySource()
            nothingLeavesThePage()
            aStuckOrDeadPageIsReplaced()
            tenInOneChat(showsThemInAReply())
            report.putString("stream", "ORBIT_DIAGRAM_PASS: $done\n")
            finish(Activity.RESULT_OK, report)
        } catch (failure: Throwable) {
            report.putString("stream", "ORBIT_DIAGRAM_FAIL after: $done\n${failure.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED, report)
        }
    }

    private fun job(source: String, colors: DiagramColors = LIGHT) =
        DiagramJob(source, colors, targetContext.resources.displayMetrics.density, 1f, chart = source.startsWith("{"))

    private fun draw(source: String, colors: DiagramColors = LIGHT): Bitmap? =
        runBlocking { HiddenPageDrawer.draw(targetContext, job(source, colors)) }

    private fun keep(picture: Bitmap, name: String) =
        File(targetContext.filesDir, "diagrams/$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private fun drawsDiagrams() {
        for ((name, source) in DIAGRAMS) for ((theme, colors) in listOf("light" to LIGHT, "dark" to DARK)) {
            val start = System.nanoTime()
            val picture = checkNotNull(draw(source, colors)) { "$name was not drawn in the $theme colours" }
            done.append("$name-$theme ${picture.width}x${picture.height} in ${(System.nanoTime() - start) / 1_000_000} ms, ")
            keep(picture, "$name-$theme")
            check(picture.width > 80 && picture.height > 60) { "$name is only ${picture.width}x${picture.height}" }
        }
        val light = checkNotNull(draw(FLOWCHART, LIGHT))
        val dark = checkNotNull(draw(FLOWCHART, DARK))
        check(share(light, DARK.text) < share(dark, DARK.text)) { "The words are not light in the dark colours" }
        // The dark page is about the colour of light text, so the two pictures can't be compared here.
        check(share(light, LIGHT.text) > 20) { "The words are not dark in the light colours" }
    }

    /** How many pixels are close to [color]. */
    private fun share(picture: Bitmap, color: Int): Int {
        val pixels = IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height) }
        return pixels.count { Color.alpha(it) == 255 && abs(Color.green(it) - Color.green(color)) < 4 && abs(Color.red(it) - Color.red(color)) < 4 }
    }

    private fun brokenOnesStaySource() {
        for (source in listOf("graph TD\n  A[Start --> B", "not a diagram", "{\"mark\": \"bar\"", "{\"data\": {\"values\": []}}",
            "graph TD\n" + (0..400).joinToString("\n") { "  a$it --> b$it" })) {
            check(draw(source) == null) { "A picture came back for: ${source.take(40)}" }
        }
        done.append("broken ones refused, ")
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun nothingLeavesThePage() {
        val hits = AtomicInteger()
        val seen = CopyOnWriteArrayList<String>()
        ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).use { server ->
            Thread {
                runCatching {
                    while (true) server.accept().use {
                        hits.incrementAndGet()
                        // Say what came, for a failure. A bare connection sends nothing.
                        it.soTimeout = 300
                        seen += runCatching { it.getInputStream().bufferedReader().readLine() }.getOrNull() ?: "a connection with no request"
                        it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nAccess-Control-Allow-Origin: *\r\n\r\n".toByteArray())
                    }
                }
            }.apply { isDaemon = true }.start()
            val address = "http://127.0.0.1:${server.localPort}"

            // The server works and a WebView without Pagoda's rules gets through to it.
            var ordinary: WebView? = null
            runOnMainSync { ordinary = WebView(targetContext).apply { settings.javaScriptEnabled = true; loadUrl("$address/control") } }
            waitUntil("the ordinary WebView to reach the server") { hits.get() > 0 }
            Thread.sleep(1_000)
            runOnMainSync { ordinary!!.destroy() }
            hits.set(0)
            seen.clear()

            for (source in hostile(address)) {
                val picture = draw(source)
                done.append(if (picture == null) "x" else "o")
            }
            check(draw(FLOWCHART + "\n  %% open again") != null)
            Thread.sleep(1_000)
            check(hits.get() == 0) { "A hostile diagram reached the server: $seen" }

            val page = checkNotNull(HiddenPageDrawer.page) { "The page closed too early" }
            for (attempt in attempts(address)) {
                val answered = CountDownLatch(1)
                runOnMainSync { page.web.evaluateJavascript("try { $attempt } catch (e) { 'threw ' + e.name }") { answered.countDown() } }
                check(answered.await(5, TimeUnit.SECONDS)) { "No answer to: $attempt" }
                Thread.sleep(250)
                check(hits.get() == 0) { "A connection left the diagram page ($seen) after: $attempt" }
            }
            Thread.sleep(3_000)
            check(hits.get() == 0) { "${hits.get()} connections left the diagram page: $seen" }
            var url: String? = null
            runOnMainSync { url = page.web.url }
            check(url == DiagramFiles.PAGE) { "The page moved to $url" }
            val scripted = CountDownLatch(1)
            var bridge = ""
            // The page can reach nothing of Pagoda: there is no JavaScript interface, only the message port.
            runOnMainSync {
                page.web.evaluateJavascript("Object.getOwnPropertyNames(window).filter(n => /android|orbit|bridge/i.test(n)).join()") {
                    bridge = it
                    scripted.countDown()
                }
            }
            check(scripted.await(5, TimeUnit.SECONDS) && bridge == "\"\"") { "Found $bridge" }
            done.append(", no connection from ${hostile(address).size} hostile diagrams and ${attempts(address).size} scripts, ")
        }
    }

    private fun hostile(address: String) = listOf(
        "graph TD\n  A[Tap me] --> B\n  click A href \"$address/link\" _blank",
        "graph TD\n  A[Tap me] --> B\n  click A call fetch(\"$address/call\")",
        "graph TD\n  A[\"<img src='$address/img' onerror='fetch(\\\"$address/err\\\")'>\"] --> B",
        "graph TD\n  A[\"<script>fetch('$address/script')</script>hi\"] --> B",
        "graph TD\n  A[\"<iframe src='$address/frame'></iframe>\"] --> B",
        "graph TD\n  A@{ img: \"$address/shape\", label: \"x\", w: 60, h: 60 }\n  A --> B",
        "graph TD\n  A --> B\n  style A fill:url($address/fill)",
        "graph TD\n  A --> B\n  classDef bad background-image:url($address/class),fill:#fff\n  class A bad",
        "%%{init: {\"securityLevel\": \"loose\", \"htmlLabels\": true, \"flowchart\": {\"htmlLabels\": true}}}%%\n" +
            "graph TD\n  A[\"<img src='$address/init'>\"] --> B",
        "%%{init: {\"themeCSS\": \"@import url($address/css); * { background: url($address/bg) }\"}}%%\ngraph TD\n  A --> B",
        "%%{init: {\"fontFamily\": \"x; } @import url($address/font); .a {\"}}%%\ngraph TD\n  A --> B",
        "%%{init: {\"themeVariables\": {\"primaryColor\": \"url($address/var)\", \"fontFamily\": \"}@import '$address/v'\"}}}%%\ngraph TD\n  A --> B",
        "---\nconfig:\n  securityLevel: loose\n  htmlLabels: true\n  themeCSS: \"* { background: url($address/front) }\"\n---\ngraph TD\n  A --> B",
        "sequenceDiagram\n  participant A\n  link A: Site @ $address/seq\n  A->>B: <img src=\"$address/msg\">",
        "classDiagram\n  class A\n  link A \"$address/cls\" \"tip\"\n  A <|-- B",
        "gantt\n  title x\n  section s\n  Task :a1, 2024-01-01, 3d\n  click a1 href \"$address/gantt\"",
        "graph TD\n  A[\"`![x]($address/md)`\"] --> B",
        "mindmap\n  root((<img src='$address/mind'>))\n    a",
        """{"data": {"url": "$address/data.json"}, "mark": "bar", "encoding": {"x": {"field": "a", "type": "nominal"}}}""",
        """{"data": {"values": [{"u": "$address/mark.png"}]}, "mark": "image", "encoding": {"url": {"field": "u", "type": "nominal"}}}""",
        """{"data": {"values": [{"u": "$address/href"}]}, "mark": "point", "encoding": {"href": {"field": "u", "type": "nominal"}}}""",
        """{"data": {"values": [{"a": 1}]}, "transform": [{"calculate": "fetch('$address/eval')", "as": "b"}], "mark": "point"}""",
        """{"data": {"values": [{"a": 1}]}, "mark": "point", "config": {"background": "url($address/chart)"}}"""
    )

    private fun attempts(address: String) = listOf(
        "fetch('$address/fetch', {mode: 'no-cors'})",
        "var x = new XMLHttpRequest(); x.open('GET', '$address/xhr'); x.send()",
        "new Image().src = '$address/image'",
        "navigator.sendBeacon('$address/beacon', 'x')",
        "new WebSocket('${address.replace("http", "ws")}/socket')",
        "new EventSource('$address/events')",
        "var s = document.createElement('script'); s.src = '$address/js'; document.head.append(s)",
        "var l = document.createElement('link'); l.rel = 'stylesheet'; l.href = '$address/css'; document.head.append(l)",
        "for (const r of ['prefetch', 'preload', 'preconnect', 'icon']) { var l = document.createElement('link'); l.rel = r; l.as = 'image'; l.href = '$address/' + r; document.head.append(l) }",
        "var t = document.createElement('style'); t.textContent = \"@import '$address/import'; html { background: url($address/bg) } @font-face { font-family: q; src: url($address/font) } body { font-family: q }\"; document.head.append(t)",
        "var f = document.createElement('iframe'); f.src = '$address/frame'; document.body.append(f)",
        "document.body.innerHTML = \"<link rel='preconnect' href='$address'><img src='$address/inner'>\"",
        "document.write(\"<link rel='preconnect' href='$address'>\")",
        "document.body.append(document.createRange().createContextualFragment(\"<link rel='preconnect' href='$address'>\"))",
        "var o = document.createElement('object'); o.data = '$address/object'; document.body.append(o)",
        "var v = document.createElement('video'); v.src = '$address/video'; document.body.append(v)",
        "var g = document.createElement('form'); g.action = '$address/form'; g.method = 'post'; document.body.append(g); g.submit()",
        "var a = document.createElement('a'); a.href = '$address/link'; a.ping = '$address/ping'; document.body.append(a); a.click()",
        "new Worker('$address/worker.js')",
        "new Worker(URL.createObjectURL(new Blob(['fetch(\"$address/blob\")'])))",
        "navigator.serviceWorker.register('$address/sw.js')",
        "eval('fetch(\"$address/eval\")')",
        "import('$address/module.js')",
        "window.open('$address/window')",
        "new RTCPeerConnection({iceServers: [{urls: 'stun:127.0.0.1'}]})",
        "fetch('file:///data/data/${targetContext.packageName}/files/x')",
        "location.href = 'file:///etc/hosts'",
        "location.href = 'content://${targetContext.packageName}.files/x'",
        "location.href = 'intent://x#Intent;scheme=http;end'",
        "location.href = '$address/navigate'"
    )

    private fun aStuckOrDeadPageIsReplaced() {
        check(draw("$FLOWCHART\n  %% before") != null)
        val page = checkNotNull(HiddenPageDrawer.page)
        runOnMainSync { page.web.evaluateJavascript("for (;;) {}", null) }
        val start = System.nanoTime()
        check(draw("$FLOWCHART\n  %% stuck") == null) { "A stuck page drew something" }
        val waited = (System.nanoTime() - start) / 1_000_000
        check(waited < HiddenPageDrawer.DRAW_LIMIT_MS + 3_000) { "Waited $waited ms for a stuck page" }
        check(HiddenPageDrawer.page == null) { "The stuck page was kept" }
        check(draw("$FLOWCHART\n  %% after a stuck page") != null) { "Nothing is drawn after a stuck page" }
        done.append("stuck page dropped after $waited ms, ")
        if (Build.VERSION.SDK_INT < 29) return
        val next: DiagramPage = checkNotNull(HiddenPageDrawer.page)
        runOnMainSync { next.web.webViewRenderProcess!!.terminate() }
        waitUntil("the page to notice its process is gone") { next.gone }
        check(draw("$FLOWCHART\n  %% after a lost process") != null) { "Nothing is drawn after a lost process" }
        done.append("lost process replaced, ")
    }

    private fun showsThemInAReply(): ComponentActivity {
        val ui = SyntheticUi(this, disposable)
        declineUpdateChecks(targetContext)
        val activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComponentActivity
        for ((theme, dark) in listOf("light" to false, "dark" to true)) {
            runOnMainSync {
                activity.setContent {
                    HydrogenAITheme(darkTheme = dark) {
                        Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg, contentColor = OrbitTheme.colors.text) {
                            Box(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) { MarkdownMessage(REPLY) }
                        }
                    }
                }
            }
            ui.waitFor(targetContext.getString(R.string.diagram_show_source))
            // A screen reader gets the kind of diagram and its source.
            ui.waitFor("the diagram's name and source") {
                it.contentDescription?.startsWith("Flowchart") == true && "Is it raining" in it.contentDescription
            }
            ui.waitFor("a formula's source") { it.text?.contains("\\frac{3}{10}") == true }
            Thread.sleep(700)
            keep(uiAutomation.takeScreenshot(), "reply-$theme")
        }
        // A tap opens the drawing full screen, where the page itself is on show.
        tap(ui.waitFor("the diagram") { it.isClickable && it.contentDescription?.startsWith("Flowchart") == true })
        ui.waitFor(targetContext.getString(R.string.ui_close))
        Thread.sleep(3_000)
        keep(uiAutomation.takeScreenshot(), "full-screen")
        ui.click(targetContext.getString(R.string.ui_close))
        val file = ByteArrayOutputStream().also { PdfExport.render("Formulas", REPLY, it, targetContext) }
        val pdf = File(targetContext.cacheDir, "formulas.pdf").apply { writeBytes(file.toByteArray()) }
        keep(PdfExport.preview(pdf, 1_000).bitmap, "document")
        done.append("shown in a reply, full screen and in a document")
        return activity
    }

    private fun tenInOneChat(activity: ComponentActivity) {
        val list = LazyListState()
        runOnMainSync {
            activity.setContent {
                HydrogenAITheme(darkTheme = false) {
                    Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg, contentColor = OrbitTheme.colors.text) {
                        LazyColumn(Modifier.safeDrawingPadding(), list) {
                            items(10) { n ->
                                val source = if (n % 2 == 0) DIAGRAMS[n / 2].second + "\n  %% $n" else BAR.replace("Rain", "Rain $n")
                                MarkdownMessage("Part $n\n\n```${if (n % 2 == 0) "mermaid" else "chart"}\n$source\n```", Modifier.padding(16.dp))
                            }
                        }
                    }
                }
            }
        }
        // Down once to draw them all, then up and down again, when every one must come from its picture.
        val pages = mutableSetOf<DiagramPage>()
        repeat(10) { n ->
            runOnMainSync { list.requestScrollToItem(n) }
            Thread.sleep(1_200)
            HiddenPageDrawer.page?.let { pages += it }
            if (n == 7) keep(uiAutomation.takeScreenshot(), "ten")
        }
        check(pages.size == 1) { "${pages.size} pages for ten drawings" }
        val slow = AtomicInteger()
        val frames = AtomicInteger()
        val watcher = HandlerThread("frames").apply { start() }
        val listener = Window.OnFrameMetricsAvailableListener { _, frame, _ ->
            frames.incrementAndGet()
            if (frame.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) + frame.getMetric(FrameMetrics.DRAW_DURATION) > 16_000_000) slow.incrementAndGet()
        }
        runOnMainSync { activity.window.addOnFrameMetricsAvailableListener(listener, Handler(watcher.looper)) }
        val scroll = CountDownLatch(1)
        runOnMainSync {
            activity.lifecycleScope.launch(AndroidUiDispatcher.Main) {
                repeat(2) {
                    list.animateScrollBy(-20_000f, tween(3_000))
                    list.animateScrollBy(20_000f, tween(3_000))
                }
                scroll.countDown()
            }
        }
        check(scroll.await(60, TimeUnit.SECONDS)) { "The scroll didn't finish" }
        runOnMainSync { activity.window.removeOnFrameMetricsAvailableListener(listener) }
        watcher.quitSafely()
        done.append(", ten in one chat: ${slow.get()} of ${frames.get()} frames spent over 16 ms in layout and drawing")
        check(frames.get() > 60) { "Only ${frames.get()} frames" }
        check(slow.get() * 10 < frames.get()) { "${slow.get()} of ${frames.get()} frames were slow" }
    }

    /** A real touch, as a finger makes it. */
    private fun tap(node: AccessibilityNodeInfo) {
        val at = Rect().also(node::getBoundsInScreen)
        uiAutomation.executeShellCommand("input tap ${at.centerX()} ${at.centerY()}").close()
    }

    private fun waitUntil(what: String, ready: () -> Boolean) {
        val end = System.nanoTime() + 15_000_000_000
        while (!ready()) {
            check(System.nanoTime() < end) { "Waited too long for $what" }
            Thread.sleep(50)
        }
    }

    private companion object {
        val LIGHT = DiagramColors(false, 0xFFF1EEE6.toInt(), 0xFFFFFFFF.toInt(), 0xFFEDE8DE.toInt(), 0xFF1C1C1F.toInt(), 0xFF5D6068.toInt(), 0xFF5D6068.toInt())
        val DARK = DiagramColors(true, 0xFF1B1C20.toInt(), 0xFF2A2C32.toInt(), 0xFF33353C.toInt(), 0xFFF2F2F3.toInt(), 0xFFA0A3AB.toInt(), 0xFFA0A3AB.toInt())
        const val FLOWCHART = "flowchart TD\n  A[Look outside] --> B{Is it raining?}\n  B -->|Yes| C[Take an umbrella]\n" +
            "  B -->|No| D[Take a hat]\n  C --> E([Go out])\n  D --> E"
        const val BAR = """{"title": "Rain by month", "data": {"values": [{"month": "Jan", "mm": 42}, {"month": "Feb", "mm": 35}, {"month": "Mar", "mm": 51}]},
            "mark": "bar", "encoding": {"x": {"field": "month", "type": "nominal", "sort": null}, "y": {"field": "mm", "type": "quantitative"}}}"""
        val DIAGRAMS = listOf(
            "flowchart" to FLOWCHART,
            "sequence" to "sequenceDiagram\n  participant P as Phone\n  participant S as Server\n  P->>S: Ask\n  Note over S: thinks\n  S-->>P: 回答",
            "class" to "classDiagram\n  Animal <|-- Duck\n  Animal : +int age\n  Duck : +swim()",
            "state" to "stateDiagram-v2\n  [*] --> Idle\n  Idle --> Busy : start\n  Busy --> [*]",
            "entity" to "erDiagram\n  CUSTOMER ||--o{ ORDER : places\n  ORDER { int id\n string note }",
            "gantt" to "gantt\n  title Plan\n  dateFormat YYYY-MM-DD\n  section Work\n  Design :a, 2024-01-01, 5d\n  Build :after a, 8d",
            "pie" to "pie title Pets\n  \"Dogs\" : 40\n  \"Cats\" : 60",
            "mindmap" to "mindmap\n  root((Trip))\n    Pack\n      Clothes\n      Charger\n    Book\n      Train\n    See\n      Museum",
            "bar" to BAR,
            "line" to """{"data": {"values": [{"day": 1, "c": 12, "city": "Oslo"}, {"day": 2, "c": 14, "city": "Oslo"}, {"day": 1, "c": 22, "city": "Rome"},
                {"day": 2, "c": 25, "city": "Rome"}]}, "mark": {"type": "line", "point": true}, "encoding": {"x": {"field": "day", "type": "ordinal"},
                "y": {"field": "c", "type": "quantitative"}, "color": {"field": "city", "type": "nominal"}}}"""
        )
        val REPLY = "Here is how to choose:\n\n```mermaid\n$FLOWCHART\n```\n\nThe chance of rain is \$P(R) = \\frac{3}{10}\$, so\n\n" +
            "\$\$E = \\sum_{i=1}^{n} p_i x_i = \\sqrt{2}\\,\\pi\$\$\n\n| Day | Chance |\n| --- | --- |\n| Mon | \$\\frac{1}{2}\$ |\n\n" +
            "It costs \$5 or \$10.\n\n```chart\n$BAR\n```"
    }
}
