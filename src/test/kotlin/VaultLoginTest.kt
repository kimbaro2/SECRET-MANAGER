package kr.co

import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kr.co.schedule.Schedules
import kr.co.domains.vault.VaultLoginException
import kr.co.domains.vault.VaultSession
import kr.co.domains.vault.VaultSettings
import kr.co.domains.vault.VaultToken
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VaultLoginTest {

    @Test
    fun `로그인 응답의 토큰과 만료 시각을 메모리에 둔다`() = runBlocking {
        val now = Instant.parse("2026-12-01T00:00:00Z")
        val session = VaultSession { _ ->
            VaultToken.parse(loginJson("memory-token"), now)
        }
        assertEquals(null, session.remainingSeconds(now))
        session.login(now)
        assertEquals("memory-token", session.token())
        assertEquals(3600, session.remainingSeconds(now))
        assertEquals(0, session.remainingSeconds(now.plusSeconds(3600)))
        assertTrue(!session.needsLogin(now.plusSeconds(3600 - 61)))
    }

    @Test
    fun `토큰이 없거나 1분 안에 만료되면 다시 로그인한다`() {
        val now = Instant.parse("2026-12-01T00:00:00Z")
        val session = VaultSession { _ -> VaultToken.parse(loginJson("t"), now) }
        assertTrue(session.needsLogin(now))
        runBlocking { session.login(now) }
        assertTrue(session.needsLogin(now.plusSeconds(3600 - 60)))
        assertTrue(session.needsLogin(now.plusSeconds(3600)))
        assertTrue(!session.needsLogin(now.plusSeconds(3600 - 61)))
    }

    @Test
    fun `로그인 실패 시 기존 토큰을 유지한다`() = runBlocking {
        var calls = 0
        val session = VaultSession { _ ->
            calls += 1
            if (calls > 1) throw VaultLoginException("거부")
            VaultToken.parse(loginJson("kept"))
        }
        session.login()
        session.login()
        assertEquals("kept", session.token())
    }

    @Test
    fun `실패한 로그인은 다음 주기에도 호출된다`() = runBlocking {
        val calls = AtomicInteger()
        val session = VaultSession { _ ->
            if (calls.incrementAndGet() < 2) throw VaultLoginException("연결 실패")
            VaultToken.parse(loginJson("second"))
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        Schedules(session, interval = Duration.ofMillis(30)).start(scope)
        try {
            withTimeout(2_000) {
                while (session.token() == null) delay(10)
            }
        } finally {
            scope.cancel()
        }
        assertTrue(calls.get() >= 2)
        assertEquals("second", session.token())
    }

    @Test
    fun `재발급 스케줄러와 로그인 스케줄러는 서로를 기다리지 않는다`() = runBlocking {
        val issued = AtomicInteger()
        val logins = AtomicInteger()
        val session = VaultSession { _ ->
            logins.incrementAndGet()
            VaultToken.parse(loginJson("session"))
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        Schedules(
            session,
            issueCertificate = { _ ->
                delay(400)
                issued.incrementAndGet()
            },
            interval = Duration.ofMillis(30),
        ).start(scope)
        try {
            withTimeout(2_000) {
                while (logins.get() < 1) delay(10)
            }
        } finally {
            scope.cancel()
        }
        assertTrue(logins.get() >= 1)
        assertEquals(0, issued.get())
    }

    @Test
    fun `로그인 실패 로그는 연결 실패와 HTTP 결과를 구분한다`() {
        assertEquals(
            "Vault에 연결하지 못했습니다",
            VaultLoginException("Vault에 연결하지 못했습니다").outcome(),
        )
        assertEquals(
            "HTTP 503. Vault is sealed",
            VaultLoginException.rejected("Vault 로그인이 거부되었습니다", 503, """{"errors":["Vault is sealed"]}""").outcome(),
        )
        assertEquals(
            "HTTP 403",
            VaultLoginException.rejected("Vault 로그인이 거부되었습니다", 403, """{"errors":["client_token leaked"]}""").outcome(),
        )
    }

    @Test
    fun `빈 토큰과 만료 없는 응답은 거부한다`() {
        assertFailsWith<VaultLoginException> {
            VaultToken.parse("""{"auth":{"client_token":"","lease_duration":60}}""")
        }
        assertFailsWith<VaultLoginException> {
            VaultToken.parse("""{"auth":{"client_token":"t","lease_duration":0}}""")
        }
        assertNull(runBlocking { VaultSession { _ -> throw VaultLoginException("없음") }.also { it.login() }.token() })
    }

    @Test
    fun `로그인 주소와 본문은 role 만 담는다`() {
        val settings = VaultSettings(
            address = "vault.example:8200",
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
        assertEquals("https://vault.example:8200/v1/auth/cert/login", settings.loginUri().toString())
        val body = Json.parseToJsonElement(settings.loginBody()).jsonObject
        assertEquals("ss-cmss", body.getValue("name").jsonPrimitive.content)
        assertEquals(setOf("name"), body.keys)
        assertEquals("https://vault.example:8200/v1/sys/health", settings.healthUri("vault.example:8200").toString())
        assertEquals("https://vault.example:8200/v1/pki_int/issue/ss-cmss", settings.issueUri().toString())
        assertEquals("https://vault.example:8200/v1/ssh/sign/ems-ssh", settings.signUri(mount = "ssh", role = "ems-ssh").toString())
        val sign = Json.parseToJsonElement(settings.signBody("ssh-ed25519 AAAA", "ems")).jsonObject
        assertEquals("ssh-ed25519 AAAA", sign.getValue("public_key").jsonPrimitive.content)
        assertEquals("ems", sign.getValue("valid_principals").jsonPrimitive.content)
        assertEquals(setOf("public_key", "valid_principals"), sign.keys)
        val issue = Json.parseToJsonElement(settings.issueBody("ss-cmss-01")).jsonObject
        assertEquals("ss-cmss-01", issue.getValue("common_name").jsonPrimitive.content)
        assertEquals(setOf("common_name"), issue.keys)
    }

    @Test
    fun `서로 다른 IP 는 포트가 같아도 클러스터를 나눈다`() {
        val settings = VaultSettings(
            address = "10.0.0.11:8200, 10.0.0.12:8200,10.0.0.11:8200",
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
        assertEquals(listOf("10.0.0.11:8200", "10.0.0.12:8200"), settings.addresses)
        assertEquals(
            "https://10.0.0.12:8200/v1/auth/cert/login",
            settings.loginUri("10.0.0.12:8200").toString(),
        )
        assertEquals(
            "https://10.0.0.11:8200/v1/sys/health",
            settings.healthUri("10.0.0.11:8200").toString(),
        )
        assertFailsWith<VaultLoginException> {
            VaultSettings(
                address = "10.0.0.11:8200,https://10.0.0.12:8200",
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
        }
    }

    @Test
    fun `Vault 주소와 인증서 경로는 application yaml 에서 읽는다`() {
        val settings = VaultSettings.fromYaml(
            """
            vault:
              address: "127.0.0.1:8200"
              mount: cert
              role: ss-cmss
              pkiMount: pki_int
              renewPercent: 70
              replaceMissingPem: false
              checkIntervalSeconds: 60
              tokenRenewBeforeSeconds: 60
              caPath: ca.crt
              certPath: client.pem
              keyPath: client.key
            """.trimIndent(),
        )
        assertEquals("127.0.0.1:8200", settings.address)
        assertEquals(listOf("127.0.0.1:8200"), settings.addresses)
        assertEquals("ss-cmss", settings.role)
        assertEquals("pki_int", settings.pkiMount)
        assertEquals(70, settings.renewPercent)
        assertEquals(false, settings.replaceMissingPem)
        assertEquals(60, settings.checkInterval.seconds)
        assertEquals(60, settings.sshRefreshInterval.seconds)
        assertEquals(60, settings.tokenRenewBefore.seconds)
        val loaded = VaultSettings.load()
        assertEquals("127.0.0.1:8200,127.0.0.1:8210", loaded.address)
        assertEquals(listOf("127.0.0.1:8200", "127.0.0.1:8210"), loaded.addresses)
        assertEquals("cert", loaded.mount)
        assertEquals("ss-cmss", loaded.role)
        assertEquals("pki_int", loaded.pkiMount)
        assertEquals(70, loaded.renewPercent)
        assertEquals(true, loaded.replaceMissingPem)
        assertEquals(60, loaded.checkInterval.seconds)
        assertEquals(20, loaded.sshRefreshInterval.seconds)
        assertEquals(3560, loaded.tokenRenewBefore.seconds)
        assertEquals("C:/work/vault-lab/certs/custody/my-cert.pem", loaded.custodyCertPath)
        assertEquals("C:/work/vault-lab/certs/custody/my-key.pem", loaded.custodyKeyPath)
        assertEquals("C:/work/vault-lab/certs/vault-ca.crt", loaded.caPath)
        assertEquals("C:/work/vault-lab/certs/my-cert.pem", loaded.certPath)
        assertEquals("C:/work/vault-lab/certs/my-key.pem", loaded.keyPath)
        assertEquals(
            listOf("ems@121.124.125.219", "vvis@121.124.125.219", "sms@121.124.125.211", "sms@121.124.125.212"),
            loaded.sshRoles.flatMap { it.hosts },
        )
        assertEquals(listOf("ems-ssh", "vvis-ssh", "sms-ssh"), loaded.sshRoles.map { it.role })
        assertEquals("ed25519", loaded.sshKeyType)
        assertFailsWith<VaultLoginException> {
            VaultSettings.fromYaml(
                """
                vault:
                  address: "https://127.0.0.1:8200"
                  mount: cert
                  role: ss-cmss
                  caPath: ca.crt
                  certPath: client.pem
                  keyPath: client.key
                """.trimIndent(),
            )
        }
        assertFailsWith<VaultLoginException> {
            VaultSettings.fromYaml(
                """
                vault:
                  address: "127.0.0.1:8200"
                  mount: cert
                  role: " "
                  replaceMissingPem: false
                  caPath: ca.crt
                  certPath: client.pem
                  keyPath: client.key
                """.trimIndent(),
            )
        }
    }

    private fun loginJson(token: String) =
        """{"auth":{"client_token":"$token","lease_duration":3600}}"""
}
