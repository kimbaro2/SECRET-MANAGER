package kr.co.domains.vault;

import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

public final class KvData {
    private KvData() {
    }

    public static ObjectNode parse(String body) {
        try {
            JsonNode data = Jsons.parse(body).get("data");
            if (data == null || !data.isObject()) {
                throw new VaultLoginException("KV 응답에 data 가 없습니다");
            }
            JsonNode fields = data.get("data");
            if (!(fields instanceof ObjectNode object)) {
                throw new VaultLoginException("KV 응답에 data.data 가 없습니다");
            }
            return object;
        } catch (VaultLoginException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new VaultLoginException("KV 응답을 읽지 못했습니다");
        }
    }

    public static List<String> parseList(String body) {
        try {
            JsonNode data = Jsons.parse(body).get("data");
            if (data == null || !data.isObject()) {
                throw new VaultLoginException("KV 목록 응답에 data 가 없습니다");
            }
            JsonNode keys = data.get("keys");
            if (keys == null || !keys.isArray()) {
                return List.of();
            }
            List<String> paths = new ArrayList<>();
            for (JsonNode item : keys) {
                if (!item.isString()) {
                    continue;
                }
                String value = item.asString();
                if (value.isBlank() || value.endsWith("/")) {
                    continue;
                }
                if (!paths.contains(value)) {
                    paths.add(value);
                }
            }
            return paths;
        } catch (VaultLoginException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new VaultLoginException("KV 목록 응답을 읽지 못했습니다");
        }
    }
}
