package kr.co

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kr.co.route.configureRouting
import kr.co.route.configureSwagger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ServerTest {

    @Test
    fun `test root endpoint`() = testApplication {
        application {
            configureSerialization()
            configureSecurity()
            configureRouting()
        }
        assertEquals(HttpStatusCode.OK, client.get("/").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/swagger").status)
    }

    @Test
    fun `swagger 를 켜면 화면과 명세가 열린다`() = testApplication {
        application {
            configureSerialization()
            configureSecurity()
            configureSwagger()
        }
        val page = client.get("/swagger")
        assertEquals(HttpStatusCode.OK, page.status)
        assertTrue(page.bodyAsText().contains("swagger-ui"))
        val spec = client.get("/swagger/documentation.yaml")
        assertEquals(HttpStatusCode.OK, spec.status)
        val body = spec.bodyAsText()
        assertTrue(body.contains("/api/v1/ssh-certificates"))
        assertTrue(body.contains("SSH 세션을 열지 않습니다"))
    }

}
