package kr.co.schedule;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Vault 목록으로 메모리를 맞춘다. 토큰은 캐시에서 읽는다. */
public final class VaultKvSchedule {
    public static final String NAME = "schedule.vault_kv";
    private static final Logger log = LoggerFactory.getLogger(VaultKvSchedule.class);

    private VaultKvSchedule() {
    }

    public static Future<?> start(ExecutorService executor, Duration interval, ScheduleLoop.Task refreshKv) {
        return ScheduleLoop.start(executor, interval, log, "KV 메모리 저장에 실패했습니다", refreshKv);
    }
}
