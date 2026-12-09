package kr.co.schedule;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import kr.co.domains.adapter.SshAdapter;
import kr.co.domains.vault.VaultWatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 시작 때 한 번 남긴다.
 * 이후 노드 역할이 바뀌면 헬스 확인 직후에 다시 남긴다.
 * 스레드, 힙, 스케줄러 생존, 인증서 남은 일수, 토큰 남은 시간도 1초 표본에서 바뀌면 남긴다.
 * 연결 수만 바뀐 경우에는 남기지 않는다.
 */
public final class RuntimeWatch {
    private static final Logger log = LoggerFactory.getLogger(RuntimeWatch.class);
    private static final long SAMPLE_INTERVAL_MILLIS = 1_000L;

    private final SchedulerHealth health;
    private final Supplier<Long> certLifetimeDays;
    private final Supplier<Long> tokenRemainingSeconds;
    private final Supplier<VaultWatch> vaultWatch;
    private final Supplier<SshAdapter.CacheSize> sshCache;
    private final ReentrantLock gate = new ReentrantLock();
    private StatusSnapshot current;

    public RuntimeWatch(
            SchedulerHealth health,
            Supplier<Long> certLifetimeDays,
            Supplier<VaultWatch> vaultWatch,
            Supplier<SshAdapter.CacheSize> sshCache
    ) {
        this(health, certLifetimeDays, () -> null, vaultWatch, sshCache);
    }

    public RuntimeWatch(
            SchedulerHealth health,
            Supplier<Long> certLifetimeDays,
            Supplier<Long> tokenRemainingSeconds,
            Supplier<VaultWatch> vaultWatch,
            Supplier<SshAdapter.CacheSize> sshCache
    ) {
        this.health = health;
        this.certLifetimeDays = certLifetimeDays;
        this.tokenRemainingSeconds = tokenRemainingSeconds;
        this.vaultWatch = vaultWatch;
        this.sshCache = sshCache;
    }

    public void start(ExecutorService executor) {
        executor.submit(() -> {
            gate.lock();
            try {
                StatusSnapshot first = capture();
                current = first;
                log.info(first.text());
            } finally {
                gate.unlock();
            }
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    Thread.sleep(SAMPLE_INTERVAL_MILLIS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
                publish();
            }
            return null;
        });
    }

    /** 노드 역할이 바뀌었으면 상태 블록을 바로 남긴다. 헬스 확인 직후에 호출한다. */
    public void publish() {
        gate.lock();
        try {
            StatusSnapshot previous = current;
            if (previous == null) {
                return;
            }
            StatusSnapshot next = capture();
            if (next.changedFrom(previous)) {
                log.info(next.text());
                current = next;
            }
        } finally {
            gate.unlock();
        }
    }

    private StatusSnapshot capture() {
        RuntimeReport runtime = RuntimeReport.capture();
        VaultWatch watch;
        try {
            watch = vaultWatch.get();
        } catch (RuntimeException e) {
            watch = null;
        }
        SshAdapter.CacheSize ssh;
        try {
            ssh = sshCache.get();
        } catch (RuntimeException e) {
            ssh = new SshAdapter.CacheSize(0, 0);
        }
        Long certDays;
        try {
            certDays = certLifetimeDays.get();
        } catch (RuntimeException e) {
            certDays = null;
        }
        Long tokenRemaining = null;
        if (watch == null) {
            try {
                tokenRemaining = tokenRemainingSeconds.get();
            } catch (RuntimeException e) {
                tokenRemaining = null;
            }
        }
        List<kr.co.domains.vault.VaultNodeReport> nodes = watch == null ? List.of() : watch.nodes();
        List<kr.co.domains.vault.TokenLifetime> tokens = watch == null ? List.of() : watch.tokens();
        return new StatusSnapshot(
                runtime.ioLive(),
                runtime.ioSize(),
                runtime.heapUsedMb(),
                runtime.heapMaxMb(),
                RuntimeReport.usedCpuPercent(),
                health.states(),
                certDays,
                tokenRemaining,
                watch == null ? runtime.ioLive() : watch.live(),
                watch == null ? runtime.ioSize() : watch.size(),
                nodes,
                tokens,
                watch == null ? null : watch.health(),
                ssh.cached(),
                ssh.targets()
        );
    }
}
