package kr.co;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import kr.co.domains.vault.VaultNodeReport;
import kr.co.schedule.RuntimeReport;
import kr.co.schedule.SchedulerHealth;
import kr.co.schedule.Schedules;
import kr.co.schedule.StatusSnapshot;
import org.junit.jupiter.api.Test;

class RuntimeReportTest {
    @Test
    void 상태_블록에_풀과_스케줄러와_인증서_일수가_들어간다() {
        StatusSnapshot snapshot = new StatusSnapshot(
                3,
                64,
                29,
                8044,
                12,
                List.of(new SchedulerHealth.State(Schedules.ISSUE_CERT, true), new SchedulerHealth.State(Schedules.LOGIN, false)),
                357L,
                3600L
        );
        assertEquals("""
                WITCOM SECRET MANAGER
                - HTTP INBOUND POOL [3/64]
                - VAULT SERVICE POOL [3/64]
                - HMEM [29MB/8044MB]
                - USED CPU [12%]
                - schedule.vault_cert_check [OK]
                - schedule.vault_login_check [FAILED]
                - SECRET ZERO CERT LIFETIME [357] DAYS
                - VAULT TOKEN LIFETIME [3600] SECONDS\
                """.replace("\r\n", "\n"), snapshot.text().replace("\r\n", "\n"));
    }

    @Test
    void 클러스터가_둘이면_노드와_토큰_수명을_주소별로_남긴다() {
        List<VaultNodeReport> nodes = List.of(
                new VaultNodeReport("10.0.0.11:8200", "ACTIVE", 3, 32),
                new VaultNodeReport("10.0.0.12:8200", "DOWN", 0, 32)
        );
        StatusSnapshot snapshot = new StatusSnapshot(
                6,
                64,
                27,
                8044,
                0,
                List.of(
                        new SchedulerHealth.State(Schedules.HEALTH, true),
                        new SchedulerHealth.State(Schedules.ISSUE_CERT, true),
                        new SchedulerHealth.State(Schedules.LOGIN, true),
                        new SchedulerHealth.State(Schedules.KV, true),
                        new SchedulerHealth.State(Schedules.SSH, true)
                ),
                357L,
                null,
                6,
                64,
                nodes,
                List.of(
                        new kr.co.domains.vault.TokenLifetime("10.0.0.11:8200", 3364L),
                        new kr.co.domains.vault.TokenLifetime("10.0.0.12:8200", null)
                ),
                "OK",
                4,
                4
        );
        assertEquals("""
                WITCOM SECRET MANAGER
                - HTTP INBOUND POOL [6/64]
                - VAULT SERVICE POOL [6/64]
                - VAULT NODES [10.0.0.11:8200 ACTIVE 3/32] [10.0.0.12:8200 DOWN 0/32]
                - HMEM [27MB/8044MB]
                - USED CPU [0%]
                - schedule.vault_health [OK]
                - schedule.vault_cert_check [OK]
                - schedule.vault_login_check [OK]
                - schedule.vault_kv [OK]
                - schedule.vault_ssh [OK]
                - SECRET ZERO CERT LIFETIME [357] DAYS
                - VAULT TOKEN LIFETIME [10.0.0.11:8200 3364s] [10.0.0.12:8200 -]
                - SSH CACHE [4/4]\
                """.replace("\r\n", "\n"), snapshot.text());
        assertFalse(snapshot.changedFrom(snapshot.withVaultLive(1, nodes.stream().map(node -> new VaultNodeReport(node.address(), node.role(), 1, node.max())).toList())));
        assertTrue(snapshot.changedFrom(snapshot.withVaultHealth("FAILED")));
        assertTrue(snapshot.changedFrom(snapshot.withNodes(nodes.stream().map(node -> new VaultNodeReport(node.address(), "STANDBY", node.used(), node.max())).toList())));
        StatusSnapshot sealed = snapshot.withNodes(List.of(
                new VaultNodeReport("127.0.0.1:8200", "SEALED", 0, 32),
                new VaultNodeReport("127.0.0.1:8210", "SEALED", 0, 32)
        )).withVaultHealth("FAILED");
        assertFalse(sealed.changedFrom(sealed.withNodes(sealed.nodes().stream().map(node -> new VaultNodeReport(node.address(), node.role(), 1, node.max())).toList())));
        assertTrue(sealed.changedFrom(sealed.withNodes(List.of(
                new VaultNodeReport("127.0.0.1:8200", "ACTIVE", 0, 32),
                new VaultNodeReport("127.0.0.1:8210", "SEALED", 0, 32)
        )).withVaultHealth("OK")));
    }

    @Test
    void CPU_표본이_없으면_칸만_비운다() {
        StatusSnapshot snapshot = new StatusSnapshot(3, 64, 29, 8044, null, List.of(), null);
        assertTrue(snapshot.text().contains("- USED CPU [-]"));
        assertTrue(snapshot.text().contains("- SECRET ZERO CERT LIFETIME [-]"));
        assertTrue(snapshot.text().contains("- VAULT TOKEN LIFETIME [-]"));
    }

    @Test
    void 스케줄러_생존이나_인증서_일수가_바뀌면_다시_남긴다() {
        StatusSnapshot before = new StatusSnapshot(3, 64, 29, 8044, 1, List.of(new SchedulerHealth.State(Schedules.LOGIN, true)), 357L);
        assertFalse(before.changedFrom(before.withCpu(40)));
        assertTrue(before.changedFrom(before.withSchedules(List.of(new SchedulerHealth.State(Schedules.LOGIN, false)))));
        assertTrue(before.changedFrom(before.withCertDays(356L)));
        assertTrue(before.changedFrom(before.withTokenRemaining(3600L)));
        assertFalse(before.withTokenRemaining(3600L).changedFrom(before.withTokenRemaining(3541L)));
        assertTrue(before.withTokenRemaining(3600L).changedFrom(before.withTokenRemaining(3540L)));
    }

    @Test
    void 힙이_10MB_미만으로_움직이면_다시_남기지_않는다() {
        RuntimeReport before = new RuntimeReport(2, 64, 120, 256);
        assertFalse(new RuntimeReport(2, 64, 129, 256).changedFrom(before));
        assertTrue(new RuntimeReport(2, 64, 130, 256).changedFrom(before));
    }

    @Test
    void 살아있는_스레드_수가_바뀌면_다시_남긴다() {
        RuntimeReport before = new RuntimeReport(2, 64, 120, 256);
        assertTrue(new RuntimeReport(3, 64, 120, 256).changedFrom(before));
    }

    @Test
    void 등록한_스케줄러는_시작_순서대로_생존_상태에_들어간다() throws Exception {
        SchedulerHealth health = new SchedulerHealth();
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            Future<?> cert = executor.submit(() -> {
                Thread.sleep(60_000);
                return null;
            });
            health.track(Schedules.ISSUE_CERT, cert);
            Future<?> stopped = executor.submit(() -> {
                Thread.sleep(60_000);
                return null;
            });
            health.track(Schedules.LOGIN, stopped);
            Future<?> extra = executor.submit(() -> {
                Thread.sleep(60_000);
                return null;
            });
            health.track("schedule.extra", extra);
            stopped.cancel(true);
            assertEquals(
                    List.of(
                            new SchedulerHealth.State(Schedules.ISSUE_CERT, true),
                            new SchedulerHealth.State(Schedules.LOGIN, false),
                            new SchedulerHealth.State("schedule.extra", true)
                    ),
                    health.states()
            );
        } finally {
            executor.shutdownNow();
        }
    }
}
