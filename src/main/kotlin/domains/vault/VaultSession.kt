package kr.co.domains.vault

import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import kr.co.http.CallContext
import kr.co.http.HttpTrace
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory

class VaultSession(
    private val renewBefore: Duration = Duration.ofSeconds(60),
    private val retryAfter: Duration = Duration.ofSeconds(60),
    private val label: String = "",
    private val issue: suspend (CallContext) -> VaultToken,
) {
    private val state = AtomicReference<VaultToken?>(null)
    private val gate = Mutex()

    fun token(): String? = state.get()?.value()

    fun current(): VaultToken? = state.get()

    /** 메모리에 둔 토큰의 남은 초. 토큰이 없으면 null. 값은 반환하지 않는다. */
    fun remainingSeconds(now: Instant = Instant.now()): Long? {
        val current = state.get() ?: return null
        val seconds = Duration.between(now, current.expiresAt).seconds
        return if (seconds < 0) 0 else seconds
    }

    fun needsLogin(now: Instant = Instant.now()): Boolean {
        val current = state.get() ?: return true
        return !current.expiresAt.isAfter(now.plus(renewBefore))
    }

    suspend fun login(now: Instant = Instant.now(), call: CallContext = CallContext.background()) {
        try {
            val token = issue(call)
            gate.withLock { state.set(token) }
            val seconds = Duration.between(now, token.expiresAt).seconds
            HttpTrace.within(call) {
                if (label.isEmpty()) {
                    log.info("Vault 로그인에 성공했습니다. 만료까지 {}초", seconds)
                } else {
                    log.info("Vault 로그인에 성공했습니다. {} 만료까지 {}초", label, seconds)
                }
            }
        } catch (e: VaultLoginException) {
            HttpTrace.within(call) {
                if (label.isEmpty()) {
                    log.warn("Vault 로그인에 실패했습니다. {}. {}초 뒤 다시 시도합니다", e.outcome(), retryAfter.seconds)
                } else {
                    log.warn("Vault 로그인에 실패했습니다. {} {}. {}초 뒤 다시 시도합니다", label, e.outcome(), retryAfter.seconds)
                }
            }
        }
    }

    override fun toString(): String = "VaultSession"

    companion object {
        val CHECK_INTERVAL: Duration = Duration.ofMinutes(1)
        private val log = LoggerFactory.getLogger(VaultSession::class.java)
    }
}
