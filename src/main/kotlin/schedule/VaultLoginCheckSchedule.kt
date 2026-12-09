package kr.co.schedule

import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kr.co.http.CallContext
import org.slf4j.LoggerFactory

/** 토큰 남은 시간과 갱신 임계치는 여기서만 판단한다. */
class VaultLoginCheckSchedule(
    private val interval: Duration,
    private val maintainLogin: suspend (CallContext) -> Unit,
) {
    fun start(scope: CoroutineScope): Job =
        scope.scheduleLoop(interval, log, "Vault 로그인 확인에 실패했습니다", maintainLogin)

    companion object {
        const val NAME = "schedule.vault_login_check"
        private val log = LoggerFactory.getLogger(VaultLoginCheckSchedule::class.java)
    }
}
