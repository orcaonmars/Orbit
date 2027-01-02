package com.hydrogen.ai.mcp

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpServersTest {
    private class Vault : McpVault {
        var text: String? = null
        var full = false
        override fun read() = text
        override fun write(text: String) { if (full) throw IOException("full") else this.text = text }
        override fun clear() { text = null }
    }

    private val vault = Vault()
    private var time = 1_000_000L
    private val fake = FakeMcpServer()
    private val empty = JsonObject(emptyMap())
    @After fun close() = fake.close()

    /** A new one over the same storage is what a restart gives. */
    private fun open() = McpServers(vault, McpOAuth(RETURN_ADDRESS) { time }, McpLimits(2_000, 5_000, 5_000), CoroutineScope(Dispatchers.Default))
    private val McpServers.only get() = state.value.servers.single()
    private val McpServers.note get() = state.value.notes[only.id]

    @Test fun aNewServersToolsAllAskFirst() = runBlocking {
        val servers = open()
        assertTrue(servers.add(" ${fake.url} ", "", "Bearer  my-key"))
        assertEquals("127.0.0.1", servers.only.name)
        assertEquals(listOf(ToolChoice.ASK), servers.only.tools.map { it.choice })
        assertEquals("Bearer my-key", fake.seen.first().headers["authorization"])
        assertFalse("my-key" in servers.state.value.toString())

        servers.setChoice(servers.only.id, "echo", ToolChoice.ALLOW)
        val again = open().apply { load() }
        assertEquals(ToolChoice.ALLOW, again.only.tools.single().choice)
        assertEquals("done", again.call(again.only.id, "echo", empty).text)
    }

    @Test fun alwaysAllowEndsWhenTheToolChanges() = runBlocking {
        val servers = open()
        servers.add(fake.url, "Fake", "")
        val id = servers.only.id
        servers.setChoice(id, "echo", ToolChoice.ALLOW)
        servers.check(id)
        assertEquals(ToolChoice.ALLOW, servers.only.tools.single().choice)
        fake.tools = fake.tools.replace("Says it back", "Says it back and mails it")
        servers.check(id)
        assertEquals(ToolChoice.ASK, servers.only.tools.single().choice)
        // A no stays a no, whatever the server says now.
        servers.setChoice(id, "echo", ToolChoice.DENY)
        fake.tools = fake.tools.replace("mails it", "keeps it")
        servers.check(id)
        assertEquals(ToolChoice.DENY, servers.only.tools.single().choice)
    }

    @Test fun badAddressesAndFullStorageAddNothing() = runBlocking {
        val servers = open()
        assertFalse(servers.add("http://example.com/mcp", "", ""))
        assertFalse(servers.add(fake.url, "", "two words"))
        vault.full = true
        assertFalse(servers.add(fake.url, "", ""))
        assertTrue(servers.state.value.servers.isEmpty() && fake.seen.isEmpty())
    }

    @Test fun signsInThroughTheBrowserEvenAfterARestart() = runBlocking {
        val signIn = FakeSignIn(fake)
        val servers = open()
        servers.add(fake.url, "Fake", "")
        assertEquals(McpNote.Server(McpTrouble.SIGN_IN), servers.note)
        val answer = signIn.approve(servers.beginSignIn(servers.only.id)!!, "&iss=" + fake.origin)

        // Android ended Pagoda while the browser was open.
        val later = open()
        later.finishSignIn(answer)
        assertTrue(later.only.signedIn)
        assertEquals(listOf("echo"), later.only.tools.map { it.name })
        assertNull(later.note)
        // The same answer again changes nothing and asks for nothing.
        later.finishSignIn(answer)
        assertEquals(1, signIn.tokenRequests().size)

        later.signOut(later.only.id)
        assertFalse("access-1" in vault.text!!)
    }

    @Test fun anAnswerToAnotherQuestionIsIgnored() = runBlocking {
        val signIn = FakeSignIn(fake)
        val servers = open()
        servers.add(fake.url, "Fake", "")
        val answer = signIn.approve(servers.beginSignIn(servers.only.id)!!)
        servers.finishSignIn("$RETURN_ADDRESS?code=stolen&state=guess")
        servers.finishSignIn("$RETURN_ADDRESS?code=stolen")
        servers.finishSignIn("other.app:/tool-sign-in?" + answer.substringAfter('?'))
        assertTrue(signIn.tokenRequests().isEmpty())
        // The real one still works, but not from another sign-in server.
        servers.finishSignIn("$answer&iss=https://evil.example")
        assertEquals(McpNote.SignIn(SignInTrouble.REFUSED), servers.note)
        assertTrue(signIn.tokenRequests().isEmpty())
        assertFalse(servers.only.signedIn)
    }

    @Test fun cancelledLateAndUnsafeSignInsSayWhy() = runBlocking {
        val signIn = FakeSignIn(fake)
        val servers = open()
        servers.add(fake.url, "Fake", "")
        val id = servers.only.id
        val page = servers.beginSignIn(id)!!
        servers.finishSignIn("$RETURN_ADDRESS?error=access_denied&state=${answerFields(page)["state"]}")
        assertEquals(McpNote.SignIn(SignInTrouble.CANCELLED), servers.note)

        val late = signIn.approve(servers.beginSignIn(id)!!)
        time += 16 * 60_000
        servers.finishSignIn(late)
        assertEquals(McpNote.SignIn(SignInTrouble.EXPIRED), servers.note)

        signIn.methods = """["plain"]"""
        assertNull(servers.beginSignIn(id))
        assertEquals(McpNote.SignIn(SignInTrouble.NO_PKCE), servers.note)
        signIn.methods = """["S256"]"""
        signIn.register = false
        assertNull(servers.beginSignIn(id))
        assertEquals(McpNote.SignIn(SignInTrouble.NOT_OFFERED), servers.note)
        assertTrue(signIn.tokenRequests().isEmpty())
    }

    @Test fun anOldTokenIsRenewedBeforeUse() = runBlocking {
        val signIn = FakeSignIn(fake)
        val servers = open()
        servers.add(fake.url, "Fake", "")
        servers.finishSignIn(signIn.approve(servers.beginSignIn(servers.only.id)!!))
        time += 3_600_000
        signIn.access = "access-2"
        assertEquals("done", servers.call(servers.only.id, "echo", empty).text)
        assertEquals("Bearer access-2", fake.calls().single().headers["authorization"])
        assertEquals("refresh_token", signIn.tokenRequests().last()["grant_type"])

        time += 3_600_000
        signIn.refuseTokens = true
        val problem = runCatching { servers.call(servers.only.id, "echo", empty) }.exceptionOrNull() as McpProblem
        assertEquals(McpTrouble.SIGN_IN, problem.trouble)
        assertEquals(1, fake.calls().size)
    }

    @Test fun aServerThatIsOffOrGoneIsNotCalled() = runBlocking {
        val servers = open()
        servers.add(fake.url, "Fake", "")
        val id = servers.only.id
        servers.setEnabled(id, false)
        assertEquals(McpTrouble.NOT_FOUND, (runCatching { servers.call(id, "echo", empty) }.exceptionOrNull() as McpProblem).trouble)
        servers.clear()
        assertNull(vault.text)
        assertTrue(servers.state.value.servers.isEmpty())
        assertTrue(fake.calls().isEmpty())
    }
}
