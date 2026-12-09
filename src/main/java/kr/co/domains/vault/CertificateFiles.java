package kr.co.domains.vault;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class CertificateFiles {
    private CertificateFiles() {
    }

    /**
     * 필수 검증 4번은 최초 적용 뒤 인증서 파일을 수동으로 다시 배치하지 않아야 한다는 조건이다.
     * 활성 pem 이 삭제되었거나 기동 시 없으면 다른 경로의 보관본으로 되돌리고, 호출측이 PKI 재발급을 이어 간다.
     * 보관본까지 없으면 Vault 가 서명한 인증서를 만들 수 없으므로 재생성하지 않는다.
     */
    public static boolean recoverMissing(VaultSettings settings) {
        if (!settings.replaceMissingPem()) {
            return false;
        }
        Path certificate = Path.of(settings.certPath());
        Path key = Path.of(settings.keyPath());
        if (Files.exists(certificate) && Files.exists(key)) {
            return false;
        }
        Path custodyCertificate = Path.of(settings.custodyCertPath());
        Path custodyKey = Path.of(settings.custodyKeyPath());
        if (!Files.exists(custodyCertificate) || !Files.exists(custodyKey)) {
            return false;
        }
        try {
            if (certificate.getParent() != null) {
                Files.createDirectories(certificate.getParent());
            }
            if (key.getParent() != null) {
                Files.createDirectories(key.getParent());
            }
            Files.copy(custodyCertificate, certificate, StandardCopyOption.REPLACE_EXISTING);
            Files.copy(custodyKey, key, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new VaultLoginException("Secret Zero 파일을 교체하지 못했습니다", e);
        }
        CertIdentity identity = ClientTls.readIdentity(settings.certPath(), settings.keyPath());
        if (!identity.keyMatches()) {
            throw new VaultLoginException("보관본 인증서와 개인키가 쌍이 아닙니다");
        }
        return true;
    }

    public static void seedCustody(VaultSettings settings) {
        if (!settings.replaceMissingPem()) {
            return;
        }
        Path certificate = Path.of(settings.certPath());
        Path key = Path.of(settings.keyPath());
        Path custodyCertificate = Path.of(settings.custodyCertPath());
        Path custodyKey = Path.of(settings.custodyKeyPath());
        if (!Files.exists(certificate) || !Files.exists(key)) {
            return;
        }
        if (Files.exists(custodyCertificate) && Files.exists(custodyKey)) {
            return;
        }
        copyPair(certificate, key, custodyCertificate, custodyKey);
    }

    public static void storeCustody(VaultSettings settings) {
        if (!settings.replaceMissingPem()) {
            return;
        }
        copyPair(Path.of(settings.certPath()), Path.of(settings.keyPath()), Path.of(settings.custodyCertPath()), Path.of(settings.custodyKeyPath()));
    }

    public static void install(String certPath, String keyPath, IssuedCertificate issued, String commonName) {
        Path certificate = Path.of(certPath);
        Path key = Path.of(keyPath);
        Path certificateNew = sibling(certificate, ".new");
        Path keyNew = sibling(key, ".new");
        try {
            Files.writeString(certificateNew, pem(issued.certificatePem()));
            Files.writeString(keyNew, pem(issued.privateKeyPem()));
            CertIdentity identity = ClientTls.readIdentity(certificateNew.toString(), keyNew.toString());
            if (!identity.commonName().equals(commonName) || !identity.keyMatches()) {
                throw new VaultLoginException("재발급된 인증서가 현재 CN 과 맞지 않습니다");
            }
            replace(certificate, certificateNew, sibling(certificate, ".old"));
            try {
                replace(key, keyNew, sibling(key, ".old"));
            } catch (IOException e) {
                restoreOne(certificate);
                throw new VaultLoginException("Secret Zero 파일을 교체하지 못했습니다", e);
            }
        } catch (VaultLoginException e) {
            throw e;
        } catch (IOException e) {
            throw new VaultLoginException("Secret Zero 파일을 교체하지 못했습니다", e);
        } finally {
            try {
                Files.deleteIfExists(certificateNew);
                Files.deleteIfExists(keyNew);
            } catch (IOException e) {
                throw new VaultLoginException("Secret Zero 파일을 교체하지 못했습니다", e);
            }
        }
    }

    public static void restore(String certPath, String keyPath) {
        restoreOne(Path.of(certPath));
        restoreOne(Path.of(keyPath));
    }

    private static void copyPair(Path certificate, Path key, Path custodyCertificate, Path custodyKey) {
        try {
            if (custodyCertificate.getParent() != null) {
                Files.createDirectories(custodyCertificate.getParent());
            }
            if (custodyKey.getParent() != null) {
                Files.createDirectories(custodyKey.getParent());
            }
            Files.copy(certificate, custodyCertificate, StandardCopyOption.REPLACE_EXISTING);
            Files.copy(key, custodyKey, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new VaultLoginException("Secret Zero 파일을 교체하지 못했습니다", e);
        }
    }

    private static void replace(Path current, Path updated, Path backup) throws IOException {
        if (Files.exists(current)) {
            Files.copy(current, backup, StandardCopyOption.REPLACE_EXISTING);
        }
        Files.move(updated, current, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void restoreOne(Path path) {
        Path backup = sibling(path, ".old");
        if (!Files.exists(backup)) {
            return;
        }
        try {
            Files.copy(backup, path, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new VaultLoginException("Secret Zero 파일을 교체하지 못했습니다", e);
        }
    }

    private static Path sibling(Path path, String suffix) {
        return path.resolveSibling(path.getFileName().toString() + suffix);
    }

    private static String pem(String text) {
        return text.endsWith("\n") ? text : text + "\n";
    }
}
