package com.hydrogen.ai.mcp

import com.sun.net.httpserver.HttpExchange
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

const val RETURN_ADDRESS = "io.github.orcaonmars.orbit:/tool-sign-in"

/** Adds the sign-in pages to a [FakeMcpServer]. Call [approve] with the opened page to get the browser's answer. */
class FakeSignIn(private val server: FakeMcpServer) {
    var access = "access-1"
    var lasts = 3600
    var methods = """["S256"]"""
    var issuer = server.origin
    var register = true
    var refuseTokens = false
    private var challenge = ""

    init {
        server.token = access
        server.answer = { exchange, request -> answer(exchange, request) }
    }

    fun tokenRequests() = server.seen.filter { it.path == "/token" }.map { answerFields("?" + it.body) }

    private fun answer(exchange: HttpExchange, request: FakeMcpServer.Seen): Boolean {
        val body = when (request.path) {
            "/.well-known/oauth-protected-resource/mcp" ->
                """{"resource":"${server.url}","authorization_servers":["${server.origin}"],"scopes_supported":["read","write"]}"""
            "/.well-known/oauth-authorization-server" -> """{"issuer":"$issuer","authorization_endpoint":"${server.origin}/authorize",
                "token_endpoint":"${server.origin}/token",${if (register) """"registration_endpoint":"${server.origin}/register",""" else ""}
                "code_challenge_methods_supported":$methods}"""
            "/register" -> {
                check(Json.parseToJsonElement(request.body).jsonObject["redirect_uris"].toString() == """["$RETURN_ADDRESS"]""")
                """{"client_id":"client-1"}"""
            }
            "/token" -> {
                val fields = answerFields("?" + request.body)
                val good = if (fields["grant_type"] == "refresh_token") fields["refresh_token"] == "refresh-1"
                else fields["code"] == "code-1" && fields["redirect_uri"] == RETURN_ADDRESS && sha256(fields["code_verifier"].orEmpty()) == challenge
                if (refuseTokens || !good || fields["resource"] != server.url || fields["client_id"] != "client-1") {
                    server.reply(exchange, 400, """{"error":"invalid_grant"}""")
                    return true
                }
                server.token = access
                """{"access_token":"$access","token_type":"Bearer","expires_in":$lasts,"refresh_token":"refresh-1"}"""
            }
            else -> return false
        }
        server.reply(exchange, 200, body)
        return true
    }

    fun approve(page: String, more: String = ""): String {
        val fields = answerFields(page)
        challenge = fields.getValue("code_challenge")
        check(fields["code_challenge_method"] == "S256" && fields["scope"] == "read write" && fields["resource"] == server.url)
        return "$RETURN_ADDRESS?code=code-1&state=${fields["state"]}$more"
    }
}
