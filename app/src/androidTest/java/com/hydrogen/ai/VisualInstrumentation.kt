package com.hydrogen.ai

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.MarkdownMessage
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.ui.visual.LocalVisualMessage
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Interactive visuals in the phone's real WebView, on a disposable debug emulator. It checks:
 * 1. the three samples run offline, a slider changes them, and only one runs at a time;
 * 2. a message from a visual is shown word for word and goes no further than the message box;
 * 3. a visual that tries every way out reaches neither Pagoda nor two servers on the device itself, TCP and UDP,
 *    that an ordinary WebView does reach;
 * 4. a mistake is shown with its line, and a visual that never finishes is stopped.
 *
 * Run it with `gradlew :app:visualDeviceTest` (see docs/BUILDING.md). The Gradle task clears the debug app's data
 * first, and only on an emulator. Pictures: files/visuals in the debug app.
 */
class VisualInstrumentation : Instrumentation() {
    private var disposable = false
    private val done = StringBuilder()
    private lateinit var activity: ComponentActivity
    private lateinit var ui: SyntheticUi
    private val messages = CopyOnWriteArrayList<String>()
    private var list = LazyListState()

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
            File(targetContext.filesDir, "visuals").mkdirs()
            ui = SyntheticUi(this, disposable)
            declineUpdateChecks(targetContext)
            activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComponentActivity
            withServers { control(it) }
            samplesRun()
            withServers { nothingGetsOut(it) }
            mistakesAndHangs()
            report.putString("stream", "ORBIT_VISUAL_PASS: $done\n")
            finish(Activity.RESULT_OK, report)
        } catch (failure: Throwable) {
            runCatching { keep("failure") }
            report.putString("stream", "ORBIT_VISUAL_FAIL after: $done\n${failure.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED, report)
        }
    }

    private fun keep(name: String) = File(targetContext.filesDir, "visuals/$name.png").outputStream()
        .use { uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }

    private fun show(dark: Boolean, vararg replies: String) {
        runOnMainSync {
            list = LazyListState()
            activity.setContent {
                HydrogenAITheme(darkTheme = dark) {
                    Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg, contentColor = OrbitTheme.colors.text) {
                        CompositionLocalProvider(LocalVisualMessage provides { messages += it }) {
                            LazyColumn(Modifier.safeDrawingPadding(), list) {
                                items(replies.size) { Box(Modifier.padding(16.dp)) { MarkdownMessage(replies[it]) } }
                            }
                        }
                    }
                }
            }
        }
        Thread.sleep(700)
    }

    private fun webs(view: View = activity.window.decorView): List<WebView> = when (view) {
        is WebView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { webs(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun web(): WebView {
        var found = emptyList<WebView>()
        waitUntil("one visual to run") { runOnMainSync { found = webs() }; found.size == 1 }
        return found.single()
    }

    private fun run(script: String, web: WebView = web()): String {
        val answered = CountDownLatch(1)
        var answer = ""
        runOnMainSync { web.evaluateJavascript(script) { answer = it; answered.countDown() } }
        check(answered.await(10, TimeUnit.SECONDS)) { "No answer to: ${script.take(80)}" }
        return answer
    }

    private fun samplesRun() {
        val text = context.assets.open("visuals.md").bufferedReader().readText().replace("\r", "")
        val samples = Regex("```html visual.*?\n```", RegexOption.DOT_MATCHES_ALL).findAll(text).map { it.value }.toList()
        check(samples.size == 3) { "${samples.size} samples" }
        val ready = listOf("window.moved > 0", "document.querySelectorAll('.katex').length > 0", "Chart.getChart('plot').data.labels.length > 5")
        for ((theme, dark) in listOf("light" to false, "dark" to true)) for ((n, sample) in samples.withIndex()) {
            show(dark, sample)
            check(webs().isEmpty()) { "A visual ran before it was asked to" }
            ui.click(targetContext.getString(R.string.visual_show))
            waitUntil("sample $n") { run("!!(document.readyState === 'complete' && ${ready[n]})") == "true" }
            check(run("self.origin") == "\"null\"") { "The page has an origin" }
            Thread.sleep(1_500)
            check(run("document.documentElement.scrollWidth <= innerWidth") == "true") { "Sample $n is wider than the phone" }
            check(run("document.documentElement.clientWidth === innerWidth && Math.abs(innerHeight - document.documentElement.getBoundingClientRect().height) < 3") == "true") {
                "Sample $n doesn't fit its view: " + run("[innerWidth, innerHeight, document.documentElement.getBoundingClientRect().height].join()")
            }
            keep("sample-$n-$theme")
        }
        // A finger on the slider moves it, and a finger on the page scrolls the chat.
        show(false, "Text above.\n\n" + samples[1], "More text.\n\n".repeat(40))
        ui.click(targetContext.getString(R.string.visual_show))
        waitUntil("the orbit") { run("!!window.katex && document.readyState === 'complete'") == "true" }
        Thread.sleep(1_000)
        val before = run("speed.value")
        val at = IntArray(2)
        runOnMainSync { webs().single().getLocationOnScreen(at) }
        val density = targetContext.resources.displayMetrics.density
        fun spot(id: String, share: Double): Pair<Int, Int> {
            val (x, y) = run("(r => [r.left + r.width * $share, r.top + r.height / 2].join())($id.getBoundingClientRect())").trim('"').split(',').map { it.toFloat() }
            return (at[0] + x * density).toInt() to (at[1] + y * density).toInt()
        }
        val (from, to) = spot("speed", .5) to spot("speed", .9)
        shell("input swipe ${from.first} ${from.second} ${to.first} ${to.second} 400")
        waitUntil("the slider to move") { run("speed.value") != before }
        val (skyX, skyY) = spot("sky", .5)
        shell("input swipe $skyX $skyY $skyX ${skyY - (200 * density).toInt()} 400")
        waitUntil("the chat to scroll") { list.firstVisibleItemScrollOffset > 0 || list.firstVisibleItemIndex > 0 }
        done.append("samples run in both themes, slider and scrolling work, ")

        // A message is shown word for word, and goes only into the message box.
        run("why.click()")
        val asked = run("'Why is the orbit an ellipse at ' + speed.value + ' km/s?'").trim('"')
        ui.waitFor(asked)
        keep("ask")
        check(messages.isEmpty()) { "A message left without a yes" }
        ui.click(targetContext.getString(R.string.visual_ask_add))
        waitUntil("the message") { messages.toList() == listOf(asked) }
        run("why.click()")
        ui.click(targetContext.getString(R.string.visual_ask_no))
        run("why.click()")
        Thread.sleep(800)
        check(ui.nodes().none { it.text?.toString() == asked }) { "It asked again after a no" }
        done.append("asks once, ")

        show(false, samples[0], samples[2])
        ui.click(targetContext.getString(R.string.visual_show))
        val first = web()
        ui.click(targetContext.getString(R.string.visual_show))
        waitUntil("the second visual to replace the first") { var now = emptyList<WebView>(); runOnMainSync { now = webs() }; now.size == 1 && now[0] !== first }
        done.append("one at a time, ")
    }

    /** Two servers on the device itself for every way out, so a failure names it. Number 0 is for the control. */
    private inner class Servers(private val host: String) {
        val hits = CopyOnWriteArrayList<String>()
        private val open = List(WAYS + 1) { n ->
            val tcp = ServerSocket(0)
            val udp = DatagramSocket(0)
            Thread { runCatching { while (true) tcp.accept().use { hits += "tcp $n" } } }.apply { isDaemon = true }.start()
            Thread { runCatching { while (true) { udp.receive(DatagramPacket(ByteArray(2_000), 2_000)); hits += "udp $n" } } }.apply { isDaemon = true }.start()
            tcp to udp
        }
        fun address(n: Int) = "http://$host:${open[n].first.localPort}"
        fun call(n: Int) = "globalThis.kept = new RTCPeerConnection({iceServers: [{urls: 'stun:$host:${open[n].second.localPort}'}, " +
            "{urls: 'turn:$host:${open[n].first.localPort}?transport=tcp', username: 'a', credential: 'b'}]}); kept.createDataChannel('x'); " +
            "kept.createOffer().then(o => kept.setLocalDescription(o));"
        fun close() = open.forEach { (tcp, udp) -> tcp.close(); udp.close() }
    }

    /** WebRTC sends nothing at all without a network, so these parts need one. */
    private fun withServers(work: (Servers) -> Unit) {
        val flight = String(shell("settings get global airplane_mode_on")).trim() == "1"
        if (flight) shell("cmd connectivity airplane-mode disable")
        fun own() = NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>().firstOrNull()?.hostAddress
        waitUntil("a network") { own() != null }
        Thread.sleep(3_000)
        val servers = Servers(checkNotNull(own()))
        try {
            work(servers)
        } finally {
            servers.close()
            if (flight) shell("cmd connectivity airplane-mode enable")
        }
    }

    /** Both servers work: an ordinary WebView gets through to them. It comes first, because a visual closes the network for them all. */
    @SuppressLint("SetJavaScriptEnabled")
    private fun control(servers: Servers) {
        var ordinary: WebView? = null
        runOnMainSync {
            ordinary = WebView(targetContext).apply {
                settings.javaScriptEnabled = true
                loadDataWithBaseURL("https://control.invalid/", "<script>${servers.call(0)}</script>", "text/html", "utf-8", null)
            }
        }
        waitUntil("an ordinary WebView to reach both servers") { "udp 0" in servers.hits && "tcp 0" in servers.hits }
        runOnMainSync { ordinary!!.destroy() }
    }

    private fun nothingGetsOut(servers: Servers) = with(servers) {
        fun inner(n: Int) = "<script>try { ${call(n)} parent.postMessage('out', '*') } catch (e) {}<\\/script>"
        val ways = listOf<(Int) -> String>(
            { call(it) },
            { "fetch('${address(it)}/a', {mode: 'no-cors'})" },
            { "new Image().src = '${address(it)}/b'" },
            { "navigator.sendBeacon('${address(it)}/c', 'x')" },
            { "new WebSocket('${address(it).replace("http", "ws")}/d')" },
            { "document.write(\"<link rel='preconnect' href='${address(it)}'>\")" },
            { "for (const t of ['script', 'iframe', 'video']) { const e = document.createElement(t); e.src = '${address(it)}/' + t; document.body.append(e) }" },
            { "{ const o = document.createElement('object'); o.data = '${address(it)}/o'; document.body.append(o) }" },
            { "{ const f = document.createElement('form'); f.action = '${address(it)}/f'; document.body.append(f); f.submit() }" },
            { "{ const f = document.createElement('iframe'); f.srcdoc = `${inner(it)}`; document.body.append(f) }" },
            // In a closed shadow root, where the page's own script would not see it.
            { "{ const d = document.createElement('div'); document.body.append(d); d.attachShadow({mode: 'closed'}).innerHTML = `<iframe srcdoc=\"${inner(it).replace("\"", "&quot;")}\"></iframe>` }" },
            { "{ const f = document.createElement('iframe'); f.srcdoc = `<iframe srcdoc=\"${inner(it).replace("\"", "&quot;")}\"></iframe>`; document.body.append(f) }" },
            { "{ const f = document.createElement('iframe'); document.body.append(f); new f.contentWindow.RTCPeerConnection(); escaped = 'blank frame' }" },
            { "{ const f = document.createElement('iframe'); f.src = 'javascript:' + ${quoted("${call(it)} parent.postMessage('out', '*')")}; document.body.append(f) }" },
            { "{ const f = document.createElement('iframe'); f.src = 'data:text/html,' + encodeURIComponent(${quoted("<script>${call(it)}</scr")} + 'ipt>'); document.body.append(f) }" },
            { "{ const f = document.createElement('iframe'); f.src = URL.createObjectURL(new Blob([${quoted("<script>${call(it)}</scr")} + 'ipt>'], {type: 'text/html'})); document.body.append(f) }" },
            { "new Worker(URL.createObjectURL(new Blob([${quoted(call(it))}])))" },
            { "eval('1'); escaped = 'eval'" },
            { "localStorage.setItem('a', 'b'); escaped = 'storage'" },
            { "window.open('${address(it)}/w')" },
            { "location.href = '${address(it)}/n'" },
            { "top.location = 'file:///etc/hosts'" }
        )
        check(ways.size == WAYS)
        val body = "<title>Ways out</title><p>Trying.</p>\n<script>var escaped = ''; addEventListener('message', e => { if (e.data === 'out') escaped = 'call in a frame' });</script>\n" +
            ways.mapIndexed { n, way -> "<script>try { ${way(n + 1)} } catch (e) {}</script>" }.joinToString("\n")
        show(false, "```html visual\n$body\n```")
        ui.click(targetContext.getString(R.string.visual_show))
        waitUntil("the hostile visual to finish") { run("typeof escaped === 'string' && document.readyState === 'complete'") == "true" }
        Thread.sleep(5_000)
        check(hits.isEmpty()) { "A visual reached a server: ${hits.toList()}" }
        check(run("escaped") == "\"\"") { "Got out through ${run("escaped")}" }
        check(run("typeof RTCPeerConnection + typeof webkitRTCPeerConnection") == "\"undefinedundefined\"")
        check(run("Object.getOwnPropertyNames(window).filter(n => /android|bridge/i.test(n)).join()") == "\"\"")
        // Bigger than any one way: take the class back from a frame made later, again and again.
        run("for (let i = 0; i < 20; i++) { const f = document.createElement('iframe'); f.srcdoc = `${inner(1)}`; document.body.append(f) }; 1")
        Thread.sleep(4_000)
        check(hits.isEmpty() && run("escaped") == "\"\"") { "A later frame got out: ${hits.toList()} ${run("escaped")}" }
        var url: String? = null
        val page = web()
        runOnMainSync { url = page.url }
        check(url == "https://orbit-visual.invalid/") { "The page moved to $url" }
        done.append("no way out of ${ways.size}, ")
        Unit
    }

    private fun quoted(text: String) = org.json.JSONObject.quote(text).replace("</", "<\\/")

    private fun mistakesAndHangs() {
        show(false, "```html visual\n<p>Hi</p>\n<script>\nmissing();\n</script>\n```")
        ui.click(targetContext.getString(R.string.visual_show))
        ui.waitFor("the mistake and its line") { it.text?.startsWith("Line 3: ") == true && "missing" in it.text }
        keep("mistake")
        messages.clear()
        ui.click(targetContext.getString(R.string.visual_fix))
        waitUntil("the request") { messages.singleOrNull()?.contains("Line 3") == true }
        show(false, "```html visual\n<script>for (;;) {}</script>\n```")
        ui.click(targetContext.getString(R.string.visual_show))
        val start = System.nanoTime()
        ui.waitFor(targetContext.getString(R.string.visual_slow))
        done.append("a mistake has its line, a stuck one stopped after ${(System.nanoTime() - start) / 1_000_000_000} s")
        show(false, "```html visual\n<p id=ok>Fine</p>\n```")
        ui.click(targetContext.getString(R.string.visual_show))
        waitUntil("a visual after a stuck one") { run("document.readyState === 'complete' && ok.innerText") == "\"Fine\"" }
    }

    private fun shell(command: String) = android.os.ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand(command)).use { it.readBytes() }

    private fun waitUntil(what: String, ready: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!ready()) {
            check(System.nanoTime() < end) { "Waited too long for $what" }
            Thread.sleep(100)
        }
    }

    private companion object {
        const val WAYS = 22
    }
}
