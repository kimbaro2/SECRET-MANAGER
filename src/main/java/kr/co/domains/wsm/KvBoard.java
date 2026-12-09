package kr.co.domains.wsm;

import java.util.List;
import kr.co.http.CallContext;
import tools.jackson.databind.node.ObjectNode;

public interface KvBoard {
    List<String> paths();

    /** 메모리에 든 스냅샷. JSON 객체를 그대로 둔다. */
    ObjectNode fields(String path);

    /**
     * Vault에 있는 경로 전체. Vault 연동이 없는 보드는 자기 경로를 그대로 준다.
     * Vault가 거부하거나 실패하면 메모리로 덮지 않고 그 결과를 그대로 전한다.
     */
    default KvListResult vaultPaths(CallContext call) {
        return new KvListResult.Listed(paths());
    }

    default RegisterResult register(CallContext call, String path) {
        return RegisterResult.UNKNOWN;
    }

    default KvOperationResult create(CallContext call, String path, ObjectNode data) {
        return KvOperationResult.FAILED;
    }

    default KvOperationResult update(CallContext call, String path, ObjectNode data) {
        return KvOperationResult.FAILED;
    }

    default KvOperationResult delete(CallContext call, String path) {
        return KvOperationResult.FAILED;
    }
}
