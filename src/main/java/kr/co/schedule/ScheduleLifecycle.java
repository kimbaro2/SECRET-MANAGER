package kr.co.schedule;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.context.SmartLifecycle;

/** Tomcat 보다 먼저 스케줄러를 열고, 수신이 멈춘 뒤에 스케줄러를 닫는다. */
public final class ScheduleLifecycle implements SmartLifecycle {
    private final Schedules schedules;
    private final RuntimeWatch watch;
    private final SchedulerHealth health;
    private final AtomicBoolean running = new AtomicBoolean();
    private ExecutorService executor;

    public ScheduleLifecycle(Schedules schedules, RuntimeWatch watch, SchedulerHealth health) {
        this.schedules = schedules;
        this.watch = watch;
        this.health = health;
    }

    @Override
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        executor = Executors.newVirtualThreadPerTaskExecutor();
        schedules.start(executor, health);
        watch.start(executor);
    }

    @Override
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        executor.shutdownNow();
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    @Override
    public int getPhase() {
        return Integer.MIN_VALUE;
    }
}
