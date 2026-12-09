package kr.co.domains.wsm;

import com.auth0.jwt.algorithms.Algorithm;
import java.security.SecureRandom;

public final class SigningKey {
    private final byte[] secret = new byte[32];

    public SigningKey() {
        new SecureRandom().nextBytes(secret);
    }

    public Algorithm algorithm() {
        return Algorithm.HMAC256(secret);
    }

    @Override
    public String toString() {
        return "SigningKey=*****...";
    }
}
