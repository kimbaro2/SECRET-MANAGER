package kr.co.domains.wsm;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

public final class JwtTokens {
    public static final String ISSUER = "wsm";
    public static final String AUDIENCE = "wsm";

    private final SigningKey signingKey;
    private final Duration ttl;
    private final String issuer;
    private final String audience;

    public JwtTokens(SigningKey signingKey) {
        this(signingKey, Duration.ofMinutes(15), ISSUER, AUDIENCE);
    }

    public JwtTokens(SigningKey signingKey, Duration ttl, String issuer, String audience) {
        this.signingKey = signingKey;
        this.ttl = ttl;
        this.issuer = issuer;
        this.audience = audience;
    }

    public String issue(String clientId) {
        return issue(clientId, Instant.now());
    }

    public String issue(String clientId, Instant now) {
        return JWT.create()
                .withSubject(clientId)
                .withIssuer(issuer)
                .withAudience(audience)
                .withExpiresAt(Date.from(now.plus(ttl)))
                .sign(signingKey.algorithm());
    }

    public JWTVerifier verifier() {
        return JWT.require(signingKey.algorithm())
                .withAudience(audience)
                .withIssuer(issuer)
                .build();
    }
}
