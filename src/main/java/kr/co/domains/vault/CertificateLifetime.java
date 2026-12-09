package kr.co.domains.vault;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

public final class CertificateLifetime {
    private static final long SECONDS_PER_DAY = 86_400L;

    private CertificateLifetime() {
    }

    public static long remainingSeconds(Instant notAfter, Instant now) {
        long seconds = Duration.between(now, notAfter).getSeconds();
        return seconds < 0 ? 0 : seconds;
    }

    public static long remainingDays(Instant notAfter, Instant now) {
        return remainingSeconds(notAfter, now) / SECONDS_PER_DAY;
    }

    public static boolean needsRenewal(Instant notBefore, Instant notAfter, Instant now, int percent) {
        if (!now.isAfter(notBefore) || !now.isBefore(notAfter)) {
            return false;
        }
        long life = ChronoUnit.MILLIS.between(notBefore, notAfter);
        if (life <= 0L) {
            return false;
        }
        long elapsed = ChronoUnit.MILLIS.between(notBefore, now);
        return elapsed * 100 >= life * percent;
    }
}
