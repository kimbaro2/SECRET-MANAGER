package kr.co.schedule

import com.sun.management.OperatingSystemMXBean
import java.lang.management.ManagementFactory
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 1초 표본. Ktor 3.6 CIO 는 connection, worker, call 스레드 풀이 없고
 * HTTP 인입과 Vault 연동이 Dispatchers.IO 를 같이 쓴다.
 */
class RuntimeReport(
    val ioLive: Int,
    val ioSize: Int,
    val heapUsedMb: Long,
    val heapMaxMb: Long,
) {
    /** 살아있는 IO 스레드 수가 바뀌거나, 직전 기록보다 힙 사용량이 10MB 이상 움직이면 다시 남긴다. */
    fun changedFrom(previous: RuntimeReport): Boolean =
        ioLive != previous.ioLive || abs(heapUsedMb - previous.heapUsedMb) >= HEAP_STEP_MB

    companion object {
        const val HEAP_STEP_MB = 10L

        fun capture(): RuntimeReport {
            val runtime = Runtime.getRuntime()
            val used = runtime.totalMemory() - runtime.freeMemory()
            return RuntimeReport(
                ioLive = liveIoThreads(),
                ioSize = ioParallelism(),
                heapUsedMb = used / MB,
                heapMaxMb = runtime.maxMemory() / MB,
            )
        }

        /** 이 프로세스의 최근 CPU 사용률. 아직 표본이 없으면 null. */
        fun usedCpuPercent(): Int? {
            val load = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean::class.java).processCpuLoad
            if (load < 0.0) return null
            return (load * 100.0).roundToInt().coerceIn(0, 100)
        }

        fun ioParallelism(): Int {
            val configured = System.getProperty("kotlinx.coroutines.io.parallelism")?.toIntOrNull()
            if (configured != null && configured > 0) return configured
            return maxOf(64, Runtime.getRuntime().availableProcessors())
        }

        private fun liveIoThreads(): Int =
            ManagementFactory.getThreadMXBean().dumpAllThreads(false, false)
                .count { thread ->
                    thread.threadName.startsWith(IO_THREAD_PREFIX) &&
                        thread.threadState != Thread.State.TERMINATED
                }

        private const val IO_THREAD_PREFIX = "DefaultDispatcher-worker-"
        private const val MB = 1024L * 1024L
    }
}
