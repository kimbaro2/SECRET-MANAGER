package kr.co.schedule;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Secret Zero 재발급 시점만 본다. 토큰은 캐시에서 읽는다. */
public final class VaultCertCheckSchedule {
    public static final String NAME = "schedule.vault_cert_check";
    private static final Logger log = LoggerFactory.getLogger(VaultCertCheckSchedule.class);

    private VaultCertCheckSchedule() {
    }

    public static Future<?> start(ExecutorService executor, Duration interval, ScheduleLoop.Task issueCertificate) {
        return ScheduleLoop.start(executor, interval, log, "Secret Zero 재발급 확인에 실패했습니다", issueCertificate);
    }
}
