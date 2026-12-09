package kr.co.schedule;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;

/**
 * 스케줄러 이름과 실행 중 작업. 새로 등록한 이름은 시작 로그와 생존 확인에 그대로 나온다.
 */
public final class SchedulerHealth {
    public record State(String name, boolean alive) {
    }

    private final CopyOnWriteArrayList<Tracked> jobs = new CopyOnWriteArrayList<>();

    public void track(String name, Future<?> job) {
        jobs.add(new Tracked(name, job));
    }

    /** 등록 순서. 앞이 이름, 뒤가 작업이 살아 있는지. */
    public List<State> states() {
        return jobs.stream().map(job -> new State(job.name, !job.future.isDone())).toList();
    }

    private record Tracked(String name, Future<?> future) {
    }
}
