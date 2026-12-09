package kr.co.schedule

import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kr.co.http.CallContext
import org.slf4j.LoggerFactory

/** Secret Zero 재발급 시점만 본다. 토큰은 캐시에서 읽는다. */
class VaultCertCheckSchedule(
    private val interval: Duration,
    private val issueCertificate: suspend (CallContext) -> Unit,
) {
    fun start(scope: CoroutineScope): Job =
        scope.scheduleLoop(interval, log, "Secret Zero 재발급 확인에 실패했습니다", issueCertificate)

    companion object {
        const val NAME = "schedule.vault_cert_check"
        private val log = LoggerFactory.getLogger(VaultCertCheckSchedule::class.java)
    }
}
