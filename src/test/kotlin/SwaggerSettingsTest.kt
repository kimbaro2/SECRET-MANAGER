package kr.co

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SwaggerSettingsTest {

    @Test
    fun `swagger 가 없으면 꺼진다`() {
        val settings = SwaggerSettings.fromYaml(
            """
            vault:
              address: "127.0.0.1:8200"
            """.trimIndent(),
        )
        assertFalse(settings.enabled)
    }

    @Test
    fun `enabled 값으로 켜고 끈다`() {
        assertFalse(SwaggerSettings.fromYaml("swagger:\n  enabled: false\n").enabled)
        assertTrue(SwaggerSettings.fromYaml("swagger:\n  enabled: true\n").enabled)
        assertTrue(SwaggerSettings.fromYaml("swagger:\n  enabled: \"true\"\n").enabled)
    }

    @Test
    fun `enabled 가 없으면 꺼진다`() {
        assertFalse(SwaggerSettings.fromYaml("swagger: {}\n").enabled)
    }

    @Test
    fun `enabled 가 참거짓이 아니면 거부한다`() {
        val error = assertFailsWith<IllegalArgumentException> {
            SwaggerSettings.fromYaml("swagger:\n  enabled: yes-please\n")
        }
        assertEquals("swagger.enabled 은 true 또는 false 여야 합니다", error.message)
    }

    @Test
    fun `켜져 있으면 Responding at 다음에 스웨거 주소를 만든다`() {
        SwaggerStartedLog.enabled = true
        try {
            assertEquals(
                "(with swagger http://127.0.0.1:8080/swagger)",
                SwaggerStartedLog.noticeFor("Responding at http://127.0.0.1:8080"),
            )
            assertEquals(null, SwaggerStartedLog.noticeFor("Responding at https://127.0.0.1:8443"))
            assertEquals(null, SwaggerStartedLog.noticeFor("Application started"))
        } finally {
            SwaggerStartedLog.enabled = false
        }
        assertEquals(null, SwaggerStartedLog.noticeFor("Responding at http://127.0.0.1:8080"))
    }
}
