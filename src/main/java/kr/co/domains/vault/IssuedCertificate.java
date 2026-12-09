package kr.co.domains.vault;

import tools.jackson.databind.JsonNode;

public final class IssuedCertificate {
    private final String certificatePem;
    private final String privateKeyPem;

    public IssuedCertificate(String certificatePem, String privateKeyPem) {
        this.certificatePem = certificatePem;
        this.privateKeyPem = privateKeyPem;
    }

    public String certificatePem() {
        return certificatePem;
    }

    public String privateKeyPem() {
        return privateKeyPem;
    }

    public static IssuedCertificate parse(String body) {
        try {
            JsonNode data = Jsons.parse(body).get("data");
            if (data == null || !data.isObject()) {
                throw new VaultLoginException("Secret Zero 응답에 data 가 없습니다");
            }
            String certificate = text(data.get("certificate"));
            String key = text(data.get("private_key"));
            if (!certificate.contains("BEGIN CERTIFICATE") || !key.contains("PRIVATE KEY")) {
                throw new VaultLoginException("Secret Zero 응답에 인증서 또는 개인키가 없습니다");
            }
            return new IssuedCertificate(certificate, key);
        } catch (VaultLoginException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new VaultLoginException("Secret Zero 응답을 읽지 못했습니다");
        }
    }

    private static String text(JsonNode node) {
        if (node == null || !node.isString()) {
            return "";
        }
        return node.asString().trim();
    }

    @Override
    public String toString() {
        return "IssuedCertificate";
    }
}
