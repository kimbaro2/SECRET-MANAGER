package kr.co.domains.vault

import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import kr.co.http.CallContext
import kr.co.http.HttpTrace
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory

class SecretZero(
    private val settings: VaultSettings,
    private val issue: suspend (commonName: String, call: CallContext) -> IssuedCertificate,
    private val reload: suspend () -> Unit,
    rotateOnStart: Boolean = false,
) {
    private val rotatePending = AtomicBoolean(rotateOnStart)

    suspend fun issueCertificate(now: Instant = Instant.now(), call: CallContext = CallContext.background()) {
        if (CertificateFiles.recoverMissing(settings)) {
            warn(call, "Secret Zero 인증서 파일이 없어 보관본으로 되돌렸습니다")
            reload()
            rotatePending.set(true)
        }
        CertificateFiles.seedCustody(settings)
        val identity = try {
            ClientTls.readIdentity(settings.certPath, settings.keyPath)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            warn(call, "Secret Zero 수명을 확인하지 못했습니다")
            return
        }
        if (!identity.keyMatches) {
            warn(call, "인증서와 개인키가 쌍이 아닙니다")
            return
        }
        if (!identity.notAfter.isAfter(now)) {
            warn(call, "인증서가 만료되어 자동갱신으로 재발급할 수 없습니다")
            return
        }
        val due = rotatePending.get() ||
            CertificateLifetime.needsRenewal(identity.notBefore, identity.notAfter, now, settings.renewPercent)
        if (!due) {
            return
        }
        try {
            val issued = issue(identity.commonName, call)
            CertificateFiles.install(settings.certPath, settings.keyPath, issued, identity.commonName)
            try {
                reload()
                CertificateFiles.storeCustody(settings)
            } catch (e: Exception) {
                CertificateFiles.restore(settings.certPath, settings.keyPath)
                throw e
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: VaultLoginException) {
            warn(call, "Secret Zero 재발급에 실패했습니다. {}", e.outcome())
            return
        } catch (e: Exception) {
            warn(call, "Secret Zero 재발급에 실패했습니다")
            return
        }
        rotatePending.set(false)
        val renewed = try {
            ClientTls.readIdentity(settings.certPath, settings.keyPath)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            info(call, "Secret Zero 인증서를 갱신했습니다")
            return
        }
        info(call, 
            "Secret Zero 인증서를 갱신했습니다. 남은 유효시간 {}초",
            CertificateLifetime.remainingSeconds(renewed.notAfter, now),
        )
    }

    private fun warn(call: CallContext, message: String, vararg args: Any?) {
        HttpTrace.within(call) { log.warn(message, *args) }
    }

    private fun info(call: CallContext, message: String, vararg args: Any?) {
        HttpTrace.within(call) { log.info(message, *args) }
    }

    override fun toString(): String = "SecretZero"

    companion object {
        private val log = LoggerFactory.getLogger(SecretZero::class.java)
    }
}
