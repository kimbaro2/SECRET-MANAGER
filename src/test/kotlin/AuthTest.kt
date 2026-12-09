package kr.co

import com.auth0.jwt.JWT
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kr.co.domains.wsm.SigningKey
import kr.co.route.configureRouting
import java.time.Instant
import java.util.Date
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kr.co.KvBoardAttribute
import kr.co.SshBoardAttribute
import kr.co.SshCatalogAttribute
import kr.co.domains.wsm.SshBoard
import kr.co.domains.wsm.SshCatalog
import kr.co.domains.wsm.SshRole
import kr.co.domains.wsm.SshSign
import kr.co.domains.wsm.KvBoard
import kr.co.domains.wsm.KvListResult
import kr.co.domains.wsm.KvOperationResult
import kr.co.domains.wsm.RegisterResult
import kr.co.http.CallContext

class AuthTest {

    @Test
    fun `등록된 Client 는 JWT 를 받고 그 클레임으로 조회된다`() = testApplication {
        application {
            configureSerialization()
            configureSecurity()
            configureRouting()
        }
        val token = issue("witcom")
        val me = client.get("/api/v1/auth/client?client_id=other") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, me.status)
        assertEquals("witcom", jsonField(me.bodyAsText(), "client_id"))
    }

    @Test
    fun `JWT 가 없으면 거부한다`() = testApplication {
        application {
            configureSerialization()
            configureSecurity()
            configureRouting()
        }
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/auth/client").status)
    }

    @Test
    fun `SSH 서명은 서빙 맵의 개인키와 인증서를 반환한다`() = testApplication {
        application {
            attributes.put(SshCatalogAttribute, SshCatalog(listOf(SshRole("ems-ssh", "ssh", listOf("ems@121.124.125.219")))))
            attributes.put(
                SshBoardAttribute,
                SshBoard { target ->
                    if (target == "ems@121.124.125.219") {
                        SshSign.Signed("-----BEGIN OPENSSH PRIVATE KEY-----\nA\n-----END OPENSSH PRIVATE KEY-----\n", "ssh-ed25519-cert-v01@openssh.com AAAA")
                    } else {
                        SshSign.Failed
                    }
                },
            )
            configureSerialization()
            configureSecurity()
            configureRouting()
        }
        val token = issue("witcom")
        val response = client.post("/api/v1/ssh-certificates") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"target":"ems@121.124.125.219"}""")
        }
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("ssh-ed25519-cert-v01@openssh.com AAAA", jsonField(response.bodyAsText(), "signed_key"))
        assertTrue(jsonField(response.bodyAsText(), "private_key").contains("BEGIN OPENSSH PRIVATE KEY"))
        val missing = client.post("/api/v1/ssh-certificates") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"target":"ems@121.124.125.219"}""")
        }
        assertEquals(HttpStatusCode.OK, missing.status)
        val rejected = client.post("/api/v1/ssh-certificates") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"target":"nobody@10.0.0.1"}""")
        }
        assertEquals(HttpStatusCode.Forbidden, rejected.status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/v1/ssh-certificates").status)
    }

    @Test
    fun `등록되지 않은 Client 는 발급되지 않는다`() = testApplication {
        application {
            configureSerialization()
            configureSecurity()
            configureRouting()
        }
        val response = client.post("/api/v1/auth/token") {
            contentType(ContentType.Application.Json)
            setBody("""{"client_id":"unknown"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `만료된 JWT 는 거부한다`() = testApplication {
        val expired = java.util.concurrent.atomic.AtomicReference<String>()
        application {
            configureSerialization()
            configureSecurity()
            configureRouting()
            expired.set(
                JWT.create()
                    .withSubject("witcom")
                    .withIssuer("wsm")
                    .withAudience("wsm")
                    .withExpiresAt(Date.from(Instant.now().minusSeconds(60)))
                    .sign(attributes[SigningKeyAttribute].algorithm())
            )
        }
        client.get("/")
        val response = client.get("/api/v1/auth/client") {
            header(HttpHeaders.Authorization, "Bearer ${expired.get()}")
        }
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `kv_path 목록은 값 없이 반환한다`() = testApplication {
        application {
            attributes.put(
                KvBoardAttribute,
                MemoryBoard(mapOf("mariadb-db" to obj(), "cmss-db" to obj())),
            )
            configureSerialization()
            configureSecurity()
            configureRouting()
        }
        val token = issue("witcom")
        val response = client.get("/api/v1/secrets/kv") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, response.status)
        val paths = Json.parseToJsonElement(response.bodyAsText()).jsonObject.getValue("kv_paths").jsonArray
        assertEquals(listOf("mariadb-db", "cmss-db"), paths.map { it.jsonPrimitive.content })
        assertTrue("pw" !in response.bodyAsText())
    }

    @Test
    fun `kv 값은 메모리에 있는 항목만 반환한다`() = testApplication {
        application {
            attributes.put(
                KvBoardAttribute,
                MemoryBoard(mapOf("mariadb-db" to obj("id" to "db-user", "pw" to "db-pass"))),
            )
            configureSerialization()
            configureSecurity()
            configureRouting()
        }
        val token = issue("witcom")
        val found = client.get("/api/v1/secrets/kv/mariadb-db") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, found.status)
        assertEquals(
            Json.parseToJsonElement("""{"kv_path":"mariadb-db","data":{"id":"db-user","pw":"db-pass"}}"""),
            Json.parseToJsonElement(found.bodyAsText()),
        )

        val missing = client.get("/api/v1/secrets/kv/cmss-db") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.NotFound, missing.status)

        val invalid = client.get("/api/v1/secrets/kv/a..b") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.BadRequest, invalid.status)
    }

    @Test
    fun `POST 로 등록한 kv_path 만 조회된다`() = testApplication {
        application {
            attributes.put(KvBoardAttribute, RegisterBoard())
            configureSerialization()
            configureSecurity()
            configureRouting()
        }
        val token = issue("witcom")
        val registered = client.post("/api/v1/secrets/kv") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"kv_path":"mariadb-db"}""")
        }
        assertEquals(HttpStatusCode.OK, registered.status)
        assertEquals("""{"kv_path":"mariadb-db"}""", registered.bodyAsText())
        assertTrue("pw" !in registered.bodyAsText())
        val listed = client.get("/api/v1/secrets/kv") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals("""{"kv_paths":["mariadb-db"]}""", listed.bodyAsText())
        val invalid = client.post("/api/v1/secrets/kv") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"kv_path":"a..b"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, invalid.status)
        val missing = client.post("/api/v1/secrets/kv") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"kv_path":"missing-db"}""")
        }
        assertEquals(HttpStatusCode.NotFound, missing.status)
        val failed = client.post("/api/v1/secrets/kv") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"kv_path":"down-db"}""")
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, failed.status)
    }

    @Test
    fun `KV CRUD 를 마치고 경로만 조회한다`() = testApplication {
        application {
            attributes.put(KvBoardAttribute, CrudBoard())
            configureSerialization()
            configureSecurity()
            configureRouting()
        }
        val token = issue("witcom")
        val created = client.post("/api/v1/secrets/kv/mariadb-db") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"A":{"A":"123","B":"456"},"id":"db-user","pw":"db-pass"}""")
        }
        assertEquals(HttpStatusCode.Created, created.status)
        assertEquals("""{"kv_path":"mariadb-db"}""", created.bodyAsText())
        assertTrue("pw" !in created.bodyAsText())
        assertTrue("db-pass" !in created.bodyAsText())
        assertTrue("123" !in created.bodyAsText())

        val listed = client.get("/api/v1/secrets/kv") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals("""{"kv_paths":["mariadb-db"]}""", listed.bodyAsText())

        val updated = client.put("/api/v1/secrets/kv/mariadb-db") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"id":"other-user","pw":"other-pass"}""")
        }
        assertEquals(HttpStatusCode.OK, updated.status)
        assertEquals("""{"kv_path":"mariadb-db"}""", updated.bodyAsText())
        val replaced = client.get("/api/v1/secrets/kv/mariadb-db") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(
            Json.parseToJsonElement("""{"kv_path":"mariadb-db","data":{"id":"other-user","pw":"other-pass"}}"""),
            Json.parseToJsonElement(replaced.bodyAsText()),
        )

        val conflict = client.post("/api/v1/secrets/kv/mariadb-db") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"id":"third-user","pw":"third-pass"}""")
        }
        assertEquals(HttpStatusCode.Conflict, conflict.status)

        val invalid = client.post("/api/v1/secrets/kv/empty-db") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""[]""")
        }
        assertEquals(HttpStatusCode.BadRequest, invalid.status)

        val deleted = client.delete("/api/v1/secrets/kv/mariadb-db") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, deleted.status)
        assertEquals("""{"kv_path":"mariadb-db"}""", deleted.bodyAsText())

        val missing = client.get("/api/v1/secrets/kv/mariadb-db") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.NotFound, missing.status)
    }

    @Test
    fun `목록 조회는 Vault에 있는 전체 경로를 반환한다`() = testApplication {
        application {
            attributes.put(
                KvBoardAttribute,
                VaultListBoard(
                    mapOf("mariadb-db" to obj()),
                    listOf("cmss-db", "mariadb-db", "other-db"),
                ),
            )
            configureSerialization()
            configureSecurity()
            configureRouting()
        }
        val token = issue("witcom")
        val response = client.get("/api/v1/secrets/kv") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(
            """{"kv_paths":["cmss-db","mariadb-db","other-db"]}""",
            response.bodyAsText(),
        )
        assertTrue("fields" !in response.bodyAsText())
    }

    @Test
    fun `Vault 목록 조회가 실패하면 메모리로 덮지 않고 실패를 전한다`() = testApplication {
        application {
            attributes.put(
                KvBoardAttribute,
                VaultListBoard(mapOf("mariadb-db" to obj()), KvListResult.Forbidden),
            )
            configureSerialization()
            configureSecurity()
            configureRouting()
        }
        val token = issue("witcom")
        val forbidden = client.get("/api/v1/secrets/kv") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.Forbidden, forbidden.status)
        assertTrue("mariadb-db" !in forbidden.bodyAsText())
    }

    @Test
    fun `Vault 연결 실패는 503 으로 전한다`() = testApplication {
        application {
            attributes.put(
                KvBoardAttribute,
                VaultListBoard(mapOf("mariadb-db" to obj()), KvListResult.Failed),
            )
            configureSerialization()
            configureSecurity()
            configureRouting()
        }
        val token = issue("witcom")
        val response = client.get("/api/v1/secrets/kv") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertTrue("mariadb-db" !in response.bodyAsText())
    }

    @Test
    fun `kv_path 목록은 JWT 없이 거부한다`() = testApplication {
        application {
            configureSerialization()
            configureSecurity()
            configureRouting()
        }
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/secrets/kv").status)
    }

    @Test
    fun `재시작으로 바뀐 서명 키는 이전 JWT 를 거부한다`() {
        val first = SigningKey()
        val second = SigningKey()
        val token = JWT.create()
            .withSubject("witcom")
            .withIssuer("wsm")
            .withAudience("wsm")
            .withExpiresAt(Date.from(Instant.now().plusSeconds(60)))
            .sign(first.algorithm())
        val verifier = JWT.require(second.algorithm()).withIssuer("wsm").withAudience("wsm").build()
        assertFailsWith<com.auth0.jwt.exceptions.SignatureVerificationException> {
            verifier.verify(token)
        }
    }

    private suspend fun ApplicationTestBuilder.issue(clientId: String): String {
        val response = client.post("/api/v1/auth/token") {
            contentType(ContentType.Application.Json)
            setBody("""{"client_id":"$clientId"}""")
        }
        assertEquals(HttpStatusCode.OK, response.status)
        val token = jsonField(response.bodyAsText(), "token")
        assertTrue(token.isNotBlank())
        return token
    }

    private class RegisterBoard : KvBoard {
        private val stored = linkedSetOf<String>()

        override fun paths(): List<String> = stored.toList()

        override fun fields(path: String): JsonObject? =
            if (path in stored) obj("id" to "hidden") else null

        override suspend fun register(call: CallContext, path: String): RegisterResult = when (path) {
            "missing-db" -> RegisterResult.UNKNOWN
            "down-db" -> RegisterResult.FAILED
            else -> {
                stored += path
                RegisterResult.STORED
            }
        }
    }

    private class CrudBoard : KvBoard {
        private val values = mutableMapOf<String, JsonObject>()

        override fun paths(): List<String> = values.keys.sorted()

        override fun fields(path: String): JsonObject? = values[path]

        override suspend fun register(call: CallContext, path: String): RegisterResult {
            values[path] = obj("id" to "hidden")
            return RegisterResult.STORED
        }

        override suspend fun create(
            call: CallContext,
            path: String,
            data: JsonObject,
        ): KvOperationResult {
            if (path in values) return KvOperationResult.CONFLICT
            values[path] = data
            return KvOperationResult.OK
        }

        override suspend fun update(
            call: CallContext,
            path: String,
            data: JsonObject,
        ): KvOperationResult {
            if (path !in values) return KvOperationResult.MISSING
            values[path] = data
            return KvOperationResult.OK
        }

        override suspend fun delete(call: CallContext, path: String): KvOperationResult {
            values.remove(path)
            return KvOperationResult.OK
        }
    }

    private class MemoryBoard(
        private val values: Map<String, JsonObject>,
    ) : KvBoard {
        override fun paths(): List<String> = values.keys.toList()

        override fun fields(path: String): JsonObject? = values[path]
    }

    private class VaultListBoard(
        private val values: Map<String, JsonObject>,
        private val vault: KvListResult,
    ) : KvBoard {
        constructor(values: Map<String, JsonObject>, vaultValues: List<String>) :
            this(values, KvListResult.Listed(vaultValues))

        override fun paths(): List<String> = values.keys.sorted()

        override fun fields(path: String): JsonObject? = values[path]

        override suspend fun vaultPaths(call: CallContext): KvListResult = vault
    }

    private fun jsonField(body: String, name: String): String =
        Json.parseToJsonElement(body).jsonObject.getValue(name).jsonPrimitive.content
}

private fun obj(vararg entries: Pair<String, String>): JsonObject =
    JsonObject(entries.associate { (key, value) -> key to JsonPrimitive(value) })
