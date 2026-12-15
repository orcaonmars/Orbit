package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorLogAddAndEntryTest {

    private fun entry(id: String, at: Long, message: String = "m") = ErrorLogEntry(
        id = id, atEpochMs = at, category = ProviderErrorCategory.OVERLOADED, message = message
    )

    @Test fun stoppedRepliesAreNeverRecorded() {
        assertFalse(ErrorLog.shouldRecord(ProviderError(ProviderErrorCategory.CANCELLED, userMessage = "Stopped")))
        assertTrue(ErrorLog.shouldRecord(ProviderError(ProviderErrorCategory.OVERLOADED, userMessage = "Busy")))
        assertTrue(ErrorLog.shouldRecord(ProviderError(ProviderErrorCategory.NETWORK_TIMEOUT, userMessage = "Offline")))
    }

    @Test fun keyEchoedAsModelOrSourceIsHiddenEverywhere() {
        val key = "LOCAL_FAKE_KEY_7hQ2mZ4w"
        val error = ProviderError(
            category = ProviderErrorCategory.SERVER_5XX,
            httpStatus = 503,
            userMessage = "Down",
            technicalDetail = "HTTP 503",
            sourceLayer = "server:$key"
        )
        val logged = ErrorLog.entryFor(
            id = "e1", error = error, atEpochMs = 1L, service = null,
            baseUrl = "http://127.0.0.1:1234/v1", modelId = key, knownSecrets = listOf(key)
        )
        assertFalse(logged.toString().contains(key))
        assertFalse(ErrorLog.encode(listOf(logged)).contains(key))
        assertEquals("[hidden]", logged.modelId)
        assertEquals("server:[hidden]", logged.sourceLayer)
        assertEquals("127.0.0.1:1234", logged.serverHost)
    }

    @Test fun savedEntriesHideKeyShapedMetadataWhenLoaded() {
        val saved = ErrorLogEntry(
            id = "old", atEpochMs = 1L, category = ProviderErrorCategory.SERVER_5XX, message = "Down",
            // Built at run time so no key-shaped text sits in the source.
            modelId = "sk-" + "ant-" + "a".repeat(16), sourceLayer = "server:sk-" + "or-" + "b".repeat(16)
        )
        val loaded = ErrorLog.decode(kotlinx.serialization.json.Json.encodeToString(
            kotlinx.serialization.builtins.ListSerializer(ErrorLogEntry.serializer()), listOf(saved)
        )).single()
        assertEquals("[hidden]", loaded.modelId)
        assertEquals("server:[hidden]", loaded.sourceLayer)
        assertEquals("Down", loaded.message)
    }

    @Test fun namedServiceEntryKeepsNoServerHostAndTrimsFields() {
        val error = ProviderError(
            category = ProviderErrorCategory.OVERLOADED,
            httpStatus = 529,
            userMessage = "Service busy",
            technicalDetail = "HTTP 529",
            retryAfterSeconds = 30,
            sourceLayer = "  relay  "
        )
        val logged = ErrorLog.entryFor(
            id = "  e1  ", error = error, atEpochMs = 42L, service = "  Anthropic  ",
            baseUrl = "https://api.example.com:9000/v1", modelId = "  model-x  "
        )
        assertEquals(
            ErrorLogEntry(
                id = "e1", atEpochMs = 42L, category = ProviderErrorCategory.OVERLOADED, httpStatus = 529,
                service = "Anthropic", serverHost = "", modelId = "model-x", message = "Service busy",
                detail = "HTTP 529", sourceLayer = "relay", retryAfterSeconds = 30
            ),
            logged
        )
        assertEquals(ProviderErrorCategory.OVERLOADED.title, logged.title)
    }

    @Test fun ownServerEntryRecordsHostAndPortOnly() {
        val error = ProviderError(ProviderErrorCategory.NETWORK_TIMEOUT, userMessage = "Can't reach it")
        fun host(baseUrl: String) =
            ErrorLog.entryFor("id", error, 1L, service = null, baseUrl = baseUrl, modelId = "m").serverHost
        assertEquals("192.168.1.20:11434", host("http://192.168.1.20:11434/v1"))
        assertEquals("example.com", host("  https://example.com/v1/chat  "))
        assertEquals("", host("not a url with spaces"))
        assertEquals("", host(""))
    }

    @Test fun longServiceNameIsCapped() {
        val error = ProviderError(ProviderErrorCategory.OVERLOADED, userMessage = "Busy")
        val logged = ErrorLog.entryFor("id", error, 1L, service = "S".repeat(100), baseUrl = "", modelId = "m")
        assertEquals(ErrorLog.MAX_SERVICE_LENGTH, logged.service!!.length)
    }

    @Test fun addingToAnEmptyLogGivesOneEntry() {
        assertEquals(listOf(entry("a", 1L)), ErrorLog.add(emptyList(), entry("a", 1L)))
    }

    @Test fun addingKeepsNewestFirstWhateverTheInsertOrder() {
        val log = ErrorLog.add(listOf(entry("late", 10L)), entry("early", 5L))
        assertEquals(listOf("late", "early"), log.map { it.id })
    }

    @Test fun equalTimesAreOrderedByIdDescending() {
        val log = ErrorLog.add(listOf(entry("a", 7L)), entry("b", 7L))
        assertEquals(listOf("b", "a"), log.map { it.id })
        val reversed = ErrorLog.add(listOf(entry("b", 7L)), entry("a", 7L))
        assertEquals(listOf("b", "a"), reversed.map { it.id })
    }

    @Test fun addingAnExistingIdReplacesIt() {
        val log = ErrorLog.add(listOf(entry("a", 1L, "old"), entry("b", 2L)), entry("a", 5L, "new"))
        assertEquals(listOf("a", "b"), log.map { it.id })
        assertEquals("new", log.first().message)
    }

    @Test fun blankIdIsNotAdded() {
        val existing = listOf(entry("a", 1L))
        assertEquals(existing, ErrorLog.add(existing, entry("   ", 9L)))
    }

    @Test fun fullLogDropsTheOldestEntry() {
        val full = (0 until ErrorLog.MAX_ENTRIES).map { entry("e$it", it.toLong()) }
        val log = ErrorLog.add(full, entry("new", 1_000L))
        assertEquals(ErrorLog.MAX_ENTRIES, log.size)
        assertEquals("new", log.first().id)
        assertEquals("e1", log.last().id)
        assertTrue(log.none { it.id == "e0" })
    }

    @Test fun entryOlderThanAFullLogIsDropped() {
        val full = (0 until ErrorLog.MAX_ENTRIES).map { entry("e$it", it.toLong()) }
        val log = ErrorLog.add(full, entry("older", -1L))
        assertEquals(ErrorLog.MAX_ENTRIES, log.size)
        assertTrue(log.none { it.id == "older" })
        assertEquals("e199", log.first().id)
    }

    @Test fun builtEntrySurvivesAnEncodeDecodeRoundTrip() {
        val error = ProviderError(ProviderErrorCategory.MODEL_NOT_FOUND, httpStatus = 404, userMessage = "No such model ✨")
        val logged = ErrorLog.entryFor("rt", error, 99L, service = null, baseUrl = "http://localhost:8080", modelId = "llama")
        assertEquals(listOf(logged), ErrorLog.decode(ErrorLog.encode(listOf(logged))))
        assertNull(logged.service)
        assertEquals("localhost:8080", logged.serverHost)
    }
}
