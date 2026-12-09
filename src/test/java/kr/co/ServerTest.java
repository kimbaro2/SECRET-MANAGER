package kr.co;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import kr.co.domains.wsm.ClientDirectory;
import kr.co.domains.wsm.JwtTokens;
import kr.co.domains.wsm.SigningKey;
import kr.co.domains.wsm.SshCatalog;
import kr.co.domains.wsm.Wsm;
import kr.co.route.Routing;
import kr.co.route.Swagger;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ServerTest {
    @Test
    void testRootEndpoint() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(routing()).build();
        mvc.perform(get("/")).andExpect(status().isOk());
        mvc.perform(get("/swagger")).andExpect(status().isNotFound());
    }

    @Test
    void swagger를_켜면_화면과_명세가_열린다() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new Swagger()).build();
        String page = mvc.perform(get("/swagger")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(page.contains("swagger-ui-bundle.js"));
        assertTrue(page.contains("/webjars/swagger-ui/"));
        assertTrue(page.contains("/swagger/documentation.yaml"));
        String spec = mvc.perform(get("/swagger/documentation.yaml").accept(MediaType.ALL))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(spec.contains("/api/v1/ssh-certificates"));
        assertTrue(spec.contains("SSH 세션을 열지 않습니다"));
    }

    private static Routing routing() {
        SigningKey key = new SigningKey();
        return new Routing(new Wsm(new ClientDirectory(), new JwtTokens(key), new kr.co.domains.adapter.Adapter(), target -> new kr.co.domains.wsm.SshSign.Failed(), new SshCatalog(java.util.List.of())));
    }
}
