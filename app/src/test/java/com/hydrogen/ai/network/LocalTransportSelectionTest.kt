package com.hydrogen.ai.network

import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.net.URLConnection
import java.net.URLStreamHandler
import org.junit.Assert.*
import org.junit.Test

class LocalTransportSelectionTest {
    @Test fun localCatalogsAndChatsNeverUseTheSystemProxy() {
        for (host in listOf("127.0.0.1:11434", "127.0.0.1:1234", "[::1]:1234", "localhost:1234", "10.0.2.2:1234", "192.168.1.20:1234", "models.example")) {
            for (path in listOf("models", "chat/completions", "responses")) {
                var direct: Boolean? = null
                val handler = object : URLStreamHandler() {
                    fun fake(u: URL) = object : HttpURLConnection(u) {
                        override fun connect() {}
                        override fun disconnect() {}
                        override fun usingProxy() = false
                    }
                    override fun openConnection(u: URL): URLConnection { direct = false; return fake(u) }
                    override fun openConnection(u: URL, proxy: Proxy): URLConnection {
                        assertEquals(Proxy.NO_PROXY, proxy)
                        direct = true
                        return fake(u)
                    }
                }
                val endpoint = URL(null, "http://$host/v1/$path", handler)
                if (endpoint.host == "10.0.2.2") {
                    assertThrows(java.io.IOException::class.java) { providerConnection(endpoint) }
                    assertNull("blocked before either connection is opened", direct)
                    providerConnection(URL(null, "https://$host/v1/$path", handler))
                } else {
                    providerConnection(endpoint)
                }
                assertEquals(host.startsWith("127.") || host.startsWith("[::1]") || host.startsWith("localhost:"), direct)
            }
        }
    }
}
