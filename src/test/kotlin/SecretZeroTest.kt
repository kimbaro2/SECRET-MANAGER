package kr.co

import java.io.StringWriter
import java.math.BigInteger
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.time.Duration
import java.time.Instant
import java.util.Date
import kotlinx.coroutines.runBlocking
import kr.co.domains.vault.CertificateLifetime
import kr.co.domains.vault.ClientTls
import kr.co.domains.vault.IssuedCertificate
import kr.co.domains.vault.SecretZero
import kr.co.domains.vault.VaultLoginException
import kr.co.domains.vault.VaultSettings
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.openssl.jcajce.JcaPEMWriter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SecretZeroTest {

    @Test
    fun `수명의 70퍼센트 전부터 재발급 대상이다`() {
        val start = Instant.parse("2026-01-01T00:00:00Z")
        val end = start.plus(Duration.ofSeconds(1_000))
        assertEquals(301, CertificateLifetime.remainingSeconds(end, start.plusSeconds(699)))
        assertEquals(0, CertificateLifetime.remainingSeconds(end, end.plusSeconds(5)))
        assertEquals(0, CertificateLifetime.remainingDays(end, start.plusSeconds(699)))
        val later = start.plus(Duration.ofDays(3))
        assertEquals(2, CertificateLifetime.remainingDays(later, start.plus(Duration.ofDays(1))))
        assertFalse(CertificateLifetime.needsRenewal(start, end, start.plusSeconds(699), 70))
        assertTrue(CertificateLifetime.needsRenewal(start, end, start.plusSeconds(700), 70))
        assertFalse(CertificateLifetime.needsRenewal(start, end, end, 70))
    }

    @Test
    fun `70퍼센트 전에는 재발급을 호출하지 않는다`() = runBlocking {
        val start = Instant.parse("2026-01-01T00:00:00Z")
        val end = start.plus(Duration.ofDays(10))
        var calls = 0
        val installed = installed(start, end, "ss-cmss-01") {
            calls += 1
            throw VaultLoginException("호출되면 안 된다")
        }
        installed.secretZero.issueCertificate(start.plus(Duration.ofDays(6)))
        assertEquals(0, calls)
    }

    @Test
    fun `70퍼센트에 도달하면 같은 CN 으로 인증서와 개인키를 교체한다`() = runBlocking {
        val start = Instant.parse("2026-01-01T00:00:00Z")
        val end = start.plus(Duration.ofSeconds(1_000))
        val now = start.plusSeconds(700)
        val renewedEnd = now.plus(Duration.ofDays(365))
        var commonName = ""
        val installed = installed(start, end, "ss-cmss-01") { name ->
            commonName = name
            val renewed = material("ss-cmss-01", now, renewedEnd)
            IssuedCertificate(renewed.certificatePem, renewed.keyPem)
        }
        installed.secretZero.issueCertificate(now)
        val identity = ClientTls.readIdentity(installed.certPath, installed.keyPath)
        assertEquals("ss-cmss-01", commonName)
        assertEquals(renewedEnd, identity.notAfter)
        assertTrue(identity.keyMatches)
    }

    @Test
    fun `만료된 인증서와 다른 CN 은 현재 파일을 유지한다`() = runBlocking {
        val start = Instant.parse("2026-01-01T00:00:00Z")
        val end = start.plus(Duration.ofSeconds(1_000))
        var calls = 0
        val expired = installed(start, end, "ss-cmss-01") {
            calls += 1
            throw VaultLoginException("호출되면 안 된다")
        }
        expired.secretZero.issueCertificate(end)
        assertEquals(0, calls)
        assertEquals(end, ClientTls.readIdentity(expired.certPath, expired.keyPath).notAfter)

        val mismatch = installed(start, end, "ss-cmss-01") {
            val other = material("ss-cmss-02", start, end.plus(Duration.ofDays(30)))
            IssuedCertificate(other.certificatePem, other.keyPem)
        }
        mismatch.secretZero.issueCertificate(start.plusSeconds(700))
        assertEquals(end, ClientTls.readIdentity(mismatch.certPath, mismatch.keyPath).notAfter)
    }

    @Test
    fun `TLS 를 다시 읽지 못하면 이전 파일로 되돌린다`() = runBlocking {
        val start = Instant.parse("2026-01-01T00:00:00Z")
        val end = start.plus(Duration.ofSeconds(1_000))
        val installed = installed(start, end, "ss-cmss-01", reload = { throw VaultLoginException("tls") }) {
            val renewed = material("ss-cmss-01", start, end.plus(Duration.ofDays(30)))
            IssuedCertificate(renewed.certificatePem, renewed.keyPem)
        }
        installed.secretZero.issueCertificate(start.plusSeconds(700))
        assertEquals(end, ClientTls.readIdentity(installed.certPath, installed.keyPath).notAfter)
    }

    @Test
    fun `삭제된 pem 은 보관본으로 되돌린 뒤 수명 전이라도 재발급한다`() = runBlocking {
        val start = Instant.parse("2026-01-01T00:00:00Z")
        val end = start.plus(Duration.ofDays(10))
        val directory = Files.createTempDirectory("secret-zero-custody")
        val certificate = directory.resolve("client.pem")
        val key = directory.resolve("client.key")
        val custodyCertificate = directory.resolve("custody").resolve("client.pem")
        val custodyKey = directory.resolve("custody").resolve("client.key")
        val current = material("ss-cmss-01", start, end)
        Files.createDirectories(custodyCertificate.parent)
        Files.writeString(custodyCertificate, current.certificatePem)
        Files.writeString(custodyKey, current.keyPem)
        var calls = 0
        val renewedEnd = start.plus(Duration.ofDays(365))
        val secretZero = SecretZero(
            VaultSettings(
                address = "vault.example:8200",
                mount = "cert",
                role = "ss-cmss",
                caPath = "ca.crt",
                certPath = certificate.toString(),
                keyPath = key.toString(),
                pkiMount = "pki_int",
                renewPercent = 70,
                replaceMissingPem = true,
                custodyCertPath = custodyCertificate.toString(),
                custodyKeyPath = custodyKey.toString(),
                checkInterval = Duration.ofSeconds(60),
                tokenRenewBefore = Duration.ofSeconds(60),
            ),
            issue = { _, _ ->
                calls += 1
                val renewed = material("ss-cmss-01", start, renewedEnd)
                IssuedCertificate(renewed.certificatePem, renewed.keyPem)
            },
            reload = {},
        )
        secretZero.issueCertificate(start.plus(Duration.ofDays(1)))
        assertEquals(1, calls)
        assertEquals(renewedEnd, ClientTls.readIdentity(certificate.toString(), key.toString()).notAfter)
        assertEquals(renewedEnd, ClientTls.readIdentity(custodyCertificate.toString(), custodyKey.toString()).notAfter)
    }

    @Test
    fun `재발급 응답에 인증서와 개인키가 있어야 한다`() {
        val parsed = IssuedCertificate.parse(
            """{"data":{"certificate":"-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----","private_key":"-----BEGIN PRIVATE KEY-----\nMIIB\n-----END PRIVATE KEY-----","issuing_ca":"skip"}}""",
        )
        assertTrue(parsed.certificatePem.contains("BEGIN CERTIFICATE"))
        assertTrue(parsed.privateKeyPem.contains("PRIVATE KEY"))
        assertEquals("IssuedCertificate", parsed.toString())
        assertFailsWith<VaultLoginException> {
            IssuedCertificate.parse("""{"data":{"certificate":"-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----","private_key":""}}""")
        }
    }

    private fun installed(
        notBefore: Instant,
        notAfter: Instant,
        commonName: String,
        reload: suspend () -> Unit = {},
        issue: suspend (String) -> IssuedCertificate,
    ): Installed {
        val directory = Files.createTempDirectory("secret-zero")
        val certificate = directory.resolve("client.pem")
        val key = directory.resolve("client.key")
        val current = material(commonName, notBefore, notAfter)
        Files.writeString(certificate, current.certificatePem)
        Files.writeString(key, current.keyPem)
        val secretZero = SecretZero(
            VaultSettings(
                address = "vault.example:8200",
                mount = "cert",
                role = "ss-cmss",
                caPath = "ca.crt",
                certPath = certificate.toString(),
                keyPath = key.toString(),
                pkiMount = "pki_int",
                renewPercent = 70,
                replaceMissingPem = false,
                custodyCertPath = "",
                custodyKeyPath = "",
                checkInterval = Duration.ofSeconds(60),
                tokenRenewBefore = Duration.ofSeconds(60),
            ),
            issue = { name, _ -> issue(name) },
            reload = reload,
        )
        return Installed(secretZero, certificate.toString(), key.toString())
    }

    private fun material(commonName: String, notBefore: Instant, notAfter: Instant): Material {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(2048)
        val pair = generator.generateKeyPair()
        val name = X500Name("CN=$commonName")
        val holder = JcaX509v3CertificateBuilder(
            name,
            BigInteger.valueOf(System.nanoTime()),
            Date.from(notBefore),
            Date.from(notAfter),
            name,
            pair.public,
        ).build(JcaContentSignerBuilder("SHA256withRSA").build(pair.private))
        val certificate = JcaX509CertificateConverter().getCertificate(holder)
        return Material(pem(certificate), pem(pair.private))
    }

    private fun pem(value: Any): String {
        val writer = StringWriter()
        JcaPEMWriter(writer).use { it.writeObject(value) }
        return writer.toString()
    }

    private data class Installed(val secretZero: SecretZero, val certPath: String, val keyPath: String)

    private data class Material(val certificatePem: String, val keyPem: String)
}
