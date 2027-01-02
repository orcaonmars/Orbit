package com.hydrogen.ai.desktop

import com.southernstorm.noise.protocol.HandshakeState
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Test-only loopback responder. No files, processes, remote services or actual desktop commands. */
internal class DeskTestPeer : AutoCloseable {
    private val server = ServerSocket(0, 1, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
    private val pc = DeskIdentity.create()
    private val id = ByteArray(12).also(java.security.SecureRandom()::nextBytes).base64Url()
    private val code = ByteArray(16).also(java.security.SecureRandom()::nextBytes).base64Url()
    private val expires = System.currentTimeMillis() + 300_000
    val input = "orbit-desk:1:" +
        """{"v":1,"n":"Studio PC","k":"${pc.publicKey.base64Url()}","i":"$id","c":"$code","h":["127.0.0.1"],"p":${server.localPort},"x":$expires}"""
            .encodeToByteArray().base64Url()
    val offer = DeskOffer.read(input)
    val target = offer.target(offer.addresses.first())
    private var pairedId: String? = null

    fun accept(
        pairing: Boolean = true,
        refusal: String? = null,
        wrongId: Boolean = false,
        wrongHelloId: Boolean = false,
        fleetReadPage: Boolean = false,
        fileReview: Boolean = false,
        fleetLead: Boolean = false,
        leadPicks: Boolean = false,
        /** A PC that takes guidance, tries again and redoes files the owner's branch changed. */
        leadSteer: Boolean = false,
        leadStart: Boolean = false,
        leadPicture: Boolean = false,
        fleetDecide: Boolean = false,
        chatSync: Boolean = false,
        pcModels: Boolean = false,
        settingsApprovals: Boolean = false,
        pullRequests: Boolean = false,
        /** Close before replying, as a PC that no longer knows this phone does. */
        hangUp: Boolean = false,
        /** Send the first part of the reply, then drop the connection, as a lost network does. */
        cutReply: Boolean = false,
        /** Optional unknown availability field for authenticated hello compatibility tests. */
        fixtureLeadTimelineAvailability: JsonElement? = null,
        programReview: Boolean = false,
        scenario: DeskEndpoint.() -> Unit = {}
    ) {
        server.soTimeout = 20_000
        server.accept().use { socket ->
            socket.tcpNoDelay = true
            socket.soTimeout = 20_000
            val frames = DeskFrames(socket.getInputStream(), socket.getOutputStream())
            val state = HandshakeState("Noise_IK_25519_AESGCM_SHA256", HandshakeState.RESPONDER)
            try {
                val prologue = "orbit-desk/1".encodeToByteArray()
                state.setPrologue(prologue, 0, prologue.size)
                state.localKeyPair.setPrivateKey(pc.privateKey, 0)
                state.start()
                val frame = frames.read()
                val body = ByteArray(frame.size)
                val count = state.readMessage(frame, 0, frame.size, body, 0)
                val payload = parseDeskJson(body.copyOf(count))
                check(payload.number("v") == 1L && payload.string("device") == "Pagoda Android")
                check(!payload.toString().contains(code))
                if (hangUp) return
                val phone = ByteArray(32).also { state.remotePublicKey.getPublicKey(it, 0) }
                val phoneId = MessageDigest.getInstance("SHA-256").digest(phone).copyOf(12).base64Url()
                if (pairing) {
                    val pair = payload.getValue("pair").jsonObject
                    val mac = Mac.getInstance("HmacSHA256")
                    mac.init(SecretKeySpec(code.encodeToByteArray(), "HmacSHA256"))
                    val expected = mac.doFinal("orbit-desk-pair-1\u0000$id\u0000".encodeToByteArray() + phone + pc.publicKey)
                    check(pair.string("id") == id && MessageDigest.isEqual(expected, pair.string("proof").readKey(32)))
                } else {
                    check("pair" !in payload && (refusal != null || pairedId == phoneId))
                }
                val response = buildJsonObject {
                    put("v", 1)
                    if (refusal != null) put("error", refusal) else {
                        put("name", "Studio PC")
                        put("device", if (wrongId) "unexpected" else phoneId)
                    }
                }.toString().encodeToByteArray()
                val answer = ByteArray(2048)
                val answered = state.writeMessage(answer, 0, response, 0, response.size)
                if (cutReply) {
                    socket.getOutputStream().apply { write(byteArrayOf((answered shr 8).toByte(), answered.toByte())); write(answer, 0, answered / 2); flush() }
                    return
                }
                frames.write(answer, answered)
                if (refusal != null || wrongId) return
                DeskWire(frames, state.split()).use { wire ->
                    val endpoint = DeskEndpoint(wire, socket)
                    val hello = endpoint.read("hello")
                    check(hello.number("protocol") == 1L && hello.number("id") == 1L)
                    val advertised = if (wrongHelloId) "unexpected" else phoneId
                    val page = if (fleetReadPage) ""","fleetReadPage":true""" else ""
                    val files = if (fileReview) ""","fileReview":true""" else ""
                    val lead = if (fleetLead) ""","fleetLead":true,"fleetLeadPicks":$leadPicks,"fleetLeadSteer":$leadSteer,"fleetLeadUpdate":$leadSteer""" else ""
                    val start = if (leadStart) ""","fleetLeadStart":true,"fleetLeadPicture":$leadPicture""" else ""
                    val decide = if (fleetDecide) ""","fleetDecide":true""" else ""
                    val chats = (if (chatSync) ""","chatSync":true""" else "") + (if (settingsApprovals) ""","settingsApprovals":true""" else "") + (if (pcModels) ""","pcModels":true""" else "") + if (pullRequests) ""","pullRequests":true""" else ""
                    val folders = if (fileReview) """[{"id":"f1","name":"Observatory","browse":true}]""" else TEST_FOLDERS
                    val programs = if (programReview) ""","fleetLeadProgramReview":true""" else ""
                    val result = """{"protocol":1$programs$page$files$lead$start$decide$chats,"desk":{"name":"Studio PC","version":"0.2.3"},"device":{"id":"$advertised","name":"Pagoda Android"},"folders":$folders}"""
                    if (fixtureLeadTimelineAvailability == null) endpoint.reply(result)
                    else endpoint.reply(JsonObject(Json.parseToJsonElement(result).jsonObject +
                        ("fleetLeadTimeline" to fixtureLeadTimelineAvailability)))
                    if (!wrongHelloId) {
                        pairedId = phoneId
                        scenario(endpoint)
                    }
                }
            } finally {
                state.destroy()
            }
        }
    }

    override fun close() {
        server.close()
        pc.close()
        offer.destroy()
    }
}

internal const val TEST_FOLDERS = """[{"id":"f1","name":"Observatory"}]"""
internal const val TEST_SUMMARY = """"id":"t1","title":"Add a viewing guide","folder":"Observatory","mode":"plan","state":"idle","updated":1,"pending":0"""
internal const val TEST_STEP = """{"id":"s1","kind":"edit_file","status":"pending","title":"guide.md","diff":"--- a/guide.md\n+++ b/guide.md\n@@ -1 +1 @@\n-Visit anytime\n+Visit on Friday evening\n"}"""
internal const val TEST_TASK = """{"task":{$TEST_SUMMARY,"planReady":true,"messages":[{"id":"m1","role":"assistant","text":"1. Review the schedule.\n2. Edit the guide.","status":"done"}],"steps":[]},"seq":5}"""

internal class DeskEndpoint(private val wire: DeskWire, private val socket: Socket) {
    private var lastId = 0L
    var answerHeartbeats = false
    var idleFleet: String? = null

    fun read(type: String): JsonObject {
        while (true) {
            val data = wire.receive()
            check(data.number("id") > lastId)
            lastId = data.number("id")
            // UI walkthroughs can span multiple heartbeat intervals on a slow emulator.
            if (answerHeartbeats && data.string("type") == "ping" && type != "ping") {
                reply()
                continue
            }
            if (idleFleet != null && type != "fleet.list" && data.string("type") == "fleet.list") {
                check(data.keys == setOf("type", "id"))
                reply(checkNotNull(idleFleet))
                continue
            }
            check(data.string("type") == type)
            return data
        }
    }
    fun reply(result: String = "{}", re: Long = lastId) = reply(Json.parseToJsonElement(result), re)
    fun reply(result: JsonElement, re: Long = lastId) {
        wire.send(buildJsonObject {
            put("type", "reply")
            put("re", re)
            put("ok", true)
            put("result", result)
        })
    }
    fun deny(code: String = "denied", message: String = "Synthetic untrusted error") {
        wire.send(buildJsonObject {
            put("type", "reply")
            put("re", lastId)
            put("ok", false)
            putJsonObject("error") {
                put("code", code)
                put("message", message)
            }
        })
    }
    fun send(event: String) = wire.send(Json.parseToJsonElement(event).jsonObject)
    fun expectClose() = check(socket.getInputStream().read() == -1)
}
