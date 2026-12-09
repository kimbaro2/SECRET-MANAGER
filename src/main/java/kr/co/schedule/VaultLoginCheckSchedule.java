package kr.co.schedule;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 토큰 남은 시간과 갱신 임계치는 여기서만 판단한다. */
public final class VaultLoginCheckSchedule {
    public static final String NAME = "schedule.vault_login_check";
    private static final Logger log = LoggerFactory.getLogger(VaultLoginCheckSchedule.class);

    private VaultLoginCheckSchedule() {
    }

    public static Future<?> start(ExecutorService executor, Duration interval, ScheduleLoop.Task maintainLogin) {
        return ScheduleLoop.start(executor, interval, log, "Vault 로그인 확인에 실패했습니다", maintainLogin);
    }
}
