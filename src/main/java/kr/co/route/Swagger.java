package kr.co.route;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 랩용 화면. 같은 포트의 {@code /swagger}에서 {@code openapi/documentation.yaml}만 연다.
 * 대상 서버 SSH 세션은 열지 않는다.
 */
@RestController
@ConditionalOnProperty(prefix = "swagger", name = "enabled", havingValue = "true")
public class Swagger {
    static final String SPEC_PATH = "/swagger/documentation.yaml";

    @GetMapping(value = "/swagger", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> page() throws IOException {
        String assets = webjarPrefix();
        String html = """
                <!DOCTYPE html>
                <html lang="ko">
                <head>
                  <meta charset="UTF-8">
                  <title>WSM</title>
                  <link rel="stylesheet" type="text/css" href="%sswagger-ui.css" />
                  <link rel="stylesheet" type="text/css" href="%sindex.css" />
                  <link rel="icon" type="image/png" href="%sfavicon-32x32.png" sizes="32x32" />
                </head>
                <body>
                  <div id="swagger-ui"></div>
                  <script src="%sswagger-ui-bundle.js" charset="UTF-8"></script>
                  <script src="%sswagger-ui-standalone-preset.js" charset="UTF-8"></script>
                  <script>
                    window.onload = function () {
                      window.ui = SwaggerUIBundle({
                        url: "%s",
                        dom_id: "#swagger-ui",
                        deepLinking: true,
                        presets: [SwaggerUIBundle.presets.apis, SwaggerUIStandalonePreset],
                        layout: "StandaloneLayout"
                      });
                    };
                  </script>
                </body>
                </html>
                """.formatted(assets, assets, assets, assets, assets, SPEC_PATH);
        return ResponseEntity.ok(html);
    }

    @GetMapping(SPEC_PATH)
    public ResponseEntity<String> spec() throws IOException {
        try (InputStream input = Swagger.class.getClassLoader().getResourceAsStream("openapi/documentation.yaml")) {
            if (input == null) {
                return ResponseEntity.notFound().build();
            }
            String body = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            return ResponseEntity.ok()
                    .contentType(new MediaType("application", "yaml", StandardCharsets.UTF_8))
                    .body(body);
        }
    }

    private static String webjarPrefix() throws IOException {
        Resource[] resources = new PathMatchingResourcePatternResolver()
                .getResources("classpath*:/META-INF/resources/webjars/swagger-ui/*/swagger-ui-bundle.js");
        if (resources.length == 0) {
            throw new IllegalStateException("swagger-ui 웹자바를 찾지 못했습니다");
        }
        String path = resources[0].getURL().toString().replace('\\', '/');
        String marker = "/webjars/swagger-ui/";
        int start = path.indexOf(marker);
        if (start < 0) {
            throw new IllegalStateException("swagger-ui 웹자바를 찾지 못했습니다");
        }
        int versionEnd = path.indexOf('/', start + marker.length());
        if (versionEnd < 0) {
            throw new IllegalStateException("swagger-ui 웹자바를 찾지 못했습니다");
        }
        return path.substring(start, versionEnd + 1);
    }
}
