package com.hydrogen.ai.mcp

import com.hydrogen.ai.network.RequestSteps
import com.hydrogen.ai.network.postOnce
import com.hydrogen.ai.network.withCancellableConnection
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add

/** Where a server's sign-in happens, as its own metadata describes it. */
@Serializable
internal data class SignInPlaces(
    val issuer: String,
    val authorize: String,
    val token: String,
    val register: String? = null,
    val scopes: List<String> = emptyList()
)

/** A finished sign-in. It belongs to one server address and is never sent to another. */
@Serializable
internal data class McpSignIn(
    val places: SignInPlaces,
    val clientId: String,
    val clientSecret: String? = null,
    val access: String,
    val refresh: String? = null,
    /** Milliseconds since 1970, when the server said how long the token lasts. */
    val expiresAt: Long? = null
)

/** A sign-in waiting for the browser. It is saved, because Android may end Pagoda while the browser is open. */
@Serializable
internal data class PendingSignIn(
    val serverId: String,
    val places: SignInPlaces,
    val clientId: String,
    val clientSecret: String? = null,
    val verifier: String,
    val state: String,
    val startedAt: Long
)

enum class SignInTrouble { UNREACHABLE, NOT_OFFERED, NO_PKCE, REFUSED, CANCELLED, EXPIRED }

class SignInProblem(val trouble: SignInTrouble) : IOException(trouble.name)

/**
 * OAuth for a remote MCP server, as the MCP authorization spec describes it: find the sign-in server, register Pagoda
 * as a public client, then the authorization code flow in the browser. The browser comes back through an address any app
 * could claim, so the answer alone is worth nothing: PKCE and the state value tie it to this sign-in.
 */
internal class McpOAuth(private val redirect: String, private val now: () -> Long = System::currentTimeMillis) {

    /** The pending sign-in and the page to open in the browser. */
    suspend fun begin(serverId: String, server: String, hint: String?): Pair<PendingSignIn, String> {
        val places = findPlaces(server, hint)
        val client = post(
            places.register ?: throw SignInProblem(SignInTrouble.NOT_OFFERED), "application/json",
            buildJsonObject {
                put("client_name", "Pagoda")
                putJsonArray("redirect_uris") { add(redirect) }
                putJsonArray("grant_types") { add("authorization_code"); add("refresh_token") }
                putJsonArray("response_types") { add("code") }
                put("token_endpoint_auth_method", "none")
            }.toString()
        )
        val clientId = client.text("client_id")?.takeIf { it.isNotEmpty() && it.length <= 2048 }
            ?: throw SignInProblem(SignInTrouble.REFUSED)
        val pending = PendingSignIn(serverId, places, clientId, client.text("client_secret"), randomText(), randomText(), now())
        val page = places.authorize + (if ('?' in places.authorize) "&" else "?") + form(
            "response_type" to "code",
            "client_id" to clientId,
            "redirect_uri" to redirect,
            "code_challenge" to sha256(pending.verifier),
            "code_challenge_method" to "S256",
            "state" to pending.state,
            "resource" to resourceOf(server),
            "scope" to places.scopes.joinToString(" ").ifEmpty { null }
        )
        return pending to page
    }

    /** Whether [answer], the address the browser opened, belongs to [pending]. Nothing else about it counts otherwise. */
    fun belongs(answer: String, pending: PendingSignIn): Boolean =
        answer.substringBefore('?') == redirect && MessageDigest.isEqual(
            answerFields(answer)["state"].orEmpty().toByteArray(), pending.state.toByteArray())

    suspend fun finish(answer: String, pending: PendingSignIn, server: String): McpSignIn {
        val fields = answerFields(answer)
        if (now() - pending.startedAt !in 0..MAX_WAIT_MS) throw SignInProblem(SignInTrouble.EXPIRED)
        // The answer must come from the sign-in server that was asked, when it says where it comes from.
        fields["iss"]?.let { if (it.trimEnd('/') != pending.places.issuer.trimEnd('/')) throw SignInProblem(SignInTrouble.REFUSED) }
        fields["error"]?.let { throw SignInProblem(if (it == "access_denied") SignInTrouble.CANCELLED else SignInTrouble.REFUSED) }
        val code = fields["code"]?.takeIf { it.isNotEmpty() } ?: throw SignInProblem(SignInTrouble.REFUSED)
        return tokens(pending.places, pending.clientId, pending.clientSecret, null,
            "grant_type" to "authorization_code",
            "code" to code,
            "redirect_uri" to redirect,
            "code_verifier" to pending.verifier,
            "resource" to resourceOf(server))
    }

    fun nearlyExpired(signIn: McpSignIn): Boolean = signIn.expiresAt != null && signIn.expiresAt - REFRESH_EARLY_MS <= now()

    suspend fun refresh(signIn: McpSignIn, server: String): McpSignIn =
        tokens(signIn.places, signIn.clientId, signIn.clientSecret, signIn.refresh,
            "grant_type" to "refresh_token",
            "refresh_token" to (signIn.refresh ?: throw SignInProblem(SignInTrouble.EXPIRED)),
            "resource" to resourceOf(server))

    private suspend fun tokens(
        places: SignInPlaces, clientId: String, secret: String?, oldRefresh: String?, vararg fields: Pair<String, String?>
    ): McpSignIn {
        val reply = post(places.token, "application/x-www-form-urlencoded", form(*fields, "client_id" to clientId, "client_secret" to secret))
        val access = reply.text("access_token")?.takeIf { usableToken(it) } ?: throw SignInProblem(SignInTrouble.REFUSED)
        if (reply.text("token_type")?.equals("bearer", ignoreCase = true) == false) throw SignInProblem(SignInTrouble.REFUSED)
        val lasts = (reply["expires_in"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it > 0 && it < 1e10 }
        return McpSignIn(places, clientId, secret, access, reply.text("refresh_token")?.takeIf { it.length <= MAX_TOKEN } ?: oldRefresh,
            lasts?.let { now() + (it * 1000).toLong() })
    }

    private suspend fun findPlaces(server: String, hint: String?): SignInPlaces {
        val url = mcpAddress(server) ?: throw SignInProblem(SignInTrouble.NOT_OFFERED)
        val origin = url.originText()
        var issuer = origin
        var scopes = emptyList<String>()
        for (address in listOfNotNull(hint, wellKnown(url, "oauth-protected-resource"), "$origin/.well-known/oauth-protected-resource").distinct()) {
            val described = get(address) ?: continue
            // Metadata about some other server says nothing about this one.
            val about = described.text("resource")?.let(::mcpAddress)
            if (about != null && about.originText() != origin) continue
            issuer = (described["authorization_servers"] as? JsonArray)?.firstNotNullOfOrNull { entry ->
                (entry as? JsonPrimitive)?.contentOrNull?.takeIf { mcpAddress(it) != null }
            } ?: continue
            scopes = (described["scopes_supported"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                .filter(scopeShape::matches).take(20)
            break
        }
        val signIn = mcpAddress(issuer) ?: throw SignInProblem(SignInTrouble.NOT_OFFERED)
        val candidates = listOf(wellKnown(signIn, "oauth-authorization-server"), wellKnown(signIn, "openid-configuration"),
            issuer.trimEnd('/') + "/.well-known/openid-configuration").distinct()
        for (address in candidates) {
            val described = get(address) ?: continue
            val authorize = described.address("authorization_endpoint") ?: continue
            val token = described.address("token_endpoint") ?: continue
            val methods = described["code_challenge_methods_supported"] as? JsonArray
            if (methods != null && methods.none { (it as? JsonPrimitive)?.contentOrNull == "S256" }) throw SignInProblem(SignInTrouble.NO_PKCE)
            return SignInPlaces(described.text("issuer") ?: issuer, authorize, token, described.address("registration_endpoint"), scopes)
        }
        // Servers from the first MCP sign-in spec may describe nothing and use these addresses.
        val base = signIn.originText()
        return SignInPlaces(issuer, "$base/authorize", "$base/token", "$base/register", scopes)
    }

    private suspend fun get(address: String): JsonObject? = try {
        request(address) { connection ->
            if (connection.responseCode == HttpURLConnection.HTTP_OK) connection.json() else null
        }
    } catch (_: IOException) {
        null
    }

    private suspend fun post(address: String, type: String, body: String): JsonObject = try {
        request(address) { connection ->
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", type)
            if (connection.postOnce(body.toByteArray(), RequestSteps()) !in 200..299) throw SignInProblem(SignInTrouble.REFUSED)
            connection.json() ?: throw SignInProblem(SignInTrouble.REFUSED)
        }
    } catch (problem: SignInProblem) {
        throw problem
    } catch (_: IOException) {
        throw SignInProblem(SignInTrouble.UNREACHABLE)
    }

    private suspend fun <T> request(address: String, use: (HttpURLConnection) -> T): T = withContext(Dispatchers.IO) {
        val connection = (mcpAddress(address) ?: throw IOException("Unsafe address")).openConnection() as HttpURLConnection
        try {
            withCancellableConnection(connection) {
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("User-Agent", "Pagoda")
                use(connection)
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun HttpURLConnection.json(): JsonObject? {
        val text = Capped(inputStream, MAX_REPLY).bufferedReader().use { it.readText() }
        return runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
    }

    private companion object {
        const val TIMEOUT_MS = 15_000
        const val MAX_REPLY = 100_000L
        const val MAX_WAIT_MS = 15 * 60_000L
        const val REFRESH_EARLY_MS = 60_000L
        val scopeShape = Regex("[\\x21\\x23-\\x5b\\x5d-\\x7e]{1,200}")
    }
}

internal const val MAX_TOKEN = 16_384

/** Only characters that can stand in a header. */
internal fun usableToken(text: String): Boolean = text.length in 1..MAX_TOKEN && text.all { it in '!'..'~' }

private fun URL.originText() = "$protocol://$host" + if (port < 0 || port == defaultPort) "" else ":$port"
private fun wellKnown(url: URL, name: String) = url.originText() + "/.well-known/" + name + url.path.trimEnd('/')
private fun JsonObject.address(name: String) = text(name)?.takeIf { mcpAddress(it) != null }

/** The server's own address without what follows a question mark. It names what the token is for. */
internal fun resourceOf(server: String): String = URI(server.trim()).let { mcpAddress(server)!!.originText() + it.rawPath.orEmpty() }

private fun randomText() = encode(ByteArray(32).also(SecureRandom()::nextBytes))
internal fun sha256(text: String): String = encode(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))
private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

private fun form(vararg fields: Pair<String, String?>) = fields.filter { it.second != null }
    .joinToString("&") { (name, value) -> name + "=" + URLEncoder.encode(value, "UTF-8") }

internal fun answerFields(address: String): Map<String, String> = address.substringAfter('?', "").substringBefore('#').split('&')
    .filter { '=' in it }.associate { field ->
        field.substringBefore('=') to runCatching { URLDecoder.decode(field.substringAfter('='), "UTF-8") }.getOrDefault("")
    }
