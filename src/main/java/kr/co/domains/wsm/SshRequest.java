package kr.co.domains.wsm;

public final class SshRequest {
    private SshRequest() {
    }

    public static boolean validKey(String publicKey) {
        if (publicKey.length() < 32 || publicKey.length() > 4096) {
            return false;
        }
        if (publicKey.contains("PRIVATE KEY") || publicKey.indexOf('\n') >= 0) {
            return false;
        }
        String[] parts = publicKey.split(" ");
        return parts.length >= 2
                && parts[0].matches("ssh-(ed25519|rsa|dss|ecdsa-sha2-nistp256|ecdsa-sha2-nistp384|ecdsa-sha2-nistp521)")
                && !parts[1].isEmpty();
    }

    public static boolean validTarget(String target) {
        return target.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}@[A-Za-z0-9][A-Za-z0-9.:_-]{0,253}");
    }
}
