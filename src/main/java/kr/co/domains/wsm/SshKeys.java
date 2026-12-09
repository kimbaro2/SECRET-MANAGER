package kr.co.domains.wsm;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil;
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil;
import org.bouncycastle.crypto.util.PrivateKeyFactory;
import org.bouncycastle.crypto.util.PublicKeyFactory;

public final class SshKeys {
    private SshKeys() {
    }

    public static SshKeyMaterial generate(String keyType) {
        try {
            KeyPair pair = switch (keyType) {
                case "ed25519" -> KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
                case "rsa" -> {
                    KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
                    generator.initialize(2048);
                    yield generator.generateKeyPair();
                }
                case "ecdsa-p256" -> {
                    KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
                    generator.initialize(new ECGenParameterSpec("secp256r1"));
                    yield generator.generateKeyPair();
                }
                default -> throw new IllegalArgumentException("지원하지 않는 SSH 키 형식입니다");
            };
            String kind = switch (keyType) {
                case "ed25519" -> "ssh-ed25519";
                case "rsa" -> "ssh-rsa";
                default -> "ecdsa-sha2-nistp256";
            };
            var publicKey = PublicKeyFactory.createKey(pair.getPublic().getEncoded());
            String publicLine = kind + " " + Base64.getEncoder().encodeToString(OpenSSHPublicKeyUtil.encodePublicKey(publicKey));
            var privateKey = PrivateKeyFactory.createKey(pair.getPrivate().getEncoded());
            String body = Base64.getMimeEncoder(70, new byte[]{'\n'}).encodeToString(OpenSSHPrivateKeyUtil.encodePrivateKey(privateKey));
            String pem = "-----BEGIN OPENSSH PRIVATE KEY-----\n" + body + "\n-----END OPENSSH PRIVATE KEY-----\n";
            return new SshKeyMaterial(publicLine, pem);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("지원하지 않는 SSH 키 형식입니다", e);
        }
    }
}
