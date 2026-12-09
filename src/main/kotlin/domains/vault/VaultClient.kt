package kr.co.domains.vault

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kr.co.http.CallContext
import kr.co.http.HttpTrace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class VaultClient(
    private val settings: VaultSettings,
    initial: ClientTls,
) : VaultTransport, AutoCloseable {
    private val gate = Mutex()
    private var http: HttpClient = open(initial)
    private val writeJson = Json { encodeDefaults = false; ignoreUnknownKeys = true }

    override suspend fun login(call: CallContext, address: String): VaultToken {
        val uri = settings.loginUri(address)
        val response = roundTrip(call, "POST", uri) { current ->
            val request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(3))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(settings.loginBody()))
                .build()
            send(current, request)
        }
        if (response.statusCode() != 200) {
            throw VaultLoginException.rejected("Vault 로그인이 거부되었습니다", response.statusCode(), response.body())
        }
        return VaultToken.parse(response.body())
    }

    override suspend fun issue(
        call: CallContext,
        token: VaultToken,
        commonName: String,
        address: String,
    ): IssuedCertificate {
        val uri = settings.issueUri(address)
        val response = roundTrip(call, "POST", uri) { current ->
            val request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(3))
                .header("Content-Type", "application/json")
                .header("X-Vault-Token", token.value())
                .POST(HttpRequest.BodyPublishers.ofString(settings.issueBody(commonName)))
                .build()
            send(current, request)
        }
        if (response.statusCode() != 200) {
            throw VaultLoginException.rejected("Secret Zero 재발급이 거부되었습니다", response.statusCode(), response.body())
        }
        return IssuedCertificate.parse(response.body())
    }

    override suspend fun read(
        call: CallContext,
        token: VaultToken,
        kvPath: String,
        address: String,
    ): JsonObject {
        val uri = settings.kvUri(address, kvPath)
        val response = roundTrip(call, "GET", uri) { current ->
            val request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(3))
                .header("X-Vault-Token", token.value())
                .GET()
                .build()
            send(current, request)
        }
        if (response.statusCode() != 200) {
            throw VaultLoginException.rejected("KV 조회가 거부되었습니다", response.statusCode(), response.body())
        }
        return KvData.parse(response.body())
    }

    override suspend fun list(call: CallContext, token: VaultToken, address: String): List<String> {
        val uri = settings.kvListUri(address)
        val response = roundTrip(call, "LIST", uri) { current ->
            val request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(3))
                .header("X-Vault-Token", token.value())
                .method("LIST", HttpRequest.BodyPublishers.noBody())
                .build()
            send(current, request)
        }
        if (response.statusCode() == 404) return emptyList()
        if (response.statusCode() != 200) {
            throw VaultLoginException.rejected("KV 목록 조회가 거부되었습니다", response.statusCode(), response.body())
        }
        return KvData.parseList(response.body())
    }

    override suspend fun create(
        call: CallContext,
        token: VaultToken,
        kvPath: String,
        data: JsonObject,
        address: String,
    ) {
        val uri = settings.kvUri(address, kvPath)
        val body = kvWriteBody(data, cas = 0)
        val response = roundTrip(call, "POST", uri) { current ->
            val request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(3))
                .header("Content-Type", "application/json")
                .header("X-Vault-Token", token.value())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()
            send(current, request)
        }
        if (response.statusCode() != 200 && response.statusCode() != 204) {
            throw VaultLoginException.rejected("KV 생성이 거부되었습니다", response.statusCode(), response.body())
        }
    }

    override suspend fun update(
        call: CallContext,
        token: VaultToken,
        kvPath: String,
        data: JsonObject,
        address: String,
    ) {
        val uri = settings.kvUri(address, kvPath)
        val body = kvWriteBody(data)
        val response = roundTrip(call, "POST", uri) { current ->
            val request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(3))
                .header("Content-Type", "application/json")
                .header("X-Vault-Token", token.value())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()
            send(current, request)
        }
        if (response.statusCode() != 200 && response.statusCode() != 204) {
            throw VaultLoginException.rejected("KV 갱신이 거부되었습니다", response.statusCode(), response.body())
        }
    }

    override suspend fun delete(call: CallContext, token: VaultToken, kvPath: String, address: String) {
        val uri = settings.kvUri(address, kvPath)
        val response = roundTrip(call, "DELETE", uri) { current ->
            val request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(3))
                .header("X-Vault-Token", token.value())
                .DELETE()
                .build()
            send(current, request)
        }
        if (response.statusCode() != 200 && response.statusCode() != 204 && response.statusCode() != 404) {
            throw VaultLoginException.rejected("KV 삭제가 거부되었습니다", response.statusCode(), response.body())
        }
    }

    override suspend fun sign(
        call: CallContext,
        token: VaultToken,
        publicKey: String,
        principal: String,
        mount: String,
        role: String,
        address: String,
    ): String {
        val uri = settings.signUri(address, mount, role)
        val body = settings.signBody(publicKey, principal)
        val response = roundTrip(call, "POST", uri) { current ->
            val request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(3))
                .header("Content-Type", "application/json")
                .header("X-Vault-Token", token.value())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()
            send(current, request)
        }
        if (response.statusCode() != 200) {
            throw VaultLoginException.rejected("SSH 서명이 거부되었습니다", response.statusCode(), response.body())
        }
        return SshCertificate.parse(response.body())
    }

    override suspend fun health(call: CallContext, address: String): Int {
        val uri = settings.healthUri(address)
        val response = roundTrip(call, "GET", uri) { current ->
            val request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(2))
                .GET()
                .build()
            send(current, request)
        }
        return response.statusCode()
    }

    suspend fun reload() {
        val next = withContext(Dispatchers.IO) {
            ClientTls.load(settings.caPath, settings.certPath, settings.keyPath)
        }
        val previous = gate.withLock {
            val old = http
            http = open(next)
            old
        }
        previous.close()
    }

    override fun close() {
        http.close()
    }

    private fun kvWriteBody(data: JsonObject, cas: Int? = null): String =
        writeJson.encodeToString(KvWriteBody.serializer(), KvWriteBody(data, cas?.let { KvWriteOptions(it) }))

    private suspend fun roundTrip(
        call: CallContext,
        method: String,
        uri: URI,
        block: (HttpClient) -> HttpResponse<String>,
    ): HttpResponse<String> {
        call.announceVault()
        val started = System.nanoTime()
        val response = try {
            send(block)
        } catch (e: VaultLoginException) {
            HttpTrace.info(
                HttpTrace.VAULT_LOGGER,
                call,
                HttpTrace.vaultLine(method, uri.path, serverOf(uri), null, elapsedMs(started)),
            )
            throw e
        }
        HttpTrace.info(
            HttpTrace.VAULT_LOGGER,
            call,
            HttpTrace.vaultLine(method, uri.path, serverOf(uri), response.statusCode(), elapsedMs(started)),
        )
        return response
    }

    private fun elapsedMs(started: Long): Long = (System.nanoTime() - started) / 1_000_000

    private fun serverOf(uri: URI): String {
        val host = uri.host ?: return "-"
        return if (uri.port == -1) host else "$host:${uri.port}"
    }

    private suspend fun <T> send(block: (HttpClient) -> T): T = gate.withLock {
        val current = http
        withContext(Dispatchers.IO) { block(current) }
    }

    private fun open(tls: ClientTls): HttpClient = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(Duration.ofSeconds(3))
        .sslContext(tls.context)
        .sslParameters(ClientTls.parameters())
        .build()

    private fun send(current: HttpClient, request: HttpRequest): HttpResponse<String> = try {
        current.send(request, HttpResponse.BodyHandlers.ofString())
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw VaultLoginException("Vault에 연결하지 못했습니다", e)
    } catch (e: VaultLoginException) {
        throw e
    } catch (e: Exception) {
        throw VaultLoginException("Vault에 연결하지 못했습니다", e)
    }
}

@Serializable
private data class KvWriteBody(
    val data: JsonObject,
    val options: KvWriteOptions? = null,
)

@Serializable
private data class KvWriteOptions(
    val cas: Int,
)
