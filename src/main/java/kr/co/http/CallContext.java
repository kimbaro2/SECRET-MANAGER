package kr.co.http;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** 한 번의 클라이언트 요청 또는 스케줄러 실행. Vault 호출은 이 값을 그대로 받는다. */
public final class CallContext {
    public static final String HEADER = "X-Request-Id";
    public static final String ATTRIBUTE = "wsm.call";

    private final String requestId;
    private final String clientIp;
    private final AtomicBoolean announced = new AtomicBoolean();
    private Runnable onVault;

    public CallContext(String requestId, String clientIp) {
        this.requestId = requestId;
        this.clientIp = clientIp;
    }

    public String requestId() {
        return requestId;
    }

    public String clientIp() {
        return clientIp;
    }

    public void setOnVault(Runnable onVault) {
        this.onVault = onVault;
    }

    /** 클라이언트 요청이 Vault 호출로 이어질 때, 첫 Vault 호출 직전에 한 번만 수신 줄을 남긴다. */
    public void announceVault() {
        Runnable action = onVault;
        if (action == null) {
            return;
        }
        if (announced.compareAndSet(false, true)) {
            action.run();
        }
    }

    public static CallContext background() {
        return new CallContext(UUID.randomUUID().toString(), "-");
    }

    public static CallContext fromHeader(String header, String clientIp) {
        String remote = clientIp == null || clientIp.isBlank() ? "-" : clientIp;
        String id = header != null && isUuid(header.trim()) ? header.trim() : UUID.randomUUID().toString();
        return new CallContext(id, remote);
    }

    public static boolean isUuid(String value) {
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
