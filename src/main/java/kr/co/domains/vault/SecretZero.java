package kr.co.domains.vault;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import kr.co.http.CallContext;
import kr.co.http.HttpTrace;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SecretZero {
    private static final Logger log = LoggerFactory.getLogger(SecretZero.class);

    @FunctionalInterface
    public interface Issue {
        IssuedCertificate issue(String commonName, CallContext call);
    }

    @FunctionalInterface
    public interface Reload {
        void reload();
    }

    private final VaultSettings settings;
    private final Issue issue;
    private final Reload reload;
    private final AtomicBoolean rotatePending;

    public SecretZero(VaultSettings settings, Issue issue, Reload reload) {
        this(settings, issue, reload, false);
    }

    public SecretZero(VaultSettings settings, Issue issue, Reload reload, boolean rotateOnStart) {
        this.settings = settings;
        this.issue = issue;
        this.reload = reload;
        this.rotatePending = new AtomicBoolean(rotateOnStart);
    }

    public void issueCertificate() {
        issueCertificate(Instant.now(), CallContext.background());
    }

    public void issueCertificate(Instant now) {
        issueCertificate(now, CallContext.background());
    }

    public void issueCertificate(CallContext call) {
        issueCertificate(Instant.now(), call);
    }

    public void issueCertificate(Instant now, CallContext call) {
        if (CertificateFiles.recoverMissing(settings)) {
            warn(call, "Secret Zero 인증서 파일이 없어 보관본으로 되돌렸습니다");
            reload.reload();
            rotatePending.set(true);
        }
        CertificateFiles.seedCustody(settings);
        CertIdentity identity;
        try {
            identity = ClientTls.readIdentity(settings.certPath(), settings.keyPath());
        } catch (VaultLoginException e) {
            if (Thread.currentThread().isInterrupted()) {
                throw e;
            }
            warn(call, "Secret Zero 수명을 확인하지 못했습니다");
            return;
        }
        if (!identity.keyMatches()) {
            warn(call, "인증서와 개인키가 쌍이 아닙니다");
            return;
        }
        if (!identity.notAfter().isAfter(now)) {
            warn(call, "인증서가 만료되어 자동갱신으로 재발급할 수 없습니다");
            return;
        }
        boolean due = rotatePending.get()
                || CertificateLifetime.needsRenewal(identity.notBefore(), identity.notAfter(), now, settings.renewPercent());
        if (!due) {
            return;
        }
        try {
            IssuedCertificate issued = issue.issue(identity.commonName(), call);
            CertificateFiles.install(settings.certPath(), settings.keyPath(), issued, identity.commonName());
            try {
                reload.reload();
                CertificateFiles.storeCustody(settings);
            } catch (RuntimeException e) {
                CertificateFiles.restore(settings.certPath(), settings.keyPath());
                throw e;
            }
        } catch (VaultLoginException e) {
            if (Thread.currentThread().isInterrupted()) {
                throw e;
            }
            warn(call, "Secret Zero 재발급에 실패했습니다. {}", e.outcome());
            return;
        } catch (RuntimeException e) {
            if (Thread.currentThread().isInterrupted()) {
                throw e;
            }
            warn(call, "Secret Zero 재발급에 실패했습니다");
            return;
        }
        rotatePending.set(false);
        try {
            CertIdentity renewed = ClientTls.readIdentity(settings.certPath(), settings.keyPath());
            info(call, "Secret Zero 인증서를 갱신했습니다. 남은 유효시간 {}초", CertificateLifetime.remainingSeconds(renewed.notAfter(), now));
        } catch (RuntimeException e) {
            if (Thread.currentThread().isInterrupted()) {
                throw e;
            }
            info(call, "Secret Zero 인증서를 갱신했습니다");
        }
    }

    private static void warn(CallContext call, String message, Object... args) {
        HttpTrace.within(call, () -> log.warn(message, args));
    }

    private static void info(CallContext call, String message, Object... args) {
        HttpTrace.within(call, () -> log.info(message, args));
    }

    @Override
    public String toString() {
        return "SecretZero";
    }
}
