package kr.co.schedule

import kr.co.domains.vault.VaultNodeReport

/**
 * 기동 시와, 노드 역할·스케줄러 생존·힙·인증서 남은 일수·토큰 남은 시간이 바뀔 때 남기는 상태 블록.
 * CPU 와 Vault 풀의 사용 중 연결 수만 바뀐 경우에는 다시 남기지 않는다.
 */
data class StatusSnapshot(
    val ioLive: Int,
    val ioSize: Int,
    val heapUsedMb: Long,
    val heapMaxMb: Long,
    val cpuPercent: Int?,
    val schedules: List<Pair<String, Boolean>>,
    val certDays: Long?,
    val tokenRemainingSeconds: Long? = null,
    val vaultLive: Int = ioLive,
    val vaultSize: Int = ioSize,
    val nodes: List<VaultNodeReport> = emptyList(),
    val tokenLifetimes: List<Pair<String, Long?>> = emptyList(),
    val vaultHealth: String? = null,
    val sshCached: Int = 0,
    val sshTargets: Int = 0,
) {
    fun changedFrom(previous: StatusSnapshot): Boolean {
        val runtime = RuntimeReport(ioLive, ioSize, heapUsedMb, heapMaxMb)
        val before = RuntimeReport(previous.ioLive, previous.ioSize, previous.heapUsedMb, previous.heapMaxMb)
        return runtime.changedFrom(before) ||
            schedules != previous.schedules ||
            certDays != previous.certDays ||
            tokenRemainingChanged(previous.tokenRemainingSeconds, tokenRemainingSeconds) ||
            tokensChanged(previous.tokenLifetimes, tokenLifetimes) ||
            nodesChanged(previous.nodes, nodes) ||
            vaultHealth != previous.vaultHealth ||
            sshCached != previous.sshCached ||
            sshTargets != previous.sshTargets
    }

    fun text(): String = buildString {
        appendLine("WITCOM SECRET MANAGER")
        appendLine("- HTTP INBOUND POOL [$ioLive/$ioSize]")
        appendLine("- VAULT SERVICE POOL [$vaultLive/$vaultSize]")
        if (nodes.isNotEmpty()) {
            appendLine("- VAULT NODES ${nodes.joinToString(" ") { node -> "[${node.address} ${node.role} ${node.used}/${node.max}]" }}")
        }
        appendLine("- HMEM [${heapUsedMb}MB/${heapMaxMb}MB]")
        appendLine("- USED CPU [${cpuPercent?.let { "$it%" } ?: "-"}]")
        schedules.forEach { (name, alive) ->
            appendLine("- $name [${scheduleState(name, alive)}]")
        }
        val lifetime = if (certDays == null) "[-]" else "[$certDays] DAYS"
        appendLine("- SECRET ZERO CERT LIFETIME $lifetime")
        if (sshTargets > 0) {
            appendLine("- VAULT TOKEN LIFETIME ${tokenText()}")
            append("- SSH CACHE [$sshCached/$sshTargets]")
        } else {
            append("- VAULT TOKEN LIFETIME ${tokenText()}")
        }
    }

    private fun scheduleState(name: String, alive: Boolean): String {
        if (!alive) return "FAILED"
        if (name == Schedules.HEALTH && vaultHealth != null) return vaultHealth
        return "OK"
    }

    private fun tokenText(): String {
        if (tokenLifetimes.isEmpty()) {
            return if (tokenRemainingSeconds == null) "[-]" else "[$tokenRemainingSeconds] SECONDS"
        }
        if (tokenLifetimes.size == 1) {
            val seconds = tokenLifetimes[0].second
            return if (seconds == null) "[-]" else "[$seconds] SECONDS"
        }
        return tokenLifetimes.joinToString(" ") { (address, seconds) ->
            if (seconds == null) "[$address -]" else "[$address ${seconds}s]"
        }
    }

    private fun tokensChanged(before: List<Pair<String, Long?>>, after: List<Pair<String, Long?>>): Boolean {
        if (before.size != after.size) return before.isNotEmpty() || after.isNotEmpty()
        return before.zip(after).any { (left, right) ->
            left.first != right.first || tokenRemainingChanged(left.second, right.second)
        }
    }

    private fun nodesChanged(before: List<VaultNodeReport>, after: List<VaultNodeReport>): Boolean {
        if (before.size != after.size) return true
        return before.zip(after).any { (left, right) ->
            left.address != right.address || left.role != right.role || left.max != right.max
        }
    }

    private fun tokenRemainingChanged(before: Long?, after: Long?): Boolean {
        if (before == null || after == null) return before != after
        return kotlin.math.abs(before - after) >= TOKEN_STEP_SECONDS
    }

    private companion object {
        const val TOKEN_STEP_SECONDS = 60L
    }
}
