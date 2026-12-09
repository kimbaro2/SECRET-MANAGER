package kr.co;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * 기동 로그의 {@code Responding at} 다음에 스웨거 주소를 한 줄 더 남긴다.
 * 같은 로거에 다시 쓰면 잠금이 겹치므로 표준 출력에 바로 쓴다.
 */
public class SwaggerStartedLog extends AppenderBase<ILoggingEvent> {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneId.systemDefault());
    private static volatile boolean enabled;

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static boolean enabled() {
        return enabled;
    }

    @Override
    protected void append(ILoggingEvent eventObject) {
        String notice = noticeFor(eventObject.getFormattedMessage());
        if (notice == null) {
            return;
        }
        String stamp = STAMP.format(Instant.ofEpochMilli(eventObject.getTimeStamp()));
        System.out.println(stamp + " INFO  [-|-] " + eventObject.getLoggerName() + " - " + notice);
    }

    public static String noticeFor(String message) {
        if (!enabled) {
            return null;
        }
        String prefix = "Responding at ";
        if (!message.startsWith(prefix)) {
            return null;
        }
        String origin = message.substring(prefix.length());
        int comma = origin.indexOf(',');
        if (comma >= 0) {
            origin = origin.substring(0, comma);
        }
        origin = origin.trim();
        if (!origin.startsWith("http://")) {
            return null;
        }
        return "(with swagger " + origin + "/swagger)";
    }
}
