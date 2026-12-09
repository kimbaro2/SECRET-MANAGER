package kr.co.domains.wsm

import com.auth0.jwt.JWT
import java.time.Duration
import java.time.Instant
import java.util.Date

class JwtTokens(
    private val signingKey: SigningKey,
    private val ttl: Duration = Duration.ofMinutes(15),
    private val issuer: String = ISSUER,
    private val audience: String = AUDIENCE,
) {
    fun issue(clientId: String, now: Instant = Instant.now()): String =
        JWT.create()
            .withSubject(clientId)
            .withIssuer(issuer)
            .withAudience(audience)
            .withExpiresAt(Date.from(now.plus(ttl)))
            .sign(signingKey.algorithm())

    companion object {
        const val ISSUER = "wsm"
        const val AUDIENCE = "wsm"
    }
}
