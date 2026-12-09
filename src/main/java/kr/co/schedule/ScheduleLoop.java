package kr.co.schedule;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import kr.co.http.CallContext;
import kr.co.http.HttpTrace;
import org.slf4j.Logger;

public final class ScheduleLoop {
    @FunctionalInterface
    public interface Task {
        void run(CallContext call);
    }

    private ScheduleLoop() {
    }

    static Future<?> start(ExecutorService executor, Duration interval, Logger log, String failureMessage, Task task) {
        return executor.submit(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                CallContext call = CallContext.background();
                try {
                    task.run(call);
                } catch (RuntimeException e) {
                    if (interrupted(e)) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    HttpTrace.within(call, () -> log.warn(failureMessage));
                }
                try {
                    Thread.sleep(interval.toMillis());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return null;
        });
    }

    private static boolean interrupted(Throwable error) {
        if (Thread.currentThread().isInterrupted()) {
            return true;
        }
        Throwable current = error;
        while (current != null) {
            if (current instanceof InterruptedException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
