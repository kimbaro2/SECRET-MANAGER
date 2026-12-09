package kr.co.schedule

import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kr.co.http.CallContext
import org.slf4j.LoggerFactory

/** Vault 에 서명한 SSH 인증서를 서빙 맵에 올린다. 토큰은 캐시에서 읽는다. */
class VaultSshSchedule(
    private val interval: Duration,
    private val refreshSsh: suspend (CallContext) -> Unit,
) {
    fun start(scope: CoroutineScope): Job =
        scope.scheduleLoop(interval, log, "SSH 캐시 저장에 실패했습니다", refreshSsh)

    companion object {
        const val NAME = "schedule.vault_ssh"
        private val log = LoggerFactory.getLogger(VaultSshSchedule::class.java)
    }
}
