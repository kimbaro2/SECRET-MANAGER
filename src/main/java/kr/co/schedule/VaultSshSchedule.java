package kr.co.schedule;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Vault 에 서명한 SSH 인증서를 서빙 맵에 올린다. 토큰은 캐시에서 읽는다. */
public final class VaultSshSchedule {
    public static final String NAME = "schedule.vault_ssh";
    private static final Logger log = LoggerFactory.getLogger(VaultSshSchedule.class);

    private VaultSshSchedule() {
    }

    public static Future<?> start(ExecutorService executor, Duration interval, ScheduleLoop.Task refreshSsh) {
        return ScheduleLoop.start(executor, interval, log, "SSH 캐시 저장에 실패했습니다", refreshSsh);
    }
}
