package kr.co.domains.vault;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManagerFactory;
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x500.style.IETFUtils;
import org.bouncycastle.openssl.PEMKeyPair;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter;

public final class ClientTls {
    private static final char[] NO_PASSWORD = new char[0];
    private final SSLContext context;

    private ClientTls(SSLContext context) {
        this.context = context;
    }

    public SSLContext context() {
        return context;
    }

    public static SSLParameters parameters() {
        SSLParameters parameters = new SSLParameters();
        parameters.setProtocols(new String[]{"TLSv1.3"});
        return parameters;
    }

    public static Instant expiresAt(String certPath) {
        try {
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            Certificate leaf = readCertificates(factory, Path.of(certPath)).getFirst();
            if (!(leaf instanceof X509Certificate certificate)) {
                throw new VaultLoginException("인증서를 읽지 못했습니다");
            }
            return certificate.getNotAfter().toInstant();
        } catch (VaultLoginException e) {
            throw e;
        } catch (GeneralSecurityException e) {
            throw new VaultLoginException("인증서를 읽지 못했습니다", e);
        }
    }

    public static CertIdentity readIdentity(String certPath, String keyPath) {
        try {
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            Certificate leaf = readCertificates(factory, Path.of(certPath)).getFirst();
            if (!(leaf instanceof X509Certificate certificate)) {
                throw new VaultLoginException("인증서를 읽지 못했습니다");
            }
            PrivateKey key = readPrivateKey(Path.of(keyPath));
            return new CertIdentity(
                    commonName(certificate),
                    certificate.getNotBefore().toInstant(),
                    certificate.getNotAfter().toInstant(),
                    matches(certificate, key)
            );
        } catch (VaultLoginException e) {
            throw e;
        } catch (GeneralSecurityException e) {
            throw new VaultLoginException("인증서를 읽지 못했습니다", e);
        }
    }

    public static ClientTls load(String caPath, String certPath, String keyPath) {
        try {
            CertificateFactory certificates = CertificateFactory.getInstance("X.509");
            KeyStore trustStore = KeyStore.getInstance("PKCS12");
            trustStore.load(null, null);
            List<Certificate> authorities = readCertificates(certificates, Path.of(caPath));
            for (int index = 0; index < authorities.size(); index++) {
                trustStore.setCertificateEntry("vault-ca-" + index, authorities.get(index));
            }
            TrustManagerFactory trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trustManagers.init(trustStore);

            List<Certificate> chain = readCertificates(certificates, Path.of(certPath));
            KeyStore keyStore = KeyStore.getInstance("PKCS12");
            keyStore.load(null, null);
            keyStore.setKeyEntry("client", readPrivateKey(Path.of(keyPath)), NO_PASSWORD, chain.toArray(Certificate[]::new));
            KeyManagerFactory keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keyManagers.init(keyStore, NO_PASSWORD);

            SSLContext context = SSLContext.getInstance("TLSv1.3");
            context.init(keyManagers.getKeyManagers(), trustManagers.getTrustManagers(), null);
            boolean tls13 = false;
            for (String protocol : context.getSupportedSSLParameters().getProtocols()) {
                if ("TLSv1.3".equals(protocol)) {
                    tls13 = true;
                    break;
                }
            }
            if (!tls13) {
                throw new VaultLoginException("이 JVM 은 TLS 1.3 을 지원하지 않습니다");
            }
            return new ClientTls(context);
        } catch (VaultLoginException e) {
            throw e;
        } catch (IOException e) {
            throw new VaultLoginException("인증서를 읽지 못했습니다", e);
        } catch (GeneralSecurityException e) {
            throw new VaultLoginException("TLS 설정을 만들지 못했습니다", e);
        }
    }

    private static List<Certificate> readCertificates(CertificateFactory factory, Path path) {
        try (var input = Files.newInputStream(path)) {
            var certificates = factory.generateCertificates(input);
            if (certificates.isEmpty()) {
                throw new VaultLoginException("인증서가 없습니다: " + path);
            }
            return new ArrayList<>(certificates);
        } catch (VaultLoginException e) {
            throw e;
        } catch (IOException e) {
            throw new VaultLoginException("인증서를 읽지 못했습니다: " + path, e);
        } catch (GeneralSecurityException e) {
            throw new VaultLoginException("인증서를 읽지 못했습니다: " + path, e);
        }
    }

    private static String commonName(X509Certificate certificate) {
        var names = new X500Name(certificate.getSubjectX500Principal().getName()).getRDNs(BCStyle.CN);
        if (names.length == 0) {
            throw new VaultLoginException("인증서에 CN 이 없습니다");
        }
        return IETFUtils.valueToString(names[0].getFirst().getValue());
    }

    private static boolean matches(X509Certificate certificate, PrivateKey key) {
        String algorithm = switch (certificate.getPublicKey().getAlgorithm()) {
            case "EC" -> "SHA256withECDSA";
            case "RSA" -> "SHA256withRSA";
            default -> null;
        };
        if (algorithm == null) {
            return false;
        }
        try {
            byte[] payload = new byte[]{1, 2, 3};
            Signature signer = Signature.getInstance(algorithm);
            signer.initSign(key);
            signer.update(payload);
            byte[] signed = signer.sign();
            Signature verifier = Signature.getInstance(algorithm);
            verifier.initVerify(certificate.getPublicKey());
            verifier.update(payload);
            return verifier.verify(signed);
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    private static PrivateKey readPrivateKey(Path path) {
        try (var reader = Files.newBufferedReader(path); var parser = new PEMParser(reader)) {
            JcaPEMKeyConverter converter = new JcaPEMKeyConverter();
            Object block = parser.readObject();
            if (block instanceof PEMKeyPair pair) {
                return converter.getKeyPair(pair).getPrivate();
            }
            if (block instanceof PrivateKeyInfo info) {
                return converter.getPrivateKey(info);
            }
            throw new VaultLoginException("지원하지 않거나 암호가 걸린 개인키입니다: " + path);
        } catch (VaultLoginException e) {
            throw e;
        } catch (IOException e) {
            throw new VaultLoginException("개인키를 읽지 못했습니다: " + path, e);
        }
    }
}
