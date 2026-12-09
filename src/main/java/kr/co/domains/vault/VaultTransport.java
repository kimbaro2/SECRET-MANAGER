package kr.co.domains.vault;

import kr.co.http.CallContext;
import tools.jackson.databind.node.ObjectNode;

public interface VaultTransport {
    VaultToken login(CallContext call, String address);

    IssuedCertificate issue(CallContext call, VaultToken token, String commonName, String address);

    ObjectNode read(CallContext call, VaultToken token, String kvPath, String address);

    java.util.List<String> list(CallContext call, VaultToken token, String address);

    void create(CallContext call, VaultToken token, String kvPath, ObjectNode data, String address);

    void update(CallContext call, VaultToken token, String kvPath, ObjectNode data, String address);

    String sign(
            CallContext call,
            VaultToken token,
            String publicKey,
            String principal,
            String mount,
            String role,
            String address
    );

    void delete(CallContext call, VaultToken token, String kvPath, String address);

    /** {@code /v1/sys/health} 상태 코드. 토큰은 붙이지 않는다. */
    int health(CallContext call, String address);
}
