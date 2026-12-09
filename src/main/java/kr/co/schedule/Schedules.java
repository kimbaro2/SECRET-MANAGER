package kr.co.schedule;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import kr.co.domains.vault.VaultSession;
import kr.co.http.CallContext;

/** 스케줄러를 등록 순서대로 시작한다. */
public final class Schedules {
    public static final String HEALTH = VaultHealthSchedule.NAME;
    public static final String ISSUE_CERT = VaultCertCheckSchedule.NAME;
    public static final String LOGIN = VaultLoginCheckSchedule.NAME;
    public static final String KV = VaultKvSchedule.NAME;
    public static final String SSH = VaultSshSchedule.NAME;

    private final ScheduleLoop.Task issueCertificate;
    private final Duration interval;
    private final ScheduleLoop.Task probeHealth;
    private final Runnable afterProbe;
    private final ScheduleLoop.Task maintainLogin;
    private final ScheduleLoop.Task refreshKv;
    private final ScheduleLoop.Task refreshSsh;
    private final Duration sshInterval;

    public Schedules(VaultSession session, Duration interval) {
        this(call -> { }, interval, call -> { }, () -> { }, call -> {
            if (session.needsLogin()) {
                session.login(call);
            }
        }, call -> { }, call -> { }, interval);
    }

    public Schedules(VaultSession session, ScheduleLoop.Task issueCertificate, Duration interval) {
        this(issueCertificate, interval, call -> { }, () -> { }, call -> {
            if (session.needsLogin()) {
                session.login(call);
            }
        }, call -> { }, call -> { }, interval);
    }

    public Schedules(
            ScheduleLoop.Task issueCertificate,
            Duration interval,
            ScheduleLoop.Task probeHealth,
            Runnable afterProbe,
            ScheduleLoop.Task maintainLogin,
            ScheduleLoop.Task refreshKv,
            ScheduleLoop.Task refreshSsh,
            Duration sshInterval
    ) {
        this.issueCertificate = issueCertificate;
        this.interval = interval;
        this.probeHealth = probeHealth;
        this.afterProbe = afterProbe;
        this.maintainLogin = maintainLogin;
        this.refreshKv = refreshKv;
        this.refreshSsh = refreshSsh;
        this.sshInterval = sshInterval;
    }

    public SchedulerHealth start(ExecutorService executor) {
        return start(executor, new SchedulerHealth());
    }

    public SchedulerHealth start(ExecutorService executor, SchedulerHealth health) {
        health.track(HEALTH, VaultHealthSchedule.start(executor, interval, probeHealth, afterProbe));
        health.track(ISSUE_CERT, VaultCertCheckSchedule.start(executor, interval, issueCertificate));
        health.track(LOGIN, VaultLoginCheckSchedule.start(executor, interval, maintainLogin));
        health.track(KV, VaultKvSchedule.start(executor, interval, refreshKv));
        health.track(SSH, VaultSshSchedule.start(executor, sshInterval, refreshSsh));
        return health;
    }
}
