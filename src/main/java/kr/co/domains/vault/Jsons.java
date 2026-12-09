package kr.co.domains.vault;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

public final class Jsons {
    public static final JsonMapper MAPPER = JsonMapper.builder().build();

    private Jsons() {
    }

    public static JsonNode parse(String body) {
        return MAPPER.readTree(body);
    }

    public static ObjectNode object() {
        return MAPPER.createObjectNode();
    }

    public static ObjectNode object(String body) {
        JsonNode node = parse(body);
        if (node instanceof ObjectNode object) {
            return object;
        }
        throw new VaultLoginException("JSON 객체가 아닙니다");
    }

    public static String write(JsonNode node) {
        return MAPPER.writeValueAsString(node);
    }
}
