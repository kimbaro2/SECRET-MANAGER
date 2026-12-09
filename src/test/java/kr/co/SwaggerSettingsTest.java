package kr.co;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SwaggerSettingsTest {
    @Test
    void swagger가_없으면_꺼진다() {
        SwaggerSettings settings = SwaggerSettings.fromYaml("""
                vault:
                  address: "127.0.0.1:8200"
                """);
        assertFalse(settings.enabled());
    }

    @Test
    void enabled_값으로_켜고_끈다() {
        assertFalse(SwaggerSettings.fromYaml("swagger:\n  enabled: false\n").enabled());
        assertTrue(SwaggerSettings.fromYaml("swagger:\n  enabled: true\n").enabled());
        assertTrue(SwaggerSettings.fromYaml("swagger:\n  enabled: \"true\"\n").enabled());
    }

    @Test
    void enabled가_없으면_꺼진다() {
        assertFalse(SwaggerSettings.fromYaml("swagger: {}\n").enabled());
    }

    @Test
    void enabled가_참거짓이_아니면_거부한다() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () ->
                SwaggerSettings.fromYaml("swagger:\n  enabled: yes-please\n"));
        assertEquals("swagger.enabled 은 true 또는 false 여야 합니다", error.getMessage());
    }

    @Test
    void 켜져_있으면_Responding_at_다음에_스웨거_주소를_만든다() {
        SwaggerStartedLog.setEnabled(true);
        try {
            assertEquals(
                    "(with swagger http://127.0.0.1:8080/swagger)",
                    SwaggerStartedLog.noticeFor("Responding at http://127.0.0.1:8080")
            );
            assertEquals(null, SwaggerStartedLog.noticeFor("Responding at https://127.0.0.1:8443"));
            assertEquals(null, SwaggerStartedLog.noticeFor("Application started"));
        } finally {
            SwaggerStartedLog.setEnabled(false);
        }
        assertEquals(null, SwaggerStartedLog.noticeFor("Responding at http://127.0.0.1:8080"));
    }
}
