package kr.co.domains.vault;

import tools.jackson.databind.JsonNode;

public class VaultLoginException extends RuntimeException {
    private final Integer status;
    private final String detail;

    public VaultLoginException(String message) {
        this(message, null, null, null);
    }

    public VaultLoginException(String message, Throwable cause) {
        this(message, cause, null, null);
    }

    public VaultLoginException(String message, Integer status) {
        this(message, null, status, null);
    }

    public VaultLoginException(String message, Throwable cause, Integer status, String detail) {
        super(message, cause);
        this.status = status;
        this.detail = detail;
    }

    public Integer status() {
        return status;
    }

    public String outcome() {
        if (status == null) {
            String message = getMessage();
            return message == null ? "Vault 호출에 실패했습니다" : message;
        }
        String reason = detail == null ? "" : ". " + detail;
        return "HTTP " + status + reason;
    }

    public static VaultLoginException rejected(String message, int status, String body) {
        return new VaultLoginException(message, null, status, detail(body));
    }

    private static String detail(String body) {
        if (body.contains("client_token") || body.contains("BEGIN ")) {
            return null;
        }
        try {
            JsonNode errors = Jsons.parse(body).get("errors");
            if (errors == null || !errors.isArray()) {
                return null;
            }
            StringBuilder joined = new StringBuilder();
            for (JsonNode item : errors) {
                if (!item.isString()) {
                    continue;
                }
                String text = item.asString().trim();
                if (text.isEmpty()) {
                    continue;
                }
                if (!joined.isEmpty()) {
                    joined.append("; ");
                }
                joined.append(text);
            }
            if (joined.isEmpty()) {
                return null;
            }
            String value = joined.toString();
            return value.length() <= 200 ? value : value.substring(0, 200);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
