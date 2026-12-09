package kr.co;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringWriter;
import java.math.BigInteger;
import java.nio.file.Files;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.atomic.AtomicInteger;
import kr.co.domains.vault.CertificateLifetime;
import kr.co.domains.vault.ClientTls;
import kr.co.domains.vault.IssuedCertificate;
import kr.co.domains.vault.SecretZero;
import kr.co.domains.vault.VaultLoginException;
import kr.co.domains.vault.VaultSettings;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.Test;

class SecretZeroTest {
    @Test
    void 수명의_70퍼센트_전부터_재발급_대상이다() {
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        Instant end = start.plus(Duration.ofSeconds(1_000));
        assertEquals(301, CertificateLifetime.remainingSeconds(end, start.plusSeconds(699)));
        assertEquals(0, CertificateLifetime.remainingSeconds(end, end.plusSeconds(5)));
        assertEquals(0, CertificateLifetime.remainingDays(end, start.plusSeconds(699)));
        Instant later = start.plus(Duration.ofDays(3));
        assertEquals(2, CertificateLifetime.remainingDays(later, start.plus(Duration.ofDays(1))));
        assertFalse(CertificateLifetime.needsRenewal(start, end, start.plusSeconds(699), 70));
        assertTrue(CertificateLifetime.needsRenewal(start, end, start.plusSeconds(700), 70));
        assertFalse(CertificateLifetime.needsRenewal(start, end, end, 70));
    }

    @Test
    void 퍼센트_전에는_재발급을_호출하지_않는다() throws Exception {
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        Instant end = start.plus(Duration.ofDays(10));
        AtomicInteger calls = new AtomicInteger();
        Installed installed = installed(start, end, "ss-cmss-01", () -> { }, name -> {
            calls.incrementAndGet();
            throw new VaultLoginException("호출되면 안 된다");
        });
        installed.secretZero.issueCertificate(start.plus(Duration.ofDays(6)));
        assertEquals(0, calls.get());
    }

    @Test
    void 퍼센트에_도달하면_같은_CN으로_인증서와_개인키를_교체한다() throws Exception {
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        Instant end = start.plus(Duration.ofSeconds(1_000));
        Instant now = start.plusSeconds(700);
        Instant renewedEnd = now.plus(Duration.ofDays(365));
        String[] commonName = {""};
        Installed installed = installed(start, end, "ss-cmss-01", () -> { }, name -> {
            commonName[0] = name;
            Material renewed = material("ss-cmss-01", now, renewedEnd);
            return new IssuedCertificate(renewed.certificatePem, renewed.keyPem);
        });
        installed.secretZero.issueCertificate(now);
        var identity = ClientTls.readIdentity(installed.certPath, installed.keyPath);
        assertEquals("ss-cmss-01", commonName[0]);
        assertEquals(renewedEnd, identity.notAfter());
        assertTrue(identity.keyMatches());
    }

    @Test
    void 만료된_인증서와_다른_CN은_현재_파일을_유지한다() throws Exception {
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        Instant end = start.plus(Duration.ofSeconds(1_000));
        AtomicInteger calls = new AtomicInteger();
        Installed expired = installed(start, end, "ss-cmss-01", () -> { }, name -> {
            calls.incrementAndGet();
            throw new VaultLoginException("호출되면 안 된다");
        });
        expired.secretZero.issueCertificate(end);
        assertEquals(0, calls.get());
        assertEquals(end, ClientTls.readIdentity(expired.certPath, expired.keyPath).notAfter());

        Installed mismatch = installed(start, end, "ss-cmss-01", () -> { }, name -> {
            Material other = material("ss-cmss-02", start, end.plus(Duration.ofDays(30)));
            return new IssuedCertificate(other.certificatePem, other.keyPem);
        });
        mismatch.secretZero.issueCertificate(start.plusSeconds(700));
        assertEquals(end, ClientTls.readIdentity(mismatch.certPath, mismatch.keyPath).notAfter());
    }

    @Test
    void TLS를_다시_읽지_못하면_이전_파일로_되돌린다() throws Exception {
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        Instant end = start.plus(Duration.ofSeconds(1_000));
        Installed installed = installed(start, end, "ss-cmss-01", () -> {
            throw new VaultLoginException("tls");
        }, name -> {
            Material renewed = material("ss-cmss-01", start, end.plus(Duration.ofDays(30)));
            return new IssuedCertificate(renewed.certificatePem, renewed.keyPem);
        });
        installed.secretZero.issueCertificate(start.plusSeconds(700));
        assertEquals(end, ClientTls.readIdentity(installed.certPath, installed.keyPath).notAfter());
    }

    @Test
    void 삭제된_pem은_보관본으로_되돌린_뒤_수명_전이라도_재발급한다() throws Exception {
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        Instant end = start.plus(Duration.ofDays(10));
        var directory = Files.createTempDirectory("secret-zero-custody");
        var certificate = directory.resolve("client.pem");
        var key = directory.resolve("client.key");
        var custodyCertificate = directory.resolve("custody").resolve("client.pem");
        var custodyKey = directory.resolve("custody").resolve("client.key");
        Material current = material("ss-cmss-01", start, end);
        Files.createDirectories(custodyCertificate.getParent());
        Files.writeString(custodyCertificate, current.certificatePem);
        Files.writeString(custodyKey, current.keyPem);
        AtomicInteger calls = new AtomicInteger();
        Instant renewedEnd = start.plus(Duration.ofDays(365));
        SecretZero secretZero = new SecretZero(
                new VaultSettings(
                        "vault.example:8200",
                        "cert",
                        "ss-cmss",
                        "ca.crt",
                        certificate.toString(),
                        key.toString(),
                        "pki_int",
                        70,
                        true,
                        custodyCertificate.toString(),
                        custodyKey.toString(),
                        Duration.ofSeconds(60),
                        Duration.ofSeconds(60)
                ),
                (name, call) -> {
                    calls.incrementAndGet();
                    Material renewed = material("ss-cmss-01", start, renewedEnd);
                    return new IssuedCertificate(renewed.certificatePem, renewed.keyPem);
                },
                () -> { }
        );
        secretZero.issueCertificate(start.plus(Duration.ofDays(1)));
        assertEquals(1, calls.get());
        assertEquals(renewedEnd, ClientTls.readIdentity(certificate.toString(), key.toString()).notAfter());
        assertEquals(renewedEnd, ClientTls.readIdentity(custodyCertificate.toString(), custodyKey.toString()).notAfter());
    }

    @Test
    void 재발급_응답에_인증서와_개인키가_있어야_한다() {
        IssuedCertificate parsed = IssuedCertificate.parse("""
                {"data":{"certificate":"-----BEGIN CERTIFICATE-----\\nMIIB\\n-----END CERTIFICATE-----","private_key":"-----BEGIN PRIVATE KEY-----\\nMIIB\\n-----END PRIVATE KEY-----","issuing_ca":"skip"}}""");
        assertTrue(parsed.certificatePem().contains("BEGIN CERTIFICATE"));
        assertTrue(parsed.privateKeyPem().contains("PRIVATE KEY"));
        assertEquals("IssuedCertificate", parsed.toString());
        assertThrows(VaultLoginException.class, () -> IssuedCertificate.parse("""
                {"data":{"certificate":"-----BEGIN CERTIFICATE-----\\nMIIB\\n-----END CERTIFICATE-----","private_key":""}}"""));
    }

    private Installed installed(Instant notBefore, Instant notAfter, String commonName, SecretZero.Reload reload, java.util.function.Function<String, IssuedCertificate> issue) throws Exception {
        var directory = Files.createTempDirectory("secret-zero");
        var certificate = directory.resolve("client.pem");
        var key = directory.resolve("client.key");
        Material current = material(commonName, notBefore, notAfter);
        Files.writeString(certificate, current.certificatePem);
        Files.writeString(key, current.keyPem);
        SecretZero secretZero = new SecretZero(
                new VaultSettings(
                        "vault.example:8200",
                        "cert",
                        "ss-cmss",
                        "ca.crt",
                        certificate.toString(),
                        key.toString(),
                        "pki_int",
                        70,
                        false,
                        "",
                        "",
                        Duration.ofSeconds(60),
                        Duration.ofSeconds(60)
                ),
                (name, call) -> issue.apply(name),
                reload
        );
        return new Installed(secretZero, certificate.toString(), key.toString());
    }

    private static Material material(String commonName, Instant notBefore, Instant notAfter) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair pair = generator.generateKeyPair();
            X500Name name = new X500Name("CN=" + commonName);
            var holder = new JcaX509v3CertificateBuilder(
                    name,
                    BigInteger.valueOf(System.nanoTime()),
                    Date.from(notBefore),
                    Date.from(notAfter),
                    name,
                    pair.getPublic()
            ).build(new JcaContentSignerBuilder("SHA256withRSA").build(pair.getPrivate()));
            var certificate = new JcaX509CertificateConverter().getCertificate(holder);
            return new Material(pem(certificate), pem(pair.getPrivate()));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String pem(Object value) throws Exception {
        StringWriter writer = new StringWriter();
        try (JcaPEMWriter pemWriter = new JcaPEMWriter(writer)) {
            pemWriter.writeObject(value);
        }
        return writer.toString();
    }

    private record Installed(SecretZero secretZero, String certPath, String keyPath) {
    }

    private record Material(String certificatePem, String keyPem) {
    }
}
