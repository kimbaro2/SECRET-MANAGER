package kr.co.schedule

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kr.co.domains.vault.VaultWatch
import org.slf4j.LoggerFactory

/**
 * 시작 때 한 번 남긴다.
 * 이후 노드 역할이 바뀌면 헬스 확인 직후에 다시 남긴다.
 * 스레드, 힙, 스케줄러 생존, 인증서 남은 일수, 토큰 남은 시간도 1초 표본에서 바뀌면 남긴다.
 * 연결 수만 바뀐 경우에는 남기지 않는다.
 */
class RuntimeWatch(
    private val health: SchedulerHealth,
    private val certLifetimeDays: () -> Long?,
    private val tokenRemainingSeconds: () -> Long? = { null },
    private val vaultWatch: () -> VaultWatch? = { null },
    private val sshCache: () -> Pair<Int, Int> = { 0 to 0 },
) {
    private val log = LoggerFactory.getLogger(RuntimeWatch::class.java)
    private val gate = Mutex()
    private var current: StatusSnapshot? = null

    fun start(scope: CoroutineScope) {
        scope.launch {
            gate.withLock {
                val first = capture()
                current = first
                log.info(first.text())
            }
            while (isActive) {
                delay(SAMPLE_INTERVAL_MILLIS)
                publish()
            }
        }
    }

    /** 노드 역할이 바뀌었으면 상태 블록을 바로 남긴다. 헬스 확인 직후에 호출한다. */
    suspend fun publish() {
        gate.withLock {
            val previous = current ?: return@withLock
            val next = capture()
            if (next.changedFrom(previous)) {
                log.info(next.text())
                current = next
            }
        }
    }

    private fun capture(): StatusSnapshot {
        val runtime = RuntimeReport.capture()
        val watch = try {
            vaultWatch()
        } catch (e: Exception) {
            null
        }
        val ssh = try {
            sshCache()
        } catch (e: Exception) {
            0 to 0
        }
        return StatusSnapshot(
            ioLive = runtime.ioLive,
            ioSize = runtime.ioSize,
            heapUsedMb = runtime.heapUsedMb,
            heapMaxMb = runtime.heapMaxMb,
            cpuPercent = RuntimeReport.usedCpuPercent(),
            schedules = health.states(),
            certDays = try {
                certLifetimeDays()
            } catch (e: Exception) {
                null
            },
            tokenRemainingSeconds = if (watch == null) {
                try {
                    tokenRemainingSeconds()
                } catch (e: Exception) {
                    null
                }
            } else {
                null
            },
            vaultLive = watch?.live ?: runtime.ioLive,
            vaultSize = watch?.size ?: runtime.ioSize,
            nodes = watch?.nodes ?: emptyList(),
            tokenLifetimes = watch?.tokens ?: emptyList(),
            vaultHealth = watch?.health,
            sshCached = ssh.first,
            sshTargets = ssh.second,
        )
    }

    private companion object {
        const val SAMPLE_INTERVAL_MILLIS = 1_000L
    }
}
