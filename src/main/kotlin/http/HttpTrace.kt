package kr.co.http

import org.slf4j.LoggerFactory
import org.slf4j.MDC

object HttpTrace {
    const val ACCESS_LOGGER = "kr.co.http.AccessLog"
    const val VAULT_LOGGER = "kr.co.domains.vault.VaultHttp"

    fun clientLine(method: String, path: String, clientIp: String, status: String, elapsedMs: Long): String =
        "HTTP $method $path clientIp=$clientIp status=$status elapsedMs=$elapsedMs"

    /** Vault 호출이 이어지는 요청에서만 쓴다. 상태와 소요 시간은 응답 줄이 남긴다. */
    fun clientReceivedLine(method: String, path: String, clientIp: String): String =
        "HTTP $method $path clientIp=$clientIp received"

    fun vaultLine(method: String, path: String, server: String, status: Int?, elapsedMs: Long): String =
        if (status == null) {
            "HTTP $method $path server=$server elapsedMs=$elapsedMs error=connect"
        } else {
            "HTTP $method $path server=$server status=$status elapsedMs=$elapsedMs"
        }

    fun info(loggerName: String, call: CallContext, message: String) {
        val log = LoggerFactory.getLogger(loggerName)
        within(call) { log.info(message) }
    }

    /** 이 블록 안의 로그 한 줄에 요청 ID 와 클라이언트 주소를 붙인다. 끝나면 지운다. */
    inline fun <T> within(call: CallContext, block: () -> T): T {
        MDC.put("requestId", call.requestId)
        MDC.put("clientIp", call.clientIp)
        try {
            return block()
        } finally {
            MDC.remove("requestId")
            MDC.remove("clientIp")
        }
    }
}
