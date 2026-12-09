package kr.co.domains.vault

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLParameters
import javax.net.ssl.TrustManagerFactory
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.asn1.x500.style.IETFUtils
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter

class ClientTls private constructor(val context: SSLContext) {
    companion object {
        private val noPassword = CharArray(0)

        fun parameters(): SSLParameters = SSLParameters().apply { protocols = arrayOf("TLSv1.3") }

        internal fun expiresAt(certPath: String): java.time.Instant {
            try {
                val factory = CertificateFactory.getInstance("X.509")
                val leaf = readCertificates(factory, Path.of(certPath)).first() as? X509Certificate
                    ?: throw VaultLoginException("인증서를 읽지 못했습니다")
                return leaf.notAfter.toInstant()
            } catch (e: VaultLoginException) {
                throw e
            } catch (e: GeneralSecurityException) {
                throw VaultLoginException("인증서를 읽지 못했습니다", e)
            }
        }

        internal fun readIdentity(certPath: String, keyPath: String): CertIdentity {
            try {
                val factory = CertificateFactory.getInstance("X.509")
                val leaf = readCertificates(factory, Path.of(certPath)).first() as? X509Certificate
                    ?: throw VaultLoginException("인증서를 읽지 못했습니다")
                val key = readPrivateKey(Path.of(keyPath))
                return CertIdentity(
                    commonName = commonName(leaf),
                    notBefore = leaf.notBefore.toInstant(),
                    notAfter = leaf.notAfter.toInstant(),
                    keyMatches = matches(leaf, key),
                )
            } catch (e: VaultLoginException) {
                throw e
            } catch (e: IOException) {
                throw VaultLoginException("인증서를 읽지 못했습니다", e)
            } catch (e: GeneralSecurityException) {
                throw VaultLoginException("인증서를 읽지 못했습니다", e)
            }
        }

        fun load(caPath: String, certPath: String, keyPath: String): ClientTls {
            try {
                val certificates = CertificateFactory.getInstance("X.509")
                val trustStore = KeyStore.getInstance("PKCS12")
                trustStore.load(null, null)
                readCertificates(certificates, Path.of(caPath)).forEachIndexed { index, certificate ->
                    trustStore.setCertificateEntry("vault-ca-$index", certificate)
                }
                val trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                trustManagers.init(trustStore)

                val chain = readCertificates(certificates, Path.of(certPath))
                val keyStore = KeyStore.getInstance("PKCS12")
                keyStore.load(null, null)
                keyStore.setKeyEntry("client", readPrivateKey(Path.of(keyPath)), noPassword, chain.toTypedArray())
                val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
                keyManagers.init(keyStore, noPassword)

                val context = SSLContext.getInstance("TLSv1.3")
                context.init(keyManagers.keyManagers, trustManagers.trustManagers, null)
                if ("TLSv1.3" !in context.supportedSSLParameters.protocols) {
                    throw VaultLoginException("이 JVM 은 TLS 1.3 을 지원하지 않습니다")
                }
                return ClientTls(context)
            } catch (e: VaultLoginException) {
                throw e
            } catch (e: IOException) {
                throw VaultLoginException("인증서를 읽지 못했습니다", e)
            } catch (e: GeneralSecurityException) {
                throw VaultLoginException("TLS 설정을 만들지 못했습니다", e)
            }
        }

        private fun readCertificates(factory: CertificateFactory, path: Path): List<Certificate> {
            try {
                Files.newInputStream(path).use { input ->
                    val certificates = factory.generateCertificates(input)
                    if (certificates.isEmpty()) throw VaultLoginException("인증서가 없습니다: $path")
                    return certificates.toList()
                }
            } catch (e: VaultLoginException) {
                throw e
            } catch (e: IOException) {
                throw VaultLoginException("인증서를 읽지 못했습니다: $path", e)
            } catch (e: GeneralSecurityException) {
                throw VaultLoginException("인증서를 읽지 못했습니다: $path", e)
            }
        }

        private fun commonName(certificate: X509Certificate): String {
            val names = X500Name(certificate.subjectX500Principal.name).getRDNs(BCStyle.CN)
            if (names.isEmpty()) throw VaultLoginException("인증서에 CN 이 없습니다")
            return IETFUtils.valueToString(names[0].first.value)
        }

        private fun matches(certificate: X509Certificate, key: PrivateKey): Boolean {
            val algorithm = when (certificate.publicKey.algorithm) {
                "EC" -> "SHA256withECDSA"
                "RSA" -> "SHA256withRSA"
                else -> return false
            }
            return try {
                val payload = byteArrayOf(1, 2, 3)
                val signer = Signature.getInstance(algorithm)
                signer.initSign(key)
                signer.update(payload)
                val signed = signer.sign()
                val verifier = Signature.getInstance(algorithm)
                verifier.initVerify(certificate.publicKey)
                verifier.update(payload)
                verifier.verify(signed)
            } catch (e: GeneralSecurityException) {
                false
            }
        }

        private fun readPrivateKey(path: Path): PrivateKey {
            try {
                Files.newBufferedReader(path).use { reader ->
                    PEMParser(reader).use { parser ->
                        val converter = JcaPEMKeyConverter()
                        return when (val block = parser.readObject()) {
                            is PEMKeyPair -> converter.getKeyPair(block).private
                            is PrivateKeyInfo -> converter.getPrivateKey(block)
                            else -> throw VaultLoginException("지원하지 않거나 암호가 걸린 개인키입니다: $path")
                        }
                    }
                }
            } catch (e: VaultLoginException) {
                throw e
            } catch (e: IOException) {
                throw VaultLoginException("개인키를 읽지 못했습니다: $path", e)
            } catch (e: GeneralSecurityException) {
                throw VaultLoginException("개인키를 읽지 못했습니다: $path", e)
            }
        }
    }
}
