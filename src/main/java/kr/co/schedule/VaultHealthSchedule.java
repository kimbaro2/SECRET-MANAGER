package kr.co.schedule;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import kr.co.http.CallContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 노드 역할과 응답 시간을 갱신한다. 요청이 갈 주소는 이 결과만 본다. */
public final class VaultHealthSchedule {
    public static final String NAME = "schedule.vault_health";
    private static final Logger log = LoggerFactory.getLogger(VaultHealthSchedule.class);

    private VaultHealthSchedule() {
    }

    public static Future<?> start(ExecutorService executor, Duration interval, ScheduleLoop.Task probe, Runnable afterProbe) {
        return ScheduleLoop.start(executor, interval, log, "Vault 상태 확인에 실패했습니다", call -> {
            probe.run(call);
            afterProbe.run();
        });
    }
}
