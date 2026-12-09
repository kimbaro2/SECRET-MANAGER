package kr.co

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.AppenderBase
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Ktor가 `Responding at`을 남긴 직후, 스웨거 주소를 한 줄 더 남긴다.
 * 같은 로거에 다시 쓰면 잠금이 겹치므로 표준 출력에 바로 쓴다.
 */
class SwaggerStartedLog : AppenderBase<ILoggingEvent>() {
    override fun append(eventObject: ILoggingEvent) {
        val notice = noticeFor(eventObject.formattedMessage) ?: return
        val stamp = STAMP.format(Instant.ofEpochMilli(eventObject.timeStamp))
        println("$stamp INFO  [-|-] ${eventObject.loggerName} - $notice")
    }

    companion object {
        @Volatile
        var enabled: Boolean = false

        private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneId.systemDefault())

        fun noticeFor(message: String): String? {
            if (!enabled) return null
            val prefix = "Responding at "
            if (!message.startsWith(prefix)) return null
            val origin = message.removePrefix(prefix).substringBefore(',').trim()
            if (!origin.startsWith("http://")) return null
            return "(with swagger $origin/swagger)"
        }
    }
}
