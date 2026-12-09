package kr.co.schedule

import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kr.co.http.CallContext
import org.slf4j.LoggerFactory

/** Vault 목록으로 메모리를 맞춘다. 토큰은 캐시에서 읽는다. */
class VaultKvSchedule(
    private val interval: Duration,
    private val refreshKv: suspend (CallContext) -> Unit,
) {
    fun start(scope: CoroutineScope): Job =
        scope.scheduleLoop(interval, log, "KV 메모리 저장에 실패했습니다", refreshKv)

    companion object {
        const val NAME = "schedule.vault_kv"
        private val log = LoggerFactory.getLogger(VaultKvSchedule::class.java)
    }
}
