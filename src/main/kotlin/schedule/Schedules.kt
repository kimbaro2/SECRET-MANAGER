package kr.co.schedule

import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kr.co.domains.vault.VaultSession
import kr.co.http.CallContext

/** 스케줄러를 등록 순서대로 시작한다. */
class Schedules(
    private val issueCertificate: suspend (CallContext) -> Unit = { _ -> },
    private val interval: Duration = VaultSession.CHECK_INTERVAL,
    private val probeHealth: suspend (CallContext) -> Unit = {},
    private val afterProbe: suspend () -> Unit = {},
    private val maintainLogin: suspend (CallContext) -> Unit,
    private val refreshKv: suspend (CallContext) -> Unit = {},
    private val refreshSsh: suspend (CallContext) -> Unit = {},
    private val sshInterval: Duration = interval,
) {
    constructor(
        session: VaultSession,
        issueCertificate: suspend (CallContext) -> Unit = { _ -> },
        interval: Duration = VaultSession.CHECK_INTERVAL,
    ) : this(
        issueCertificate = issueCertificate,
        interval = interval,
        probeHealth = {},
        afterProbe = {},
        maintainLogin = { call ->
            if (session.needsLogin()) session.login(call = call)
        },
    )

    fun start(scope: CoroutineScope, health: SchedulerHealth = SchedulerHealth()): SchedulerHealth {
        health.track(HEALTH, VaultHealthSchedule(interval, probeHealth, afterProbe).start(scope))
        health.track(ISSUE_CERT, VaultCertCheckSchedule(interval, issueCertificate).start(scope))
        health.track(LOGIN, VaultLoginCheckSchedule(interval, maintainLogin).start(scope))
        health.track(KV, VaultKvSchedule(interval, refreshKv).start(scope))
        health.track(SSH, VaultSshSchedule(sshInterval, refreshSsh).start(scope))
        return health
    }

    companion object {
        const val HEALTH = VaultHealthSchedule.NAME
        const val ISSUE_CERT = VaultCertCheckSchedule.NAME
        const val LOGIN = VaultLoginCheckSchedule.NAME
        const val KV = VaultKvSchedule.NAME
        const val SSH = VaultSshSchedule.NAME
    }
}
