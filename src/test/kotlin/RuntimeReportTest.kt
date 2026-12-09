package kr.co

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kr.co.schedule.RuntimeReport
import kr.co.schedule.SchedulerHealth
import kr.co.schedule.Schedules
import kr.co.schedule.StatusSnapshot
import kr.co.domains.vault.VaultNodeReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RuntimeReportTest {
    @Test
    fun `상태 블록에 풀과 스케줄러와 인증서 일수가 들어간다`() {
        val snapshot = StatusSnapshot(
            ioLive = 3,
            ioSize = 64,
            heapUsedMb = 29,
            heapMaxMb = 8044,
            cpuPercent = 12,
            schedules = listOf(Schedules.ISSUE_CERT to true, Schedules.LOGIN to false),
            certDays = 357,
            tokenRemainingSeconds = 3600,
        )
        assertEquals(
            """
            WITCOM SECRET MANAGER
            - HTTP INBOUND POOL [3/64]
            - VAULT SERVICE POOL [3/64]
            - HMEM [29MB/8044MB]
            - USED CPU [12%]
            - schedule.vault_cert_check [OK]
            - schedule.vault_login_check [FAILED]
            - SECRET ZERO CERT LIFETIME [357] DAYS
            - VAULT TOKEN LIFETIME [3600] SECONDS
            """.trimIndent(),
            snapshot.text(),
        )
    }

    @Test
    fun `클러스터가 둘이면 노드와 토큰 수명을 주소별로 남긴다`() {
        val snapshot = StatusSnapshot(
            ioLive = 6,
            ioSize = 64,
            heapUsedMb = 27,
            heapMaxMb = 8044,
            cpuPercent = 0,
            schedules = listOf(
                Schedules.HEALTH to true,
                Schedules.ISSUE_CERT to true,
                Schedules.LOGIN to true,
                Schedules.KV to true,
                Schedules.SSH to true,
            ),
            certDays = 357,
            sshCached = 4,
            sshTargets = 4,
            vaultLive = 6,
            vaultSize = 64,
            nodes = listOf(
                VaultNodeReport("10.0.0.11:8200", "ACTIVE", 3, 32),
                VaultNodeReport("10.0.0.12:8200", "DOWN", 0, 32),
            ),
            tokenLifetimes = listOf("10.0.0.11:8200" to 3364L, "10.0.0.12:8200" to null),
            vaultHealth = "OK",
        )
        assertEquals(
            """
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
            - SSH CACHE [4/4]
            """.trimIndent(),
            snapshot.text(),
        )
        assertFalse(snapshot.changedFrom(snapshot.copy(vaultLive = 1, nodes = snapshot.nodes.map { it.copy(used = 1) })))
        assertTrue(snapshot.changedFrom(snapshot.copy(vaultHealth = "FAILED")))
        assertTrue(snapshot.changedFrom(snapshot.copy(nodes = snapshot.nodes.map { it.copy(role = "STANDBY") })))
        val sealed = snapshot.copy(
            nodes = listOf(
                VaultNodeReport("127.0.0.1:8200", "SEALED", 0, 32),
                VaultNodeReport("127.0.0.1:8210", "SEALED", 0, 32),
            ),
            vaultHealth = "FAILED",
        )
        assertFalse(sealed.changedFrom(sealed.copy(nodes = sealed.nodes.map { it.copy(used = 1) })))
        assertTrue(sealed.changedFrom(sealed.copy(
            nodes = sealed.nodes.mapIndexed { index, node -> if (index == 0) node.copy(role = "ACTIVE") else node },
            vaultHealth = "OK",
        )))
    }

    @Test
    fun `CPU 표본이 없으면 칸만 비운다`() {
        val snapshot = StatusSnapshot(3, 64, 29, 8044, null, emptyList(), null)
        assertTrue(snapshot.text().contains("- USED CPU [-]"))
        assertTrue(snapshot.text().contains("- SECRET ZERO CERT LIFETIME [-]"))
        assertTrue(snapshot.text().contains("- VAULT TOKEN LIFETIME [-]"))
    }

    @Test
    fun `스케줄러 생존이나 인증서 일수가 바뀌면 다시 남긴다`() {
        val before = StatusSnapshot(3, 64, 29, 8044, 1, listOf(Schedules.LOGIN to true), 357)
        assertFalse(before.changedFrom(before.copy(cpuPercent = 40)))
        assertTrue(before.changedFrom(before.copy(schedules = listOf(Schedules.LOGIN to false))))
        assertTrue(before.changedFrom(before.copy(certDays = 356)))
        assertTrue(before.changedFrom(before.copy(tokenRemainingSeconds = 3600)))
        assertFalse(before.copy(tokenRemainingSeconds = 3600).changedFrom(before.copy(tokenRemainingSeconds = 3541)))
        assertTrue(before.copy(tokenRemainingSeconds = 3600).changedFrom(before.copy(tokenRemainingSeconds = 3540)))
    }

    @Test
    fun `힙이 10MB 미만으로 움직이면 다시 남기지 않는다`() {
        val before = RuntimeReport(2, 64, 120, 256)
        assertFalse(RuntimeReport(2, 64, 129, 256).changedFrom(before))
        assertTrue(RuntimeReport(2, 64, 130, 256).changedFrom(before))
    }

    @Test
    fun `살아있는 스레드 수가 바뀌면 다시 남긴다`() {
        val before = RuntimeReport(2, 64, 120, 256)
        assertTrue(RuntimeReport(3, 64, 120, 256).changedFrom(before))
    }

    @Test
    fun `등록한 스케줄러는 시작 순서대로 생존 상태에 들어간다`() = runBlocking {
        val health = SchedulerHealth()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            health.track(Schedules.ISSUE_CERT, scope.launch { delay(60_000) })
            val stopped = scope.launch { delay(60_000) }
            health.track(Schedules.LOGIN, stopped)
            health.track("schedule.extra", scope.launch { delay(60_000) })
            stopped.cancel()
            stopped.join()
            assertEquals(
                listOf(
                    Schedules.ISSUE_CERT to true,
                    Schedules.LOGIN to false,
                    "schedule.extra" to true,
                ),
                health.states(),
            )
        } finally {
            scope.cancel()
        }
    }
}
