package kr.co;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import kr.co.domains.vault.IssuedCertificate;
import kr.co.domains.vault.Jsons;
import kr.co.domains.vault.VaultCluster;
import kr.co.domains.vault.VaultEndpoint;
import kr.co.domains.vault.VaultLoginException;
import kr.co.domains.vault.VaultNodeRole;
import kr.co.domains.vault.VaultRouting;
import kr.co.domains.vault.VaultSettings;
import kr.co.domains.vault.VaultToken;
import kr.co.domains.vault.VaultTransport;
import kr.co.http.CallContext;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

class VaultClusterTest {
    @Test
    void 헬스는_상태_코드로_역할을_나누고_풀은_주소_수로_나눈다() {
        assertEquals(VaultNodeRole.ACTIVE, VaultNodeRole.fromStatus(200));
        assertEquals(VaultNodeRole.PERF, VaultNodeRole.fromStatus(473));
        assertEquals(VaultNodeRole.STANDBY, VaultNodeRole.fromStatus(429));
        assertEquals(VaultNodeRole.SEALED, VaultNodeRole.fromStatus(503));
        assertEquals(VaultNodeRole.LNGTIME, VaultNodeRole.fromFailure(new VaultLoginException("시간 초과", new HttpTimeoutException("timed out"))));
        assertEquals(VaultNodeRole.DOWN, VaultNodeRole.fromFailure(new VaultLoginException("연결 실패", new ConnectException("refused"))));
        assertEquals(List.of(32, 32), VaultRouting.shares(64, 2));
        assertEquals(List.of(22, 21, 21), VaultRouting.shares(64, 3));
        List<VaultEndpoint> nodes = List.of(
                new VaultEndpoint("10.0.0.11:8200", VaultNodeRole.ACTIVE, 0, 32, 8),
                new VaultEndpoint("10.0.0.12:8200", VaultNodeRole.ACTIVE, 0, 32, 2),
                new VaultEndpoint("10.0.0.13:8200", VaultNodeRole.STANDBY, 0, 32, 1)
        );
        assertEquals(List.of("10.0.0.12:8200", "10.0.0.11:8200"), addresses(VaultRouting.candidates(nodes, 0, true)));
        assertEquals(List.of("10.0.0.12:8200", "10.0.0.11:8200"), addresses(VaultRouting.candidates(nodes, 1, true)));
        List<VaultEndpoint> mixed = List.of(
                new VaultEndpoint("10.0.0.11:8200", VaultNodeRole.ACTIVE, 0, 32),
                new VaultEndpoint("10.0.0.12:8200", VaultNodeRole.PERF, 0, 32)
        );
        assertEquals(List.of("10.0.0.12:8200", "10.0.0.11:8200"), addresses(VaultRouting.candidates(mixed, 1, false)));
    }

    @Test
    void 활성_클러스터만_토큰을_받고_응답_시간이_같으면_앞_주소를_고른다() {
        FakeTransport transport = new FakeTransport();
        VaultCluster cluster = new VaultCluster(settings("10.0.0.11:8200,10.0.0.12:8200"), transport, 64);
        transport.health = Map.of("10.0.0.11:8200", 200, "10.0.0.12:8200", 200);
        cluster.probe();
        cluster.loginDue();
        assertEquals(List.of("10.0.0.11:8200", "10.0.0.12:8200"), transport.logins);
        CallContext call = CallContext.background();
        cluster.issue(call, "ss-cmss-01");
        cluster.issue(call, "ss-cmss-01");
        assertEquals(List.of("10.0.0.11:8200", "10.0.0.11:8200"), transport.issued);
        var watch = cluster.watch();
        assertEquals("OK", watch.health());
        assertTrue(watch.tokens().stream().allMatch(token -> token.seconds() != null && token.seconds() > 3500));
    }

    @Test
    void 끊긴_노드도_로그인하고_연결_실패는_다음_클러스터로_넘긴다() {
        FakeTransport transport = new FakeTransport();
        VaultCluster cluster = new VaultCluster(settings("10.0.0.11:8200,10.0.0.12:8200"), transport, 64);
        transport.health = Map.of("10.0.0.11:8200", 503, "10.0.0.12:8200", 200);
        cluster.probe();
        cluster.loginDue();
        assertEquals(List.of("10.0.0.11:8200", "10.0.0.12:8200"), transport.logins);
        assertEquals("OK", cluster.watch().health());

        transport.health = Map.of("10.0.0.11:8200", 200, "10.0.0.12:8200", 200);
        cluster.probe();
        transport.failAddress = "10.0.0.11:8200";
        cluster.issue(CallContext.background(), "ss-cmss-01");
        assertEquals(List.of("10.0.0.12:8200"), transport.issued);
        assertEquals("DOWN", cluster.watch().nodes().stream().filter(node -> node.address().equals("10.0.0.11:8200")).findFirst().orElseThrow().role());

        VaultCluster sealed = new VaultCluster(settings("10.0.0.13:8200"), transport, 64);
        transport.health = Map.of("10.0.0.13:8200", 503);
        sealed.probe();
        assertEquals("SEALED", sealed.watch().nodes().getFirst().role());
        assertEquals("FAILED", sealed.watch().health());
    }

    @Test
    void 봉인은_SEALED_타임아웃은_LNGTIME_단절은_DOWN_이다() {
        FakeTransport transport = new FakeTransport();
        VaultCluster cluster = new VaultCluster(settings("10.0.0.11:8200,10.0.0.12:8200,10.0.0.13:8200"), transport, 64);
        transport.health = Map.of("10.0.0.11:8200", 503);
        transport.healthFailure = Map.of(
                "10.0.0.12:8200", new HttpTimeoutException("timed out"),
                "10.0.0.13:8200", new ConnectException("Connection refused")
        );
        cluster.probe();
        var roles = cluster.watch().nodes();
        assertEquals("SEALED", roles.get(0).role());
        assertEquals("LNGTIME", roles.get(1).role());
        assertEquals("DOWN", roles.get(2).role());
    }

    @Test
    void 성능_대기는_읽고_대기_노드는_읽지_않는다() {
        FakeTransport transport = new FakeTransport();
        VaultCluster cluster = new VaultCluster(settings("10.0.0.11:8200,10.0.0.12:8200"), transport, 64);
        transport.health = Map.of("10.0.0.11:8200", 429, "10.0.0.12:8200", 473);
        cluster.probe();
        cluster.loginDue();
        ObjectNode fields = cluster.read(CallContext.background(), "mariadb-db");
        assertEquals(Jsons.object("{\"id\":\"db-user\",\"pw\":\"db-pass\"}"), fields);
        assertEquals(List.of("10.0.0.12:8200"), transport.reads);
        assertEquals(List.of("10.0.0.11:8200", "10.0.0.12:8200"), transport.logins);
    }

    @Test
    void 목록은_성능_대기자도_읽고_쓰기는_활성_주소만_쓴다() {
        FakeTransport transport = new FakeTransport();
        VaultCluster cluster = new VaultCluster(settings("10.0.0.11:8200,10.0.0.12:8200"), transport, 64);
        transport.health = Map.of("10.0.0.11:8200", 200, "10.0.0.12:8200", 473);
        cluster.probe();
        cluster.loginDue();
        ObjectNode fields = Jsons.object("{\"id\":\"db-user\",\"pw\":\"db-pass\"}");
        cluster.create(CallContext.background(), "mariadb-db", fields);
        cluster.update(CallContext.background(), "mariadb-db", fields);
        cluster.delete(CallContext.background(), "mariadb-db");
        List<String> listed = cluster.list(CallContext.background());
        assertEquals(List.of("10.0.0.11:8200"), transport.created);
        assertEquals(List.of("10.0.0.11:8200"), transport.updated);
        assertEquals(List.of("10.0.0.11:8200"), transport.deleted);
        assertEquals(List.of("10.0.0.12:8200"), transport.listed);
        assertEquals(List.of("mariadb-db"), listed);
    }

    @Test
    void 둘_다_활성이면_헬스_응답이_짧은_쪽을_먼저_고르고_캐시_토큰만_쓴다() {
        FakeTransport transport = new FakeTransport();
        VaultCluster cluster = new VaultCluster(settings("10.0.0.11:8200,10.0.0.12:8200"), transport, 64);
        transport.health = Map.of("10.0.0.11:8200", 200, "10.0.0.12:8200", 200);
        transport.healthDelayMs = Map.of("10.0.0.11:8200", 40L, "10.0.0.12:8200", 5L);
        cluster.probe();
        cluster.loginDue();
        List<String> before = List.copyOf(transport.logins);
        cluster.read(CallContext.background(), "mariadb-db");
        assertEquals(before, transport.logins);
        assertEquals(List.of("10.0.0.12:8200"), transport.reads);
    }

    @Test
    void 서명은_활성_노드의_캐시_토큰만_쓰고_로그인하지_않는다() {
        FakeTransport transport = new FakeTransport();
        VaultCluster cluster = new VaultCluster(settings("10.0.0.11:8200,10.0.0.12:8200"), transport, 64);
        transport.health = Map.of("10.0.0.11:8200", 200, "10.0.0.12:8200", 200);
        transport.healthDelayMs = Map.of("10.0.0.11:8200", 30L, "10.0.0.12:8200", 5L);
        cluster.probe();
        cluster.loginDue();
        List<String> before = List.copyOf(transport.logins);
        String signed = cluster.sign(CallContext.background(), "ssh-ed25519 AAAA", "ems", "ssh", "ems-ssh");
        assertEquals("ssh-ed25519-cert-v01@openssh.com AAAA", signed);
        assertEquals(before, transport.logins);
        assertEquals(List.of("10.0.0.12:8200"), transport.signed);
    }

    @Test
    void 토큰이_없으면_로그인하지_않고_실패한다() {
        FakeTransport transport = new FakeTransport();
        VaultCluster cluster = new VaultCluster(settings("10.0.0.11:8200"), transport, 64);
        transport.health = Map.of("10.0.0.11:8200", 200);
        cluster.probe();
        assertThrows(VaultLoginException.class, () -> cluster.read(CallContext.background(), "mariadb-db"));
        assertEquals(List.of(), transport.logins);
        assertEquals("ACTIVE", cluster.watch().nodes().getFirst().role());
    }

    @Test
    void 헬스상_다운이어도_로그인_주기는_시도하고_역할은_그대로다() {
        FakeTransport transport = new FakeTransport();
        VaultCluster cluster = new VaultCluster(settings("10.0.0.13:8200"), transport, 64);
        transport.healthFailure = Map.of("10.0.0.13:8200", new ConnectException("Connection refused"));
        cluster.probe();
        assertEquals("DOWN", cluster.watch().nodes().getFirst().role());
        cluster.loginDue();
        assertEquals(List.of("10.0.0.13:8200"), transport.logins);
        assertEquals("DOWN", cluster.watch().nodes().getFirst().role());
    }

    @Test
    void 활성_클러스터가_없으면_발급하지_않는다() {
        FakeTransport transport = new FakeTransport();
        VaultCluster cluster = new VaultCluster(settings("10.0.0.11:8200,10.0.0.12:8200"), transport, 64);
        transport.health = Map.of("10.0.0.11:8200", 503, "10.0.0.12:8200", 429);
        cluster.probe();
        assertEquals("FAILED", cluster.watch().health());
        assertThrows(VaultLoginException.class, () -> cluster.issue(CallContext.background(), "ss-cmss-01"));
    }

    private static List<String> addresses(List<VaultEndpoint> nodes) {
        return nodes.stream().map(VaultEndpoint::address).toList();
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

    private static final class FakeTransport implements VaultTransport {
        final List<String> logins = new ArrayList<>();
        final List<String> issued = new ArrayList<>();
        final List<String> reads = new ArrayList<>();
        final List<String> signed = new ArrayList<>();
        final List<String> listed = new ArrayList<>();
        final List<String> created = new ArrayList<>();
        final List<String> updated = new ArrayList<>();
        final List<String> deleted = new ArrayList<>();
        Map<String, Integer> health = Map.of();
        Map<String, Long> healthDelayMs = Map.of();
        Map<String, Throwable> healthFailure = Map.of();
        String failAddress;

        @Override
        public VaultToken login(CallContext call, String address) {
            logins.add(address);
            return VaultToken.parse("{\"auth\":{\"client_token\":\"token-" + address + "\",\"lease_duration\":3600}}");
        }

        @Override
        public ObjectNode read(CallContext call, VaultToken token, String kvPath, String address) {
            if (address.equals(failAddress)) {
                throw disconnected();
            }
            reads.add(address);
            return Jsons.object("{\"id\":\"db-user\",\"pw\":\"db-pass\"}");
        }

        @Override
        public List<String> list(CallContext call, VaultToken token, String address) {
            listed.add(address);
            return List.of("mariadb-db");
        }

        @Override
        public void create(CallContext call, VaultToken token, String kvPath, ObjectNode data, String address) {
            created.add(address);
        }

        @Override
        public void update(CallContext call, VaultToken token, String kvPath, ObjectNode data, String address) {
            updated.add(address);
        }

        @Override
        public void delete(CallContext call, VaultToken token, String kvPath, String address) {
            deleted.add(address);
        }

        @Override
        public String sign(CallContext call, VaultToken token, String publicKey, String principal, String mount, String role, String address) {
            if (address.equals(failAddress)) {
                throw disconnected();
            }
            signed.add(address);
            return "ssh-ed25519-cert-v01@openssh.com AAAA";
        }

        @Override
        public IssuedCertificate issue(CallContext call, VaultToken token, String commonName, String address) {
            if (address.equals(failAddress)) {
                throw disconnected();
            }
            issued.add(address);
            return new IssuedCertificate(
                    "-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----",
                    "-----BEGIN PRIVATE KEY-----\nMIIB\n-----END PRIVATE KEY-----"
            );
        }

        @Override
        public int health(CallContext call, String address) {
            long wait = healthDelayMs.getOrDefault(address, 0L);
            if (wait > 0) {
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new VaultLoginException("Vault에 연결하지 못했습니다", e);
                }
            }
            Throwable cause = healthFailure.get(address);
            if (cause != null) {
                throw new VaultLoginException("Vault에 연결하지 못했습니다", cause);
            }
            Integer status = health.get(address);
            if (status == null) {
                throw new VaultLoginException("Vault에 연결하지 못했습니다", new ConnectException("refused"));
            }
            return status;
        }

        private static VaultLoginException disconnected() {
            return new VaultLoginException("Vault에 연결하지 못했습니다", new ConnectException("refused"));
        }
    }
}
