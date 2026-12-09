package kr.co.http;

import java.util.function.Supplier;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

public final class HttpTrace {
    public static final String ACCESS_LOGGER = "kr.co.http.AccessLog";
    public static final String VAULT_LOGGER = "kr.co.domains.vault.VaultHttp";

    private HttpTrace() {
    }

    public static String clientLine(String method, String path, String clientIp, String status, long elapsedMs) {
        return "HTTP " + method + " " + path + " clientIp=" + clientIp + " status=" + status + " elapsedMs=" + elapsedMs;
    }

    /** Vault 호출이 이어지는 요청에서만 쓴다. 상태와 소요 시간은 응답 줄이 남긴다. */
    public static String clientReceivedLine(String method, String path, String clientIp) {
        return "HTTP " + method + " " + path + " clientIp=" + clientIp + " received";
    }

    public static String vaultLine(String method, String path, String server, Integer status, long elapsedMs) {
        if (status == null) {
            return "HTTP " + method + " " + path + " server=" + server + " elapsedMs=" + elapsedMs + " error=connect";
        }
        return "HTTP " + method + " " + path + " server=" + server + " status=" + status + " elapsedMs=" + elapsedMs;
    }

    public static void info(String loggerName, CallContext call, String message) {
        within(call, () -> LoggerFactory.getLogger(loggerName).info(message));
    }

    /** 이 블록 안의 로그 한 줄에 요청 ID 와 클라이언트 주소를 붙인다. 끝나면 지운다. */
    public static void within(CallContext call, Runnable block) {
        within(call, () -> {
            block.run();
            return null;
        });
    }

    public static <T> T within(CallContext call, Supplier<T> block) {
        MDC.put("requestId", call.requestId());
        MDC.put("clientIp", call.clientIp());
        try {
            return block.get();
        } finally {
            MDC.remove("requestId");
            MDC.remove("clientIp");
        }
    }
}
