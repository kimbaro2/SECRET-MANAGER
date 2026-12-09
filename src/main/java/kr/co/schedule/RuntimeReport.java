package kr.co.schedule;

import com.sun.management.OperatingSystemMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.PlatformManagedObject;

/**
 * 1초 표본. 수신과 Vault 대기는 가상 스레드에서 이루어진다.
 * 뒤 숫자는 스레드 풀 크기가 아니라 노드에 나눌 인플라이트 예산이다.
 */
public final class RuntimeReport {
    public static final long HEAP_STEP_MB = 10L;
    private static final long MB = 1024L * 1024L;

    private final int ioLive;
    private final int ioSize;
    private final long heapUsedMb;
    private final long heapMaxMb;

    public RuntimeReport(int ioLive, int ioSize, long heapUsedMb, long heapMaxMb) {
        this.ioLive = ioLive;
        this.ioSize = ioSize;
        this.heapUsedMb = heapUsedMb;
        this.heapMaxMb = heapMaxMb;
    }

    public int ioLive() {
        return ioLive;
    }

    public int ioSize() {
        return ioSize;
    }

    public long heapUsedMb() {
        return heapUsedMb;
    }

    public long heapMaxMb() {
        return heapMaxMb;
    }

    /** 살아있는 가상 스레드 수가 바뀌거나, 직전 기록보다 힙 사용량이 10MB 이상 움직이면 다시 남긴다. */
    public boolean changedFrom(RuntimeReport previous) {
        return ioLive != previous.ioLive || Math.abs(heapUsedMb - previous.heapUsedMb) >= HEAP_STEP_MB;
    }

    public static RuntimeReport capture() {
        Runtime runtime = Runtime.getRuntime();
        long used = runtime.totalMemory() - runtime.freeMemory();
        return new RuntimeReport(liveVirtualThreads(), ioParallelism(), used / MB, runtime.maxMemory() / MB);
    }

    /** 이 프로세스의 최근 CPU 사용률. 아직 표본이 없으면 null. */
    public static Integer usedCpuPercent() {
        double load = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class).getProcessCpuLoad();
        if (load < 0.0) {
            return null;
        }
        int percent = (int) Math.round(load * 100.0);
        return Math.max(0, Math.min(100, percent));
    }

    public static int ioParallelism() {
        String configured = System.getProperty("kotlinx.coroutines.io.parallelism");
        if (configured != null) {
            try {
                int value = Integer.parseInt(configured);
                if (value > 0) {
                    return value;
                }
            } catch (NumberFormatException ignored) {
                // 잘못된 값은 기본 예산으로 둔다.
            }
        }
        return Math.max(64, Runtime.getRuntime().availableProcessors());
    }

    private static int liveVirtualThreads() {
        try {
            Class<?> type = Class.forName("jdk.management.VirtualThreadSchedulerMXBean");
            if (!PlatformManagedObject.class.isAssignableFrom(type)) {
                return 0;
            }
            @SuppressWarnings("unchecked")
            Class<? extends PlatformManagedObject> mx = (Class<? extends PlatformManagedObject>) type;
            Object bean = ManagementFactory.getPlatformMXBean(mx);
            int mounted = (int) type.getMethod("getMountedVirtualThreadCount").invoke(bean);
            int queued = (int) type.getMethod("getQueuedVirtualThreadCount").invoke(bean);
            return Math.max(0, mounted) + Math.max(0, queued);
        } catch (ReflectiveOperationException | ClassCastException e) {
            return 0;
        }
    }
}
