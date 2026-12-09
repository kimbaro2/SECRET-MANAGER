package kr.co.schedule

import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kr.co.http.CallContext
import org.slf4j.LoggerFactory

/** 노드 역할과 응답 시간을 갱신한다. 요청이 갈 주소는 이 결과만 본다. */
class VaultHealthSchedule(
    private val interval: Duration,
    private val probeHealth: suspend (CallContext) -> Unit,
    private val afterProbe: suspend () -> Unit,
) {
    fun start(scope: CoroutineScope): Job = scope.scheduleLoop(interval, log, "Vault 상태 확인에 실패했습니다") { call ->
        probeHealth(call)
        afterProbe()
    }

    companion object {
        const val NAME = "schedule.vault_health"
        private val log = LoggerFactory.getLogger(VaultHealthSchedule::class.java)
    }
}
