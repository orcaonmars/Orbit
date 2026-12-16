package com.hydrogen.ai.ui

import com.hydrogen.ai.network.ModelListResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogStateTest {
    private val url = "https://models.example.org"

    @Test fun emptyIsNotAFailedRequestAndOffersManualEntry() = runBlocking {
        val empty = loadCatalog(url) { ModelListResult.Success(emptyList(), emptySet()) }
        assertFalse(empty.failed)
        assertFalse(empty.isLoading)
        assertTrue(empty.message.orEmpty().contains("enter a model name"))
        assertEquals(emptySet<String>(), empty.reasoningModelIds)
        assertEquals(url, empty.baseUrl)
    }

    @Test fun singularAndPluralResultsPreserveIdsAndCapabilities() = runBlocking {
        val ids = listOf("oak", "pine")
        val single = loadCatalog(url) { ModelListResult.Success(ids.take(1)) }
        val many = loadCatalog(url) { ModelListResult.Success(ids, setOf("pine")) }
        assertEquals("1 model available.", single.message)
        assertEquals("2 models available.", many.message)
        assertEquals(ids, many.modelIds)
        assertEquals(setOf("pine"), many.reasoningModelIds)
    }

    @Test fun unavailableCatalogUsesActionableMessagesWithoutRawTransportDetails() = runBlocking {
        val unavailable = "Check the service address."
        val result = loadCatalog(url) { ModelListResult.Failure(unavailable) }
        assertTrue(result.failed)
        assertEquals(unavailable, result.message)
        val thrown = loadCatalog(url) { throw IllegalStateException("private transport details") }
        val blank = loadCatalog(url) { ModelListResult.Failure(" ") }
        assertTrue(thrown.failed)
        assertFalse(thrown.isLoading)
        assertEquals("Couldn’t load models. Check your connection and try again.", thrown.message)
        assertEquals(thrown, blank)
    }

    @Test(expected = CancellationException::class)
    fun cancellationDoesNotShowAnErrorOrReplaceNewerResults() {
        runBlocking { loadCatalog(url) { throw CancellationException() } }
    }
}
