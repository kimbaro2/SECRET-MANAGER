package kr.co;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import kr.co.domains.adapter.SshAdapter;
import kr.co.domains.vault.VaultLoginException;
import kr.co.domains.wsm.SshCatalog;
import kr.co.domains.wsm.SshRole;
import kr.co.domains.wsm.SshSign;
import kr.co.http.CallContext;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class SshAdapterTest {
    @Test
    void Vault_400은_role과_오류_문장을_로그에_남기고_서빙_맵은_유지한다() {
        SshCatalog catalog = new SshCatalog(List.of(new SshRole("ems-ssh", "ssh", List.of("ems@121.124.125.219"))));
        AtomicInteger calls = new AtomicInteger();
        SshAdapter adapter = new SshAdapter(catalog, "ed25519", (call, publicKey, principal, mount, role) -> {
            if (calls.incrementAndGet() == 1) {
                return "ssh-ed25519-cert-v01@openssh.com FIRST";
            }
            throw VaultLoginException.rejected("SSH 서명이 거부되었습니다", 400, "{\"errors\":[\"unknown role: ems-ssh\"]}");
        });
        adapter.store(CallContext.background());
        SshSign.Signed first = (SshSign.Signed) adapter.cached("ems@121.124.125.219");
        assertEquals("ssh-ed25519-cert-v01@openssh.com FIRST", first.signedKey());
        List<ILoggingEvent> events = capture(() -> adapter.store(CallContext.background()));
        SshSign.Signed kept = (SshSign.Signed) adapter.cached("ems@121.124.125.219");
        assertEquals(first.privateKey(), kept.privateKey());
        assertEquals(first.signedKey(), kept.signedKey());
        String line = events.stream().map(ILoggingEvent::getFormattedMessage).filter(message -> message.contains("role=ems-ssh")).findFirst().orElseThrow();
        assertTrue(line.contains("role=ems-ssh"));
        assertTrue(line.contains("HTTP 400. unknown role: ems-ssh"));
        assertTrue(!line.contains("FIRST"));
        assertTrue(!line.contains("BEGIN"));
    }

    private static List<ILoggingEvent> capture(Runnable block) {
        Logger logger = (Logger) LoggerFactory.getLogger(SshAdapter.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            block.run();
        } finally {
            logger.detachAppender(appender);
        }
        return appender.list;
    }
}
