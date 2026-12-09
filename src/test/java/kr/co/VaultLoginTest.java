package kr.co;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import kr.co.domains.vault.Jsons;
import kr.co.domains.vault.VaultLoginException;
import kr.co.domains.vault.VaultSession;
import kr.co.domains.vault.VaultSettings;
import kr.co.domains.vault.VaultToken;
import kr.co.schedule.Schedules;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class VaultLoginTest {
    @Test
    void 로그인_응답의_토큰과_만료_시각을_메모리에_둔다() {
        Instant now = Instant.parse("2026-12-01T00:00:00Z");
        VaultSession session = new VaultSession(call -> VaultToken.parse(loginJson("memory-token"), now));
        assertEquals(null, session.remainingSeconds(now));
        session.login(now);
        assertEquals("memory-token", session.token());
        assertEquals(3600L, session.remainingSeconds(now));
        assertEquals(0L, session.remainingSeconds(now.plusSeconds(3600)));
        assertTrue(!session.needsLogin(now.plusSeconds(3600 - 61)));
    }

    @Test
    void 토큰이_없거나_1분_안에_만료되면_다시_로그인한다() {
        Instant now = Instant.parse("2026-12-01T00:00:00Z");
        VaultSession session = new VaultSession(call -> VaultToken.parse(loginJson("t"), now));
        assertTrue(session.needsLogin(now));
        session.login(now);
        assertTrue(session.needsLogin(now.plusSeconds(3600 - 60)));
        assertTrue(session.needsLogin(now.plusSeconds(3600)));
        assertTrue(!session.needsLogin(now.plusSeconds(3600 - 61)));
    }

    @Test
    void 로그인_실패_시_기존_토큰을_유지한다() {
        int[] calls = {0};
        VaultSession session = new VaultSession(call -> {
            calls[0] += 1;
            if (calls[0] > 1) {
                throw new VaultLoginException("거부");
            }
            return VaultToken.parse(loginJson("kept"));
        });
        session.login();
        session.login();
        assertEquals("kept", session.token());
    }

    @Test
    void 실패한_로그인은_다음_주기에도_호출된다() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        VaultSession session = new VaultSession(call -> {
            if (calls.incrementAndGet() < 2) {
                throw new VaultLoginException("연결 실패");
            }
            return VaultToken.parse(loginJson("second"));
        });
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        new Schedules(session, Duration.ofMillis(30)).start(executor);
        try {
            long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
            while (session.token() == null) {
                if (System.nanoTime() > deadline) {
                    throw new AssertionError("timeout");
                }
                Thread.sleep(10);
            }
        } finally {
            executor.shutdownNow();
        }
        assertTrue(calls.get() >= 2);
        assertEquals("second", session.token());
    }

    @Test
    void 재발급_스케줄러와_로그인_스케줄러는_서로를_기다리지_않는다() throws Exception {
        AtomicInteger issued = new AtomicInteger();
        AtomicInteger logins = new AtomicInteger();
        VaultSession session = new VaultSession(call -> {
            logins.incrementAndGet();
            return VaultToken.parse(loginJson("session"));
        });
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        new Schedules(session, call -> {
            try {
                Thread.sleep(400);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            issued.incrementAndGet();
        }, Duration.ofMillis(30)).start(executor);
        try {
            long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
            while (logins.get() < 1) {
                if (System.nanoTime() > deadline) {
                    throw new AssertionError("timeout");
                }
                Thread.sleep(10);
            }
        } finally {
            executor.shutdownNow();
        }
        assertTrue(logins.get() >= 1);
        assertEquals(0, issued.get());
    }

    @Test
    void 로그인_실패_로그는_연결_실패와_HTTP_결과를_구분한다() {
        assertEquals("Vault에 연결하지 못했습니다", new VaultLoginException("Vault에 연결하지 못했습니다").outcome());
        assertEquals(
                "HTTP 503. Vault is sealed",
                VaultLoginException.rejected("Vault 로그인이 거부되었습니다", 503, "{\"errors\":[\"Vault is sealed\"]}").outcome()
        );
        assertEquals(
                "HTTP 403",
                VaultLoginException.rejected("Vault 로그인이 거부되었습니다", 403, "{\"errors\":[\"client_token leaked\"]}").outcome()
        );
    }

    @Test
    void 빈_토큰과_만료_없는_응답은_거부한다() {
        assertThrows(VaultLoginException.class, () -> VaultToken.parse("{\"auth\":{\"client_token\":\"\",\"lease_duration\":60}}"));
        assertThrows(VaultLoginException.class, () -> VaultToken.parse("{\"auth\":{\"client_token\":\"t\",\"lease_duration\":0}}"));
        VaultSession session = new VaultSession(call -> {
            throw new VaultLoginException("없음");
        });
        session.login();
        assertNull(session.token());
    }

    @Test
    void 로그인_주소와_본문은_role_만_담는다() {
        VaultSettings settings = settings("vault.example:8200");
        assertEquals("https://vault.example:8200/v1/auth/cert/login", settings.loginUri().toString());
        JsonNode body = Jsons.parse(settings.loginBody());
        assertEquals("ss-cmss", body.get("name").asString());
        assertEquals(Set.of("name"), body.propertyNames());
        assertEquals("https://vault.example:8200/v1/sys/health", settings.healthUri("vault.example:8200").toString());
        assertEquals("https://vault.example:8200/v1/pki_int/issue/ss-cmss", settings.issueUri().toString());
        assertEquals("https://vault.example:8200/v1/ssh/sign/ems-ssh", settings.signUri("ssh", "ems-ssh").toString());
        JsonNode sign = Jsons.parse(settings.signBody("ssh-ed25519 AAAA", "ems"));
        assertEquals("ssh-ed25519 AAAA", sign.get("public_key").asString());
        assertEquals("ems", sign.get("valid_principals").asString());
        assertEquals(Set.of("public_key", "valid_principals"), sign.propertyNames());
        JsonNode issue = Jsons.parse(settings.issueBody("ss-cmss-01"));
        assertEquals("ss-cmss-01", issue.get("common_name").asString());
        assertEquals(Set.of("common_name"), issue.propertyNames());
    }

    @Test
    void 서로_다른_IP는_포트가_같아도_클러스터를_나눈다() {
        VaultSettings settings = settings("10.0.0.11:8200, 10.0.0.12:8200,10.0.0.11:8200");
        assertEquals(java.util.List.of("10.0.0.11:8200", "10.0.0.12:8200"), settings.addresses());
        assertEquals("https://10.0.0.12:8200/v1/auth/cert/login", settings.loginUri("10.0.0.12:8200").toString());
        assertEquals("https://10.0.0.11:8200/v1/sys/health", settings.healthUri("10.0.0.11:8200").toString());
        assertThrows(VaultLoginException.class, () -> settings("10.0.0.11:8200,https://10.0.0.12:8200"));
    }

    @Test
    void Vault_주소와_인증서_경로는_application_yaml에서_읽는다() {
        VaultSettings settings = VaultSettings.fromYaml("""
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
                """);
        assertEquals("127.0.0.1:8200", settings.address());
        assertEquals(java.util.List.of("127.0.0.1:8200"), settings.addresses());
        assertEquals("ss-cmss", settings.role());
        assertEquals("pki_int", settings.pkiMount());
        assertEquals(70, settings.renewPercent());
        assertEquals(false, settings.replaceMissingPem());
        assertEquals(60, settings.checkInterval().getSeconds());
        assertEquals(60, settings.sshRefreshInterval().getSeconds());
        assertEquals(60, settings.tokenRenewBefore().getSeconds());
        VaultSettings loaded = VaultSettings.load();
        assertEquals("127.0.0.1:8200,127.0.0.1:8210", loaded.address());
        assertEquals(java.util.List.of("127.0.0.1:8200", "127.0.0.1:8210"), loaded.addresses());
        assertEquals("cert", loaded.mount());
        assertEquals("ss-cmss", loaded.role());
        assertEquals("pki_int", loaded.pkiMount());
        assertEquals(70, loaded.renewPercent());
        assertEquals(true, loaded.replaceMissingPem());
        assertEquals(60, loaded.checkInterval().getSeconds());
        assertEquals(18, loaded.sshRefreshInterval().getSeconds());
        assertEquals(3560, loaded.tokenRenewBefore().getSeconds());
        assertEquals("C:/work/vault-lab/certs/custody/my-cert.pem", loaded.custodyCertPath());
        assertEquals("C:/work/vault-lab/certs/custody/my-key.pem", loaded.custodyKeyPath());
        assertEquals("C:/work/vault-lab/certs/vault-ca.crt", loaded.caPath());
        assertEquals("C:/work/vault-lab/certs/my-cert.pem", loaded.certPath());
        assertEquals("C:/work/vault-lab/certs/my-key.pem", loaded.keyPath());
        assertEquals(
                java.util.List.of("ems@121.124.125.219", "vvis@121.124.125.219", "sms@121.124.125.211", "sms@121.124.125.212"),
                loaded.sshRoles().stream().flatMap(role -> role.hosts().stream()).toList()
        );
        assertEquals(java.util.List.of("ems-ssh", "vvis-ssh", "sms-ssh"), loaded.sshRoles().stream().map(role -> role.role()).toList());
        assertEquals("ed25519", loaded.sshKeyType());
        assertThrows(VaultLoginException.class, () -> VaultSettings.fromYaml("""
                vault:
                  address: "https://127.0.0.1:8200"
                  mount: cert
                  role: ss-cmss
                  caPath: ca.crt
                  certPath: client.pem
                  keyPath: client.key
                """));
        assertThrows(VaultLoginException.class, () -> VaultSettings.fromYaml("""
                vault:
                  address: "127.0.0.1:8200"
                  mount: cert
                  role: " "
                  replaceMissingPem: false
                  caPath: ca.crt
                  certPath: client.pem
                  keyPath: client.key
                """));
    }

    private static VaultSettings settings(String address) {
        return new VaultSettings(
                address,
                "cert",
                "ss-cmss",
                "ca.crt",
                "client.pem",
                "client.key",
                "pki_int",
                70,
                false,
                "",
                "",
                Duration.ofSeconds(60),
                Duration.ofSeconds(60)
        );
    }

    private static String loginJson(String token) {
        return "{\"auth\":{\"client_token\":\"" + token + "\",\"lease_duration\":3600}}";
    }
}
