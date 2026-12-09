package kr.co.route;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import tools.jackson.databind.node.ObjectNode;

public final class AuthMessages {
    private AuthMessages() {
    }

    public record TokenRequest(@JsonProperty("client_id") String clientId) {
    }

    public record TokenResponse(@JsonProperty("token") String token) {
    }

    public record ClientResponse(@JsonProperty("client_id") String clientId) {
    }

    public record KvPathListResponse(@JsonProperty("kv_paths") List<String> kvPaths) {
    }

    public record KvReadRequest(@JsonProperty("kv_path") String kvPath) {
    }

    public record KvReadResponse(@JsonProperty("kv_path") String kvPath) {
    }

    public record KvSnapshotResponse(
            @JsonProperty("kv_path") String kvPath,
            @JsonProperty("data") ObjectNode data
    ) {
    }

    public record SshCertificateRequest(@JsonProperty("target") String target) {
    }

    public record SshCertificateResponse(
            @JsonProperty("private_key") String privateKey,
            @JsonProperty("signed_key") String signedKey
    ) {
    }
}
