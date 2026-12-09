package kr.co.domains.wsm

import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil
import org.bouncycastle.crypto.util.PrivateKeyFactory
import org.bouncycastle.crypto.util.PublicKeyFactory

data class SshKeyMaterial(
    val publicKey: String,
    val privateKey: String,
)

object SshKeys {
    fun generate(keyType: String): SshKeyMaterial {
        val pair = when (keyType) {
            "ed25519" -> KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
            "rsa" -> KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            "ecdsa-p256" -> KeyPairGenerator.getInstance("EC").apply {
                initialize(ECGenParameterSpec("secp256r1"))
            }.generateKeyPair()
            else -> throw IllegalArgumentException("지원하지 않는 SSH 키 형식입니다")
        }
        val kind = when (keyType) {
            "ed25519" -> "ssh-ed25519"
            "rsa" -> "ssh-rsa"
            else -> "ecdsa-sha2-nistp256"
        }
        val publicKey = PublicKeyFactory.createKey(pair.public.encoded)
        val publicLine = "$kind " + Base64.getEncoder().encodeToString(OpenSSHPublicKeyUtil.encodePublicKey(publicKey))
        val privateKey = PrivateKeyFactory.createKey(pair.private.encoded)
        val body = Base64.getMimeEncoder(70, byteArrayOf('\n'.code.toByte())).encodeToString(
            OpenSSHPrivateKeyUtil.encodePrivateKey(privateKey),
        )
        val pem = "-----BEGIN OPENSSH PRIVATE KEY-----\n$body\n-----END OPENSSH PRIVATE KEY-----\n"
        return SshKeyMaterial(publicLine, pem)
    }
}
