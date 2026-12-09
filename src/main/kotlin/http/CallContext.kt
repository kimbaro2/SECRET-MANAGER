package kr.co.http

import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** 한 번의 클라이언트 요청 또는 스케줄러 실행. Vault 호출은 이 값을 그대로 받는다. */
data class CallContext(val requestId: String, val clientIp: String) {
    private val announced = AtomicBoolean(false)

    /** 클라이언트 요청이 Vault 호출로 이어질 때, 첫 Vault 호출 직전에 한 번만 수신 줄을 남긴다. */
    var onVault: (() -> Unit)? = null

    fun announceVault() {
        val action = onVault ?: return
        if (announced.compareAndSet(false, true)) action()
    }

    companion object {
        const val HEADER = "X-Request-Id"

        fun background(): CallContext = CallContext(UUID.randomUUID().toString(), "-")

        fun fromHeader(header: String?, clientIp: String): CallContext {
            val remote = clientIp.ifBlank { "-" }
            val id = header?.trim()?.takeIf { isUuid(it) } ?: UUID.randomUUID().toString()
            return CallContext(id, remote)
        }

        fun isUuid(value: String): Boolean = try {
            UUID.fromString(value).toString().equals(value, ignoreCase = true)
        } catch (e: IllegalArgumentException) {
            false
        }
    }
}
