package com.hydrogen.ai.ui

import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.model.SavedConnections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The model menu groups models under their server (docs/ORBIT_DESIGN.md, "Header"). */
class ConnectionGroupingTest {
    private val studio = "http://10.0.2.2:1234/v1"
    private val other = "http://192.168.1.20:11434/v1"

    private fun relay(url: String, model: String) = SavedConnection(ProviderRoute.GEMINI_HYDROGEN_RELAY, url, model)

    @Test
    fun modelsOnOneServerShareAGroup() {
        val list = listOf(relay(studio, "gemma-3"), relay(studio, "qwen2.5"), relay(other, "llama3"))
        val groups = groupByServer(list)
        assertEquals(2, groups.size)
        assertEquals(listOf("gemma-3", "qwen2.5"), groups[0].second.map { it.modelId })
        assertEquals(listOf("llama3"), groups[1].second.map { it.modelId })
        assertEquals(SavedConnections.serverLabel(list[0]), groups[0].first)
    }

    @Test
    fun theMostRecentServerComesFirst() {
        // Most recent first: llama3 was used last, then gemma-3, then qwen2.5.
        val list = listOf(relay(other, "llama3"), relay(studio, "gemma-3"), relay(other, "phi4"), relay(studio, "qwen2.5"))
        val groups = groupByServer(list)
        assertEquals(listOf(SavedConnections.serverLabel(list[0]), SavedConnections.serverLabel(list[1])), groups.map { it.first })
        assertEquals(listOf("llama3", "phi4"), groups[0].second.map { it.modelId })
        assertEquals(listOf("gemma-3", "qwen2.5"), groups[1].second.map { it.modelId })
    }

    @Test
    fun searchUsesNicknameFriendlyNameAndServerWithoutReordering() {
        val first = relay(studio, "gemini-2.5-flash").copy(label = "Daily assistant")
        val second = relay(other, "qwen2.5:7b-instruct")
        val third = relay(studio, "gemini-2.5-pro")
        val connections = listOf(first, second, third)
        assertEquals(listOf(first, third), searchConnections(connections, "  GEMINI 2.5 "))
        assertEquals(listOf(first), searchConnections(connections, "daily FLASH"))
        assertEquals(listOf(second), searchConnections(connections, "192.168.1.20 qwen"))
        assertEquals(connections, searchConnections(connections, "  "))
        assertTrue(searchConnections(connections, "not-installed").isEmpty())
    }

    @Test
    fun distinctPathsOnTheSameHostAreDifferentServices() {
        val a = relay("https://example.com/first/v1", "a")
        val b = relay("https://example.com/second/v1", "b")
        val groups = groupByServer(listOf(a, b))
        assertEquals(2, groups.size)
        assertEquals(2, groups.map { it.first }.distinct().size)
        assertEquals(listOf(a), groups[0].second)
        assertEquals(listOf(b), groups[1].second)
    }

    @Test
    fun groupsAndSearchUseEndpointIdentityAndDisplayDistinctPaths() {
        val a = relay("HTTPS://EXAMPLE.COM/Tenant/v1", "first")
        val same = relay("https://example.com/Tenant", "second")
        val different = relay("https://example.com/tenant/v1", "third")
        val groups = groupByServer(listOf(a, same, different))
        assertEquals(2, groups.size)
        assertEquals(listOf(a, same), groups[0].second)
        assertEquals("example.com/Tenant/v1", groups[0].first)
        assertEquals("example.com/tenant/v1", groups[1].first)
        assertEquals(listOf(a, same, different), searchConnections(listOf(a, same, different), "tenant"))
    }

    @Test
    fun noModelsMeansNoGroups() {
        assertTrue(groupByServer(emptyList()).isEmpty())
    }

    @Test
    fun multipleLocalServersKeepDistinctProviderNames() {
        assertEquals("Local server", providerName("LM Studio, 192.168.1.10", local = true, multipleLocal = false))
        assertEquals("LM Studio, 192.168.1.10", providerName("LM Studio, 192.168.1.10", local = true, multipleLocal = true))
        assertEquals("Ollama, 192.168.1.10", providerName("Ollama, 192.168.1.10", local = true, multipleLocal = true))
        assertEquals("Google AI Studio", providerName("Google AI Studio", local = false, multipleLocal = true))
    }
    @Test fun savedProviderCatalogLabelsDistinguishPathsAndRedactUrlCredentials() {
        val a = relay("https://example.com/first/v1", "m")
        val b = relay("https://example.com/second/v1", "m")
        assertEquals("example.com/first/v1", savedProviderEndpoint(a))
        assertEquals("example.com/second/v1", savedProviderEndpoint(b))
        assertEquals("example.com/private", savedProviderEndpoint(a.copy(baseUrl = "https://user:pass@example.com/private?key=secret#token")))
    }

}
