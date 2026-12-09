package kr.co.domains.vault;

import java.time.Instant;
import tools.jackson.databind.JsonNode;

public final class VaultToken {
    private final String value;
    private final Instant expiresAt;

    VaultToken(String value, Instant expiresAt) {
        this.value = value;
        this.expiresAt = expiresAt;
    }

    public String value() {
        return value;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public static VaultToken parse(String body) {
        return parse(body, Instant.now());
    }

    public static VaultToken parse(String body, Instant now) {
        try {
            JsonNode auth = Jsons.parse(body).get("auth");
            if (auth == null || !auth.isObject()) {
                throw new VaultLoginException("Vault 로그인 응답에 auth 가 없습니다");
            }
            JsonNode tokenNode = auth.get("client_token");
            String token = tokenNode != null && tokenNode.isString() ? tokenNode.asString() : "";
            if (token.isBlank()) {
                throw new VaultLoginException("Vault 로그인 응답에 client_token 이 없습니다");
            }
            JsonNode leaseNode = auth.get("lease_duration");
            if (leaseNode == null || !leaseNode.isNumber() || leaseNode.asLong() <= 0L) {
                throw new VaultLoginException("Vault 로그인 응답에 lease_duration 이 없습니다");
            }
            return new VaultToken(token, now.plusSeconds(leaseNode.asLong()));
        } catch (VaultLoginException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new VaultLoginException("Vault 로그인 응답을 읽지 못했습니다");
        }
    }

    @Override
    public String toString() {
        return "VaultToken=*****...";
    }
}
