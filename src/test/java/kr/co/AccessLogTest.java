package kr.co;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import kr.co.http.CallContext;
import kr.co.http.HttpTrace;
import org.junit.jupiter.api.Test;

class AccessLogTest {
    @Test
    void UUID_요청_ID는_그대로_응답에_돌려준다() throws Exception {
        ApiHarness api = ApiHarness.open();
        String id = UUID.randomUUID().toString();
        api.mvc.perform(get("/").header(CallContext.HEADER, id))
                .andExpect(status().isOk())
                .andExpect(header().string(CallContext.HEADER, id));
    }

    @Test
    void UUID가_아닌_요청_ID는_새_값으로_바꾼다() throws Exception {
        ApiHarness api = ApiHarness.open();
        String echoed = api.mvc.perform(get("/").header(CallContext.HEADER, "not-a-uuid"))
                .andReturn().getResponse().getHeader(CallContext.HEADER);
        assertNotEquals("not-a-uuid", echoed);
        assertTrue(CallContext.isUuid(echoed));
    }

    @Test
    void 줄바꿈이_섞인_요청_ID는_UUID로_보지_않는다() {
        CallContext context = CallContext.fromHeader("not-a-uuid\ninjected", "127.0.0.1");
        assertNotEquals("not-a-uuid\ninjected", context.requestId());
        assertTrue(CallContext.isUuid(context.requestId()));
    }

    @Test
    void 수신_줄은_첫_Vault_호출_직전에_한_번만_남긴다() {
        java.util.List<String> order = new java.util.ArrayList<>();
        CallContext context = CallContext.fromHeader(null, "127.0.0.1");
        context.announceVault();
        assertEquals(java.util.List.of(), order);
        context.setOnVault(() -> order.add("received"));
        context.announceVault();
        order.add("vault-1");
        context.announceVault();
        order.add("vault-2");
        assertEquals(java.util.List.of("received", "vault-1", "vault-2"), order);
    }

    @Test
    void 캐시_조회_줄과_Vault_호출_줄을_구분한다() {
        assertEquals(
                "HTTP POST /api/v1/secrets/kv clientIp=127.0.0.1 received",
                HttpTrace.clientReceivedLine("POST", "/api/v1/secrets/kv", "127.0.0.1")
        );
        assertEquals(
                "HTTP GET /api/v1/secrets/kv/mariadb-db clientIp=127.0.0.1 status=200 elapsedMs=4",
                HttpTrace.clientLine("GET", "/api/v1/secrets/kv/mariadb-db", "127.0.0.1", "200", 4)
        );
        assertEquals(
                "HTTP POST /v1/auth/cert/login server=10.0.0.11:8200 status=200 elapsedMs=20",
                HttpTrace.vaultLine("POST", "/v1/auth/cert/login", "10.0.0.11:8200", 200, 20)
        );
        assertEquals(
                "HTTP POST /v1/auth/cert/login server=10.0.0.11:8200 elapsedMs=3 error=connect",
                HttpTrace.vaultLine("POST", "/v1/auth/cert/login", "10.0.0.11:8200", null, 3)
        );
    }
}
