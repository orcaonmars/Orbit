package com.hydrogen.ai.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

internal const val REVIEW_ROOTS = """[{"id":"f1","name":"Observatory","browse":true},{"id":"f2","name":"Projects","fleet":true}]"""
internal const val REVIEW_TICKET = "e99f625f-57ae-4437-adf2-0e6681d50a80"
internal const val REVIEW_FOLDER = "bdc1138d-ef10-4b3e-85bf-332916f5ba15"
internal const val REVIEW_FILE = "52881699-26a7-4119-b95d-9939a77c5829"
internal const val REVIEW_RECEIPT = """{"ticket":"$REVIEW_TICKET","expiresInMs":60000}"""
internal const val REVIEW_LIST = """{"state":"listed","limited":false,"entries":[{"ref":"$REVIEW_FOLDER","name":"Notes","kind":"folder"},{"ref":"$REVIEW_FILE","name":"Read me.txt","kind":"file"}]}"""
internal const val REVIEW_TEXT = """{"state":"preview","name":"Read me.txt","text":"Friday\n10:00"}"""

class DeskFileReadsTest {
    private class Done : Exception()

    @Test fun onlyExplicitCapabilitiesAndUnambiguousFolderNamesCanOfferReads() {
        fun info(value: String) = Json.parseToJsonElement(
            """{"protocol":1,"device":{"id":"d1"},"desk":{"name":"PC","version":"1"},"folders":$REVIEW_ROOTS$value}"""
        ).jsonObject.info("d1")
        for (value in listOf("", ""","fileReview":"true"""", ""","fileReview":1""", ""","fileReview":false""")) {
            assertFalse(info(value).fileReview)
        }
        val current = info(""","fileReview":true""")
        assertTrue(current.fileReview)
        assertTrue(current.folders.first().browse)
        assertFalse(current.folders.first().fleet)
        assertFalse(current.folders.last().browse)
        assertTrue(current.folders.last().fleet)
        val rows = Json.parseToJsonElement("""[
            {"id":"a","name":"Docs","browse":true},{"id":"b","name":"docs"},
            {"id":"c","name":"Other","browse":"true"},{"id":"d","name":" Changed ","browse":true},
            {"id":"f","name":"Missing"},{"id":"g","name":"Sub/dir","browse":true}
        ]""").folders()
        assertTrue(rows.none { it.browse })
    }

    @Test fun authenticatedReadUsesSeparateApprovalsAndOnlyCurrentOpaqueReferences() = runBlocking {
        withTimeout(12_000) {
            DeskTestPeer().use { peer ->
                val host = async(Dispatchers.IO) {
                    peer.accept(fileReview = true) {
                        read("folders.list")
                        reply(REVIEW_ROOTS)
                        read("folders.list")
                        reply(REVIEW_ROOTS)
                        val root = read("files.list")
                        assertEquals(setOf("id", "type", "folder", "folderName"), root.keys)
                        assertEquals("f1", root.string("folder"))
                        assertEquals("Observatory", root.string("folderName"))
                        reply(REVIEW_RECEIPT)
                        repeat(2) { index ->
                            val status = read("files.poll")
                            assertEquals(setOf("id", "type", "ticket"), status.keys)
                            assertEquals(REVIEW_TICKET, status.string("ticket"))
                            reply(if (index == 0) """{"state":"pending"}""" else REVIEW_LIST)
                        }
                        read("folders.list")
                        reply(REVIEW_ROOTS)
                        val preview = read("files.preview")
                        assertEquals(setOf("id", "type", "folder", "folderName", "file"), preview.keys)
                        assertEquals(REVIEW_FILE, preview.string("file"))
                        reply(REVIEW_RECEIPT)
                        read("files.poll")
                        reply(REVIEW_TEXT)
                        read("folders.list")
                        reply(REVIEW_ROOTS)
                        val sub = read("files.list")
                        assertEquals(setOf("id", "type", "folder", "folderName", "directory"), sub.keys)
                        assertEquals(REVIEW_FOLDER, sub.string("directory"))
                        reply(REVIEW_RECEIPT)
                        assertEquals(REVIEW_TICKET, read("files.cancel").string("ticket"))
                        reply()
                        read("folders.list")
                        reply(REVIEW_ROOTS.replace("Observatory", "Renamed"))
                        expectClose()
                    }
                }
                DeskIdentity.create().use { identity ->
                    val client = DeskClient()
                    try {
                        client.run(peer.target, identity, peer.offer, {}) {
                            val files = checkNotNull(client.fileReads)
                            val root = files.roots().choices.single()
                            val ticket = files.ask(root) { true }
                            assertSame(ticket, files.check(ticket))
                            val list = files.check(ticket) as DeskFilePage.Options
                            val preview = files.check(files.ask(list.choices.last()) { true }) as DeskFilePage.Preview
                            assertEquals("Friday\n10:00", preview.text)
                            files.cancel(files.ask(list.choices.first()) { true })
                            assertTrue(runCatching { files.ask(root) { true } }.exceptionOrNull() is DeskRefusal)
                            throw Done()
                        }
                    } catch (_: Done) { }
                    assertNull(client.fileReads)
                }
                host.await()
            }
        }
    }

    @Test fun noPendingStateForChangedPairingsOrUnrecognizedReceipts() = runBlocking {
        val calls = mutableListOf<String>()
        var reply = REVIEW_RECEIPT
        val files = DeskFileReads { type, _ ->
            calls += type
            Json.parseToJsonElement(if (type == "folders.list") REVIEW_ROOTS else reply)
        }
        val choice = files.roots().choices.single()
        assertTrue(runCatching { files.ask(choice) { false } }.exceptionOrNull() is DeskRefusal)
        assertEquals(listOf("folders.list", "folders.list"), calls)
        for (invalid in listOf(REVIEW_RECEIPT.replace("60000", "180000"),
            REVIEW_RECEIPT.replace(REVIEW_TICKET, "other"), REVIEW_RECEIPT.replace("ticket", "text"))) {
            reply = invalid
            assertTrue(runCatching { files.ask(choice) { true } }.exceptionOrNull() is DeskRefusal)
        }
    }

    @Test fun rejectsMismatchedOrAmbiguousResultsAndKeepsTextBounded() {
        val root = DeskFileChoice(DeskFolder("f1", "Observatory", browse = true))
        val list = DeskFilePage.Waiting(root, REVIEW_TICKET)
        val selected = DeskFilePage.Waiting(DeskFileChoice(root.root, "Read me.txt", REVIEW_FILE, false), REVIEW_TICKET)
        for (invalid in listOf(REVIEW_TEXT, REVIEW_LIST.replace("Notes", "read me.txt"),
            REVIEW_LIST.replace(REVIEW_FILE, REVIEW_FOLDER), REVIEW_LIST.replace("Notes", "a/b"),
            REVIEW_LIST.replace("Notes", "x".repeat(129)), REVIEW_LIST.replace(REVIEW_FILE, "missing"),
            REVIEW_LIST.replace("folder", "other"), REVIEW_LIST.replace("false", "1"),
            """{"state":"pending","text":"extra"}""", """{"state":"other"}""")) {
            assertThrows(DeskRefusal::class.java) { list.readReply(Json.parseToJsonElement(invalid)) }
        }
        val entries = (0..50).joinToString(",") { i ->
            val id = REVIEW_FILE.dropLast(2) + i.toString(16).padStart(2, '0')
            """{"ref":"$id","kind":"file","name":"Note $i"}"""
        }
        val many = """{"state":"listed","entries":[$entries],"limited":true}"""
        assertThrows(DeskRefusal::class.java) { list.readReply(Json.parseToJsonElement(many)) }
        val exact = """{"state":"preview","name":"Read me.txt","text":"VALUE"}"""
        fun text(value: String) = selected.readReply(Json.parseToJsonElement(exact.replace("VALUE", value)))
        val max = "é".repeat(8192)
        assertEquals(max, (text(max) as DeskFilePage.Preview).text)
        assertThrows(DeskRefusal::class.java) { text(max + "x") }
        assertThrows(DeskRefusal::class.java) { text("\\u0000") }
        assertThrows(DeskRefusal::class.java) { selected.readReply(Json.parseToJsonElement(REVIEW_LIST)) }
        assertThrows(DeskRefusal::class.java) {
            selected.readReply(Json.parseToJsonElement(REVIEW_TEXT.replace("Read me.txt", "Changed.txt")))
        }
    }
}
