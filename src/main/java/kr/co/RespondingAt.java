package kr.co;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.stereotype.Component;

@Component
public class RespondingAt implements ApplicationListener<WebServerInitializedEvent> {
    private static final Logger log = LoggerFactory.getLogger(RespondingAt.class);

    @Override
    public void onApplicationEvent(WebServerInitializedEvent event) {
        log.info("Responding at http://0.0.0.0:{}", event.getWebServer().getPort());
    }
}
