package kr.co.domains.vault;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public enum VaultNodeRole {
    UNKNOWN,
    ACTIVE,
    PERF,
    STANDBY,
    SEALED,
    DOWN,
    LNGTIME;

    public String label() {
        return name();
    }

    /** 발급과 쓰기는 active 만. 아직 헬스 전이면 한 번은 시도한다. */
    public boolean acceptsWrite() {
        return this == ACTIVE || this == UNKNOWN;
    }

    public static VaultNodeRole fromStatus(int status) {
        return switch (status) {
            case 200 -> ACTIVE;
            case 473 -> PERF;
            case 429 -> STANDBY;
            case 503 -> SEALED;
            default -> DOWN;
        };
    }

    /** 상태 코드를 받지 못한 경우. 타임아웃은 LNGTIME, 그 외 단절은 DOWN. */
    public static VaultNodeRole fromFailure(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof java.net.http.HttpTimeoutException || current instanceof java.net.SocketTimeoutException) {
                return LNGTIME;
            }
            current = current.getCause();
        }
        return DOWN;
    }
}
