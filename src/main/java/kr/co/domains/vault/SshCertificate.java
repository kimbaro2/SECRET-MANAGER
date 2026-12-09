package kr.co.domains.vault;

import tools.jackson.databind.JsonNode;

public final class SshCertificate {
    private SshCertificate() {
    }

    public static String parse(String body) {
        String signed = "";
        try {
            JsonNode data = Jsons.parse(body).path("data");
            JsonNode node = data.get("signed_key");
            if (node != null && node.isString()) {
                signed = node.asString().trim();
            }
        } catch (RuntimeException e) {
            signed = "";
        }
        if (signed.isEmpty() || "null".equals(signed)) {
            throw new VaultLoginException("SSH 서명 응답에 signed_key 가 없습니다");
        }
        return signed;
    }
}
