package kr.co.domains.vault

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

object CertificateFiles {
    /**
     * 필수 검증 4번은 최초 적용 뒤 인증서 파일을 수동으로 다시 배치하지 않아야 한다는 조건이다.
     * 활성 pem 이 삭제되었거나 기동 시 없으면 다른 경로의 보관본으로 되돌리고, 호출측이 PKI 재발급을 이어 간다.
     * 보관본까지 없으면 Vault 가 서명한 인증서를 만들 수 없으므로 재생성하지 않는다.
     */
    fun recoverMissing(settings: VaultSettings): Boolean {
        if (!settings.replaceMissingPem) return false
        val certificate = Path.of(settings.certPath)
        val key = Path.of(settings.keyPath)
        if (Files.exists(certificate) && Files.exists(key)) return false
        val custodyCertificate = Path.of(settings.custodyCertPath)
        val custodyKey = Path.of(settings.custodyKeyPath)
        if (!Files.exists(custodyCertificate) || !Files.exists(custodyKey)) return false
        certificate.parent?.let { Files.createDirectories(it) }
        key.parent?.let { Files.createDirectories(it) }
        Files.copy(custodyCertificate, certificate, StandardCopyOption.REPLACE_EXISTING)
        Files.copy(custodyKey, key, StandardCopyOption.REPLACE_EXISTING)
        val identity = ClientTls.readIdentity(settings.certPath, settings.keyPath)
        if (!identity.keyMatches) throw VaultLoginException("보관본 인증서와 개인키가 쌍이 아닙니다")
        return true
    }

    fun seedCustody(settings: VaultSettings) {
        if (!settings.replaceMissingPem) return
        val certificate = Path.of(settings.certPath)
        val key = Path.of(settings.keyPath)
        val custodyCertificate = Path.of(settings.custodyCertPath)
        val custodyKey = Path.of(settings.custodyKeyPath)
        if (!Files.exists(certificate) || !Files.exists(key)) return
        if (Files.exists(custodyCertificate) && Files.exists(custodyKey)) return
        custodyCertificate.parent?.let { Files.createDirectories(it) }
        custodyKey.parent?.let { Files.createDirectories(it) }
        Files.copy(certificate, custodyCertificate, StandardCopyOption.REPLACE_EXISTING)
        Files.copy(key, custodyKey, StandardCopyOption.REPLACE_EXISTING)
    }

    fun storeCustody(settings: VaultSettings) {
        if (!settings.replaceMissingPem) return
        val custodyCertificate = Path.of(settings.custodyCertPath)
        val custodyKey = Path.of(settings.custodyKeyPath)
        custodyCertificate.parent?.let { Files.createDirectories(it) }
        custodyKey.parent?.let { Files.createDirectories(it) }
        Files.copy(Path.of(settings.certPath), custodyCertificate, StandardCopyOption.REPLACE_EXISTING)
        Files.copy(Path.of(settings.keyPath), custodyKey, StandardCopyOption.REPLACE_EXISTING)
    }

    fun install(certPath: String, keyPath: String, issued: IssuedCertificate, commonName: String) {
        val certificate = Path.of(certPath)
        val key = Path.of(keyPath)
        val certificateNew = sibling(certificate, ".new")
        val keyNew = sibling(key, ".new")
        try {
            Files.writeString(certificateNew, pem(issued.certificatePem))
            Files.writeString(keyNew, pem(issued.privateKeyPem))
            val identity = ClientTls.readIdentity(certificateNew.toString(), keyNew.toString())
            if (identity.commonName != commonName || !identity.keyMatches) {
                throw VaultLoginException("재발급된 인증서가 현재 CN 과 맞지 않습니다")
            }
            replace(certificate, certificateNew, sibling(certificate, ".old"))
            try {
                replace(key, keyNew, sibling(key, ".old"))
            } catch (e: IOException) {
                restoreOne(certificate)
                throw VaultLoginException("Secret Zero 파일을 교체하지 못했습니다", e)
            }
        } catch (e: VaultLoginException) {
            throw e
        } catch (e: IOException) {
            throw VaultLoginException("Secret Zero 파일을 교체하지 못했습니다", e)
        } finally {
            Files.deleteIfExists(certificateNew)
            Files.deleteIfExists(keyNew)
        }
    }

    fun restore(certPath: String, keyPath: String) {
        restoreOne(Path.of(certPath))
        restoreOne(Path.of(keyPath))
    }

    private fun replace(current: Path, updated: Path, backup: Path) {
        if (Files.exists(current)) {
            Files.copy(current, backup, StandardCopyOption.REPLACE_EXISTING)
        }
        Files.move(updated, current, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun restoreOne(path: Path) {
        val backup = sibling(path, ".old")
        if (Files.exists(backup)) {
            Files.copy(backup, path, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun sibling(path: Path, suffix: String): Path =
        path.resolveSibling(path.fileName.toString() + suffix)

    private fun pem(text: String): String = if (text.endsWith("\n")) text else "$text\n"
}
