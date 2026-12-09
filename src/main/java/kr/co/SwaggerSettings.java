package kr.co;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.yaml.snakeyaml.Yaml;

public final class SwaggerSettings {
    private final boolean enabled;

    public SwaggerSettings(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean enabled() {
        return enabled;
    }

    public static SwaggerSettings load() {
        return load("application.yaml");
    }

    public static SwaggerSettings load(String resource) {
        try (var input = SwaggerSettings.class.getClassLoader().getResourceAsStream(resource)) {
            if (input == null) {
                throw new IllegalArgumentException(resource + " 이 없습니다");
            }
            return fromYaml(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException(resource + " 이 없습니다", e);
        }
    }

    public static SwaggerSettings fromYaml(String text) {
        Object loaded = new Yaml().load(text);
        if (!(loaded instanceof Map<?, ?> root)) {
            return new SwaggerSettings(false);
        }
        Object raw = root.get("swagger");
        if (raw == null) {
            return new SwaggerSettings(false);
        }
        if (!(raw instanceof Map<?, ?> swagger)) {
            throw new IllegalArgumentException("swagger 설정이 없습니다");
        }
        return new SwaggerSettings(flag(swagger, "enabled"));
    }

    private static boolean flag(Map<?, ?> swagger, String name) {
        Object raw = swagger.get(name);
        if (raw == null) {
            return false;
        }
        if (raw instanceof Boolean value) {
            return value;
        }
        return switch (raw.toString().trim().toLowerCase()) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException("swagger." + name + " 은 true 또는 false 여야 합니다");
        };
    }
}
