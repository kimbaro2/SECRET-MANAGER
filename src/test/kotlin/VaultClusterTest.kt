package kr.co

import java.net.ConnectException
import java.net.http.HttpTimeoutException
import java.time.Duration
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kr.co.http.CallContext
import kr.co.domains.vault.IssuedCertificate
import kr.co.domains.vault.VaultCluster
import kr.co.domains.vault.VaultEndpoint
import kr.co.domains.vault.VaultLoginException
import kr.co.domains.vault.VaultNodeRole
import kr.co.domains.vault.VaultRouting
import kr.co.domains.vault.VaultSettings
import kr.co.domains.vault.VaultToken
import kr.co.domains.vault.VaultTransport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class VaultClusterTest {

    @Test
    fun `헬스는 상태 코드로 역할을 나누고 풀은 주소 수로 나눈다`() {
        assertEquals(VaultNodeRole.ACTIVE, VaultNodeRole.fromStatus(200))
        assertEquals(VaultNodeRole.PERF, VaultNodeRole.fromStatus(473))
        assertEquals(VaultNodeRole.STANDBY, VaultNodeRole.fromStatus(429))
        assertEquals(VaultNodeRole.SEALED, VaultNodeRole.fromStatus(503))
        assertEquals(
            VaultNodeRole.LNGTIME,
            VaultNodeRole.fromFailure(VaultLoginException("시간 초과", HttpTimeoutException("timed out"))),
        )
        assertEquals(
            VaultNodeRole.DOWN,
            VaultNodeRole.fromFailure(VaultLoginException("연결 실패", ConnectException("refused"))),
        )
        assertEquals(listOf(32, 32), VaultRouting.shares(64, 2))
        assertEquals(listOf(22, 21, 21), VaultRouting.shares(64, 3))
        val nodes = listOf(
            VaultEndpoint("10.0.0.11:8200", VaultNodeRole.ACTIVE, 0, 32, healthMs = 8),
            VaultEndpoint("10.0.0.12:8200", VaultNodeRole.ACTIVE, 0, 32, healthMs = 2),
            VaultEndpoint("10.0.0.13:8200", VaultNodeRole.STANDBY, 0, 32, healthMs = 1),
        )
        assertEquals(
            listOf("10.0.0.12:8200", "10.0.0.11:8200"),
            VaultRouting.candidates(nodes, 0, write = true).map { it.address },
        )
        assertEquals(
            listOf("10.0.0.12:8200", "10.0.0.11:8200"),
            VaultRouting.candidates(nodes, 1, write = true).map { it.address },
        )
        val mixed = listOf(
            VaultEndpoint("10.0.0.11:8200", VaultNodeRole.ACTIVE, 0, 32),
            VaultEndpoint("10.0.0.12:8200", VaultNodeRole.PERF, 0, 32),
        )
        assertEquals(
            listOf("10.0.0.12:8200", "10.0.0.11:8200"),
            VaultRouting.candidates(mixed, 1, write = false).map { it.address },
        )
    }

    @Test
    fun `활성 클러스터만 토큰을 받고 응답 시간이 같으면 앞 주소를 고른다`() = runBlocking {
        val transport = FakeTransport()
        val cluster = VaultCluster(settings("10.0.0.11:8200,10.0.0.12:8200"), transport, vaultSize = 64)
        transport.health = mapOf("10.0.0.11:8200" to 200, "10.0.0.12:8200" to 200)
        cluster.probe()
        cluster.loginDue()
        assertEquals(listOf("10.0.0.11:8200", "10.0.0.12:8200"), transport.logins)
        val call = CallContext.background()
        cluster.issue(call, "ss-cmss-01")
        cluster.issue(call, "ss-cmss-01")
        assertEquals(listOf("10.0.0.11:8200", "10.0.0.11:8200"), transport.issued)
        val watch = cluster.watch()
        assertEquals("OK", watch.health)
        assertTrue(watch.tokens.all { (it.second ?: 0) > 3500 })
    }

    @Test
    fun `끊긴 노드도 로그인하고 연결 실패는 다음 클러스터로 넘긴다`() = runBlocking {
        val transport = FakeTransport()
        val cluster = VaultCluster(settings("10.0.0.11:8200,10.0.0.12:8200"), transport, vaultSize = 64)
        transport.health = mapOf("10.0.0.11:8200" to 503, "10.0.0.12:8200" to 200)
        cluster.probe()
        cluster.loginDue()
        assertEquals(listOf("10.0.0.11:8200", "10.0.0.12:8200"), transport.logins)
        assertEquals("OK", cluster.watch().health)

        transport.health = mapOf("10.0.0.11:8200" to 200, "10.0.0.12:8200" to 200)
        cluster.probe()
        transport.failAddress = "10.0.0.11:8200"
        cluster.issue(CallContext.background(), "ss-cmss-01")
        assertEquals(listOf("10.0.0.12:8200"), transport.issued)
        assertEquals("DOWN", cluster.watch().nodes.first { it.address == "10.0.0.11:8200" }.role)

        val sealed = VaultCluster(settings("10.0.0.13:8200"), transport, 64)
        transport.health = mapOf("10.0.0.13:8200" to 503)
        sealed.probe()
        assertEquals("SEALED", sealed.watch().nodes.single().role)
        assertEquals("FAILED", sealed.watch().health)
    }

    @Test
    fun `봉인은 SEALED 타임아웃은 LNGTIME 단절은 DOWN 이다`() = runBlocking {
        val transport = FakeTransport()
        val cluster = VaultCluster(
            settings("10.0.0.11:8200,10.0.0.12:8200,10.0.0.13:8200"),
            transport,
            vaultSize = 64,
        )
        transport.health = mapOf("10.0.0.11:8200" to 503)
        transport.healthFailure = mapOf(
            "10.0.0.12:8200" to HttpTimeoutException("timed out"),
            "10.0.0.13:8200" to ConnectException("Connection refused"),
        )
        cluster.probe()
        val roles = cluster.watch().nodes.associate { it.address to it.role }
        assertEquals("SEALED", roles["10.0.0.11:8200"])
        assertEquals("LNGTIME", roles["10.0.0.12:8200"])
        assertEquals("DOWN", roles["10.0.0.13:8200"])
    }

    @Test
    fun `성능 대기는 읽고 대기 노드는 읽지 않는다`() = runBlocking {
        val transport = FakeTransport()
        val cluster = VaultCluster(settings("10.0.0.11:8200,10.0.0.12:8200"), transport, vaultSize = 64)
        transport.health = mapOf("10.0.0.11:8200" to 429, "10.0.0.12:8200" to 473)
        cluster.probe()
        cluster.loginDue()
        val fields = cluster.read(CallContext.background(), "mariadb-db")
        assertEquals(
            Json.parseToJsonElement("""{"id":"db-user","pw":"db-pass"}""").jsonObject,
            fields,
        )
        assertEquals(listOf("10.0.0.12:8200"), transport.reads)
        assertEquals(listOf("10.0.0.11:8200", "10.0.0.12:8200"), transport.logins)
    }

    @Test
    fun `목록은 성능 대기자도 읽고 쓰기는 활성 주소만 쓴다`() = runBlocking {
        val transport = FakeTransport()
        val cluster = VaultCluster(settings("10.0.0.11:8200,10.0.0.12:8200"), transport, vaultSize = 64)
        transport.health = mapOf("10.0.0.11:8200" to 200, "10.0.0.12:8200" to 473)
        cluster.probe()
        cluster.loginDue()
        val fields = Json.parseToJsonElement("""{"id":"db-user","pw":"db-pass"}""").jsonObject
        cluster.create(CallContext.background(), "mariadb-db", fields)
        cluster.update(CallContext.background(), "mariadb-db", fields)
        cluster.delete(CallContext.background(), "mariadb-db")
        val listed = cluster.list(CallContext.background())
        assertEquals(listOf("10.0.0.11:8200"), transport.created)
        assertEquals(listOf("10.0.0.11:8200"), transport.updated)
        assertEquals(listOf("10.0.0.11:8200"), transport.deleted)
        assertEquals(listOf("10.0.0.12:8200"), transport.listed)
        assertEquals(listOf("mariadb-db"), listed)
    }

    @Test
    fun `둘 다 활성이면 헬스 응답이 짧은 쪽을 먼저 고르고 캐시 토큰만 쓴다`() = runBlocking {
        val transport = FakeTransport()
        val cluster = VaultCluster(settings("10.0.0.11:8200,10.0.0.12:8200"), transport, vaultSize = 64)
        transport.health = mapOf("10.0.0.11:8200" to 200, "10.0.0.12:8200" to 200)
        transport.healthDelayMs = mapOf("10.0.0.11:8200" to 40, "10.0.0.12:8200" to 5)
        cluster.probe()
        cluster.loginDue()
        val before = transport.logins.toList()
        cluster.read(CallContext.background(), "mariadb-db")
        assertEquals(before, transport.logins)
        assertEquals(listOf("10.0.0.12:8200"), transport.reads)
    }

    @Test
    fun `서명은 활성 노드의 캐시 토큰만 쓰고 로그인하지 않는다`() = runBlocking {
        val transport = FakeTransport()
        val cluster = VaultCluster(settings("10.0.0.11:8200,10.0.0.12:8200"), transport, vaultSize = 64)
        transport.health = mapOf("10.0.0.11:8200" to 200, "10.0.0.12:8200" to 200)
        transport.healthDelayMs = mapOf("10.0.0.11:8200" to 30, "10.0.0.12:8200" to 5)
        cluster.probe()
        cluster.loginDue()
        val before = transport.logins.toList()
        val signed = cluster.sign(CallContext.background(), "ssh-ed25519 AAAA", "ems", "ssh", "ems-ssh")
        assertEquals("ssh-ed25519-cert-v01@openssh.com AAAA", signed)
        assertEquals(before, transport.logins)
        assertEquals(listOf("10.0.0.12:8200"), transport.signed)
    }

    @Test
    fun `토큰이 없으면 로그인하지 않고 실패한다`() = runBlocking {
        val transport = FakeTransport()
        val cluster = VaultCluster(settings("10.0.0.11:8200"), transport, vaultSize = 64)
        transport.health = mapOf("10.0.0.11:8200" to 200)
        cluster.probe()
        assertFailsWith<VaultLoginException> {
            cluster.read(CallContext.background(), "mariadb-db")
        }
        assertEquals(emptyList(), transport.logins)
        assertEquals("ACTIVE", cluster.watch().nodes.single().role)
    }

    @Test
    fun `헬스상 다운이어도 로그인 주기는 시도하고 역할은 그대로다`() = runBlocking {
        val transport = FakeTransport()
        val cluster = VaultCluster(settings("10.0.0.13:8200"), transport, vaultSize = 64)
        transport.healthFailure = mapOf("10.0.0.13:8200" to ConnectException("Connection refused"))
        cluster.probe()
        assertEquals("DOWN", cluster.watch().nodes.single().role)
        cluster.loginDue()
        assertEquals(listOf("10.0.0.13:8200"), transport.logins)
        assertEquals("DOWN", cluster.watch().nodes.single().role)
    }

    @Test
    fun `활성 클러스터가 없으면 발급하지 않는다`() {
        runBlocking {
            val transport = FakeTransport()
            val cluster = VaultCluster(settings("10.0.0.11:8200,10.0.0.12:8200"), transport, vaultSize = 64)
            transport.health = mapOf("10.0.0.11:8200" to 503, "10.0.0.12:8200" to 429)
            cluster.probe()
            assertEquals("FAILED", cluster.watch().health)
            assertFailsWith<VaultLoginException> {
                cluster.issue(CallContext.background(), "ss-cmss-01")
            }
        }
    }

    private fun settings(address: String) = VaultSettings(
        address = address,
        mount = "cert",
        role = "ss-cmss",
        caPath = "ca.crt",
        certPath = "client.pem",
        keyPath = "client.key",
        pkiMount = "pki_int",
        renewPercent = 70,
        replaceMissingPem = false,
        custodyCertPath = "",
        custodyKeyPath = "",
        checkInterval = Duration.ofSeconds(60),
        tokenRenewBefore = Duration.ofSeconds(60),
    )

    private class FakeTransport : VaultTransport {
        val logins = mutableListOf<String>()
        val issued = mutableListOf<String>()
        var health: Map<String, Int> = emptyMap()
        var healthDelayMs: Map<String, Long> = emptyMap()
        var healthFailure: Map<String, Throwable> = emptyMap()
        var failAddress: String? = null

        override suspend fun login(call: CallContext, address: String): VaultToken {
            logins += address
            return VaultToken.parse("""{"auth":{"client_token":"token-$address","lease_duration":3600}}""")
        }

        val reads = mutableListOf<String>()
        val signed = mutableListOf<String>()
        val listed = mutableListOf<String>()
        val created = mutableListOf<String>()
        val updated = mutableListOf<String>()
        val deleted = mutableListOf<String>()

        override suspend fun read(
            call: CallContext,
            token: VaultToken,
            kvPath: String,
            address: String,
        ): kotlinx.serialization.json.JsonObject {
            if (address == failAddress) throw disconnected()
            reads += address
            return Json.parseToJsonElement("""{"id":"db-user","pw":"db-pass"}""").jsonObject
        }

        override suspend fun list(call: CallContext, token: VaultToken, address: String): List<String> {
            listed += address
            return listOf("mariadb-db")
        }

        override suspend fun create(
            call: CallContext,
            token: VaultToken,
            kvPath: String,
            data: kotlinx.serialization.json.JsonObject,
            address: String,
        ) {
            created += address
        }

        override suspend fun update(
            call: CallContext,
            token: VaultToken,
            kvPath: String,
            data: kotlinx.serialization.json.JsonObject,
            address: String,
        ) {
            updated += address
        }

        override suspend fun delete(call: CallContext, token: VaultToken, kvPath: String, address: String) {
            deleted += address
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
            if (address == failAddress) throw disconnected()
            signed += address
            return "ssh-ed25519-cert-v01@openssh.com AAAA"
        }

        override suspend fun issue(
            call: CallContext,
            token: VaultToken,
            commonName: String,
            address: String,
        ): IssuedCertificate {
            if (address == failAddress) throw disconnected()
            issued += address
            return IssuedCertificate(
                "-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----",
                "-----BEGIN PRIVATE KEY-----\nMIIB\n-----END PRIVATE KEY-----",
            )
        }

        private fun disconnected() = VaultLoginException("Vault에 연결하지 못했습니다", ConnectException("refused"))

        override suspend fun health(call: CallContext, address: String): Int {
            val wait = healthDelayMs[address] ?: 0
            if (wait > 0) delay(wait)
            healthFailure[address]?.let { cause ->
                throw VaultLoginException("Vault에 연결하지 못했습니다", cause)
            }
            return health[address] ?: throw VaultLoginException("Vault에 연결하지 못했습니다", ConnectException("refused"))
        }
    }
}
