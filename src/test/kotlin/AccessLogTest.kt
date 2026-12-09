package kr.co

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.util.UUID
import kr.co.http.CallContext
import kr.co.http.HttpTrace
import kr.co.route.configureRouting
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AccessLogTest {
    @Test
    fun `UUID 요청 ID 는 그대로 응답에 돌려준다`() = testApplication {
        application {
            configureSerialization()
            configureSecurity()
            configureRouting()
        }
        val id = UUID.randomUUID().toString()
        val response = client.get("/") {
            header(CallContext.HEADER, id)
        }
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(id, response.headers[CallContext.HEADER])
    }

    @Test
    fun `UUID 가 아닌 요청 ID 는 새 값으로 바꾼다`() = testApplication {
        application {
            configureSerialization()
            configureSecurity()
            configureRouting()
        }
        val response = client.get("/") {
            header(CallContext.HEADER, "not-a-uuid")
        }
        val echoed = response.headers[CallContext.HEADER]
        assertNotEquals("not-a-uuid", echoed)
        assertTrue(CallContext.isUuid(echoed ?: ""))
    }

    @Test
    fun `줄바꿈이 섞인 요청 ID 는 UUID 로 보지 않는다`() {
        val context = CallContext.fromHeader("not-a-uuid\ninjected", "127.0.0.1")
        assertNotEquals("not-a-uuid\ninjected", context.requestId)
        assertTrue(CallContext.isUuid(context.requestId))
    }

    @Test
    fun `수신 줄은 첫 Vault 호출 직전에 한 번만 남긴다`() {
        val order = mutableListOf<String>()
        val context = CallContext.fromHeader(null, "127.0.0.1")
        context.announceVault()
        assertEquals(emptyList<String>(), order)

        context.onVault = { order += "received" }
        context.announceVault()
        order += "vault-1"
        context.announceVault()
        order += "vault-2"
        assertEquals(listOf("received", "vault-1", "vault-2"), order)
    }

    @Test
    fun `캐시 조회 줄과 Vault 호출 줄을 구분한다`() {
        assertEquals(
            "HTTP POST /api/v1/secrets/kv clientIp=127.0.0.1 received",
            HttpTrace.clientReceivedLine("POST", "/api/v1/secrets/kv", "127.0.0.1"),
        )
        assertEquals(
            "HTTP GET /api/v1/secrets/kv/mariadb-db clientIp=127.0.0.1 status=200 elapsedMs=4",
            HttpTrace.clientLine("GET", "/api/v1/secrets/kv/mariadb-db", "127.0.0.1", "200", 4),
        )
        assertEquals(
            "HTTP POST /v1/auth/cert/login server=10.0.0.11:8200 status=200 elapsedMs=20",
            HttpTrace.vaultLine("POST", "/v1/auth/cert/login", "10.0.0.11:8200", 200, 20),
        )
        assertEquals(
            "HTTP POST /v1/auth/cert/login server=10.0.0.11:8200 elapsedMs=3 error=connect",
            HttpTrace.vaultLine("POST", "/v1/auth/cert/login", "10.0.0.11:8200", null, 3),
        )
    }
}
