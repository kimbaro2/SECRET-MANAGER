package kr.co;

import kr.co.domains.wsm.ClientDirectory;
import kr.co.domains.wsm.JwtTokens;
import kr.co.domains.wsm.KvBoard;
import kr.co.domains.wsm.SigningKey;
import kr.co.domains.wsm.SshBoard;
import kr.co.domains.wsm.SshCatalog;
import kr.co.domains.wsm.SshSign;
import kr.co.domains.wsm.Wsm;
import kr.co.http.AccessLogFilter;
import kr.co.route.Routing;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

final class ApiHarness {
    final MockMvc mvc;
    final SigningKey signingKey;

    private ApiHarness(MockMvc mvc, SigningKey signingKey) {
        this.mvc = mvc;
        this.signingKey = signingKey;
    }

    static ApiHarness open() {
        return open(new kr.co.domains.adapter.Adapter(), target -> new SshSign.Failed(), new SshCatalog(java.util.List.of()));
    }

    static ApiHarness open(KvBoard board, SshBoard ssh, SshCatalog catalog) {
        SigningKey key = new SigningKey();
        JwtTokens tokens = new JwtTokens(key);
        Wsm wsm = new Wsm(new ClientDirectory(), tokens, board, ssh, catalog);
        AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(Security.class, Routing.class, TestMvc.class);
        context.addBeanFactoryPostProcessor(factory -> {
            factory.registerSingleton("signingKey", key);
            factory.registerSingleton("jwtTokens", tokens);
            factory.registerSingleton("wsm", wsm);
        });
        context.refresh();
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .addFilters(new AccessLogFilter())
                .build();
        return new ApiHarness(mvc, key);
    }
}
