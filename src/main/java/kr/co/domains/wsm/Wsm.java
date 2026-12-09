package kr.co.domains.wsm;

import kr.co.http.CallContext;
import tools.jackson.databind.node.ObjectNode;

public final class Wsm {
    private final ClientDirectory clients;
    private final JwtTokens tokens;
    private final KvBoard kv;
    private final SshBoard ssh;
    private final SshCatalog sshCatalog;

    public Wsm(ClientDirectory clients, JwtTokens tokens, KvBoard kv) {
        this(clients, tokens, kv, target -> new SshSign.Failed(), new SshCatalog(java.util.List.of()));
    }

    public Wsm(ClientDirectory clients, JwtTokens tokens, KvBoard kv, SshBoard ssh, SshCatalog sshCatalog) {
        this.clients = clients;
        this.tokens = tokens;
        this.kv = kv;
        this.ssh = ssh;
        this.sshCatalog = sshCatalog;
    }

    public TokenIssue issueToken(String clientId) {
        String id = clientId == null ? "" : clientId.trim();
        if (id.isEmpty()) {
            return new TokenIssue.Blank();
        }
        if (!clients.isRegistered(id)) {
            return new TokenIssue.Unregistered();
        }
        return new TokenIssue.Issued(tokens.issue(id));
    }

    public String client(String subject) {
        if (subject == null) {
            return null;
        }
        String trimmed = subject.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public java.util.List<String> kvPaths() {
        return kv.paths();
    }

    /** Vault에 있는 전체 경로. 실패는 메모리 목록으로 숨기지 않고 그대로 돌려준다. */
    public KvListResult allKvPaths(CallContext call) {
        return kv.vaultPaths(call);
    }

    public KvLookup lookup(String kvPath) {
        String path = kvPath == null ? "" : kvPath.trim();
        if (!KvPath.valid(path)) {
            return new KvLookup.Invalid();
        }
        ObjectNode data = kv.fields(path);
        if (data == null) {
            return new KvLookup.Missing();
        }
        return new KvLookup.Found(path, data);
    }

    public KvRegistration register(CallContext call, String kvPath) {
        String path = kvPath == null ? "" : kvPath.trim();
        if (!KvPath.valid(path)) {
            return new KvRegistration.Invalid();
        }
        return switch (kv.register(call, path)) {
            case STORED -> new KvRegistration.Stored(path);
            case UNKNOWN -> new KvRegistration.Missing();
            case FAILED -> new KvRegistration.Failed();
        };
    }

    /** 요청 본문 전체가 Vault의 data다. 경로 형식과 JSON 객체인지 여부만 본다. */
    public KvMutation create(CallContext call, String kvPath, ObjectNode data) {
        String path = kvPath == null ? "" : kvPath.trim();
        if (!KvPath.valid(path) || data == null) {
            return new KvMutation.Invalid();
        }
        return mutation(kv.create(call, path, data), path);
    }

    /** 요청 본문 전체가 Vault의 data다. 경로 형식과 JSON 객체인지 여부만 본다. */
    public KvMutation update(CallContext call, String kvPath, ObjectNode data) {
        String path = kvPath == null ? "" : kvPath.trim();
        if (!KvPath.valid(path) || data == null) {
            return new KvMutation.Invalid();
        }
        return mutation(kv.update(call, path, data), path);
    }

    /** 계정@호스트만 받는다. 값은 스케줄러가 채운 서빙 맵에서만 읽는다. */
    public SshSign signSsh(String target) {
        String host = target == null ? "" : target.trim();
        if (!SshRequest.validTarget(host)) {
            return new SshSign.Invalid();
        }
        if (sshCatalog.find(host) == null) {
            return new SshSign.Forbidden();
        }
        return ssh.cached(host);
    }

    public KvMutation delete(CallContext call, String kvPath) {
        String path = kvPath == null ? "" : kvPath.trim();
        if (!KvPath.valid(path)) {
            return new KvMutation.Invalid();
        }
        return mutation(kv.delete(call, path), path);
    }

    private static KvMutation mutation(KvOperationResult result, String path) {
        return switch (result) {
            case OK -> new KvMutation.Changed(path);
            case MISSING -> new KvMutation.Missing();
            case FORBIDDEN -> new KvMutation.Forbidden();
            case CONFLICT -> new KvMutation.Conflict();
            case FAILED -> new KvMutation.Failed();
        };
    }
}
