package kr.co.domains.vault

enum class VaultNodeRole {
    UNKNOWN,
    ACTIVE,
    PERF,
    STANDBY,
    SEALED,
    DOWN,
    LNGTIME,
    ;

    fun label(): String = when (this) {
        UNKNOWN -> "UNKNOWN"
        ACTIVE -> "ACTIVE"
        PERF -> "PERF"
        STANDBY -> "STANDBY"
        SEALED -> "SEALED"
        DOWN -> "DOWN"
        LNGTIME -> "LNGTIME"
    }

    /** 발급과 쓰기는 active 만. 아직 헬스 전이면 한 번은 시도한다. */
    fun acceptsWrite(): Boolean = this == ACTIVE || this == UNKNOWN

    companion object {
        fun fromStatus(status: Int): VaultNodeRole = when (status) {
            200 -> ACTIVE
            473 -> PERF
            429 -> STANDBY
            503 -> SEALED
            else -> DOWN
        }

        /** 상태 코드를 받지 못한 경우. 타임아웃은 LNGTIME, 그 외 단절은 DOWN. */
        fun fromFailure(error: Throwable): VaultNodeRole {
            var current: Throwable? = error
            while (current != null) {
                if (current is java.net.http.HttpTimeoutException || current is java.net.SocketTimeoutException) {
                    return LNGTIME
                }
                current = current.cause
            }
            return DOWN
        }
    }
}

data class VaultEndpoint(
    val address: String,
    val role: VaultNodeRole,
    val inFlight: Int,
    val max: Int,
    val healthMs: Long = Long.MAX_VALUE,
)

object VaultRouting {
    /** 풀 최대를 주소 수로 나눈다. 앞 주소가 나머지를 가진다. */
    fun shares(poolMax: Int, count: Int): List<Int> {
        if (count <= 0 || poolMax <= 0) return List(count.coerceAtLeast(0)) { 0 }
        val base = poolMax / count
        val extra = poolMax % count
        return List(count) { index -> base + if (index < extra) 1 else 0 }
    }

    /**
     * 쓰기는 active, 읽기는 active 와 performance standby.
     * 후보가 둘 다 active 이면 헬스 응답이 짧은 쪽을 앞에 둔다. 같으면 주소 순서를 유지한다.
     * 그 외에는 커서부터 한 바퀴 돌리고, 몫을 다 쓴 노드는 빠진다.
     */
    fun candidates(nodes: List<VaultEndpoint>, cursor: Int, write: Boolean): List<VaultEndpoint> {
        val usable = nodes.filter { node ->
            val allowed = if (write) node.role.acceptsWrite() else node.role.acceptsWrite() || node.role == VaultNodeRole.PERF
            allowed && node.inFlight < node.max
        }
        if (usable.isEmpty()) return emptyList()
        if (usable.size >= 2 && usable.all { it.role == VaultNodeRole.ACTIVE }) {
            return usable.sortedWith(compareBy<VaultEndpoint> { it.healthMs }.thenBy { it.address })
        }
        val start = Math.floorMod(cursor, usable.size)
        return List(usable.size) { offset -> usable[(start + offset) % usable.size] }
    }
}
