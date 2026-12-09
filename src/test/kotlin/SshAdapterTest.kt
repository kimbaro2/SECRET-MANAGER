package kr.co

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import kotlinx.coroutines.runBlocking
import kr.co.domains.adapter.SshAdapter
import kr.co.domains.vault.VaultLoginException
import kr.co.domains.wsm.SshCatalog
import kr.co.domains.wsm.SshRole
import kr.co.domains.wsm.SshSign
import kr.co.http.CallContext
import org.slf4j.LoggerFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SshAdapterTest {

    @Test
    fun `Vault 400 은 role 과 오류 문장을 로그에 남기고 서빙 맵은 유지한다`() = runBlocking {
        val catalog = SshCatalog(listOf(SshRole("ems-ssh", "ssh", listOf("ems@121.124.125.219"))))
        var calls = 0
        val adapter = SshAdapter(catalog, "ed25519") { _, _, _, _, _ ->
            calls += 1
            if (calls == 1) "ssh-ed25519-cert-v01@openssh.com FIRST"
            else throw VaultLoginException.rejected(
                "SSH 서명이 거부되었습니다",
                400,
                """{"errors":["unknown role: ems-ssh"]}""",
            )
        }
        adapter.store(CallContext.background())
        val first = adapter.cached("ems@121.124.125.219") as SshSign.Signed
        assertEquals("ssh-ed25519-cert-v01@openssh.com FIRST", first.signedKey)
        val events = capture {
            adapter.store(CallContext.background())
        }
        val kept = adapter.cached("ems@121.124.125.219") as SshSign.Signed
        assertEquals(first.privateKey, kept.privateKey)
        assertEquals(first.signedKey, kept.signedKey)
        val line = events.map { it.formattedMessage }.first { it.contains("role=ems-ssh") }
        assertTrue(line.contains("role=ems-ssh"))
        assertTrue(line.contains("HTTP 400. unknown role: ems-ssh"))
        assertTrue("FIRST" !in line)
        assertTrue("BEGIN" !in line)
    }

    private suspend fun capture(block: suspend () -> Unit): List<ILoggingEvent> {
        val logger = LoggerFactory.getLogger(SshAdapter::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>()
        appender.start()
        logger.addAppender(appender)
        try {
            block()
        } finally {
            logger.detachAppender(appender)
        }
        return appender.list
    }
}
