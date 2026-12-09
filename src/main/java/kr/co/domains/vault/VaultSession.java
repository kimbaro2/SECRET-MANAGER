package kr.co.domains.vault;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import kr.co.http.CallContext;
import kr.co.http.HttpTrace;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class VaultSession {
    public static final Duration CHECK_INTERVAL = Duration.ofMinutes(1);
    private static final Logger log = LoggerFactory.getLogger(VaultSession.class);

    @FunctionalInterface
    public interface Issue {
        VaultToken issue(CallContext call);
    }

    private final Duration renewBefore;
    private final Duration retryAfter;
    private final String label;
    private final Issue issue;
    private final AtomicReference<VaultToken> state = new AtomicReference<>();
    private final ReentrantLock gate = new ReentrantLock();

    public VaultSession(Issue issue) {
        this(Duration.ofSeconds(60), Duration.ofSeconds(60), "", issue);
    }

    public VaultSession(Duration renewBefore, Duration retryAfter, String label, Issue issue) {
        this.renewBefore = renewBefore;
        this.retryAfter = retryAfter;
        this.label = label;
        this.issue = issue;
    }

    public String token() {
        VaultToken current = state.get();
        return current == null ? null : current.value();
    }

    public VaultToken current() {
        return state.get();
    }

    /** 메모리에 둔 토큰의 남은 초. 토큰이 없으면 null. 값은 반환하지 않는다. */
    public Long remainingSeconds() {
        return remainingSeconds(Instant.now());
    }

    public Long remainingSeconds(Instant now) {
        VaultToken current = state.get();
        if (current == null) {
            return null;
        }
        long seconds = Duration.between(now, current.expiresAt()).getSeconds();
        return seconds < 0 ? 0 : seconds;
    }

    public boolean needsLogin() {
        return needsLogin(Instant.now());
    }

    public boolean needsLogin(Instant now) {
        VaultToken current = state.get();
        if (current == null) {
            return true;
        }
        return !current.expiresAt().isAfter(now.plus(renewBefore));
    }

    public void login() {
        login(Instant.now(), CallContext.background());
    }

    public void login(Instant now) {
        login(now, CallContext.background());
    }

    public void login(CallContext call) {
        login(Instant.now(), call);
    }

    public void login(Instant now, CallContext call) {
        try {
            VaultToken token = issue.issue(call);
            gate.lock();
            try {
                state.set(token);
            } finally {
                gate.unlock();
            }
            long seconds = Duration.between(now, token.expiresAt()).getSeconds();
            HttpTrace.within(call, () -> {
                if (label.isEmpty()) {
                    log.info("Vault 로그인에 성공했습니다. 만료까지 {}초", seconds);
                } else {
                    log.info("Vault 로그인에 성공했습니다. {} 만료까지 {}초", label, seconds);
                }
            });
        } catch (VaultLoginException e) {
            HttpTrace.within(call, () -> {
                if (label.isEmpty()) {
                    log.warn("Vault 로그인에 실패했습니다. {}. {}초 뒤 다시 시도합니다", e.outcome(), retryAfter.getSeconds());
                } else {
                    log.warn("Vault 로그인에 실패했습니다. {} {}. {}초 뒤 다시 시도합니다", label, e.outcome(), retryAfter.getSeconds());
                }
            });
        }
    }

    @Override
    public String toString() {
        return "VaultSession";
    }
}
