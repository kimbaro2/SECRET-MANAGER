package kr.co.domains.wsm

import com.auth0.jwt.algorithms.Algorithm
import java.security.SecureRandom

class SigningKey {
    private val secret: ByteArray = ByteArray(32).also(SecureRandom()::nextBytes)

    fun algorithm(): Algorithm = Algorithm.HMAC256(secret)

    override fun toString(): String = "SigningKey=*****..."
}
