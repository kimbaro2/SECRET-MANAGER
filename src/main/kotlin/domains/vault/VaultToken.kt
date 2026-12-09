package kr.co.domains.vault

import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

class VaultToken internal constructor(
    private val value: String,
    val expiresAt: Instant,
) {
    fun value(): String = value

    override fun toString(): String = "VaultToken=*****..."

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(body: String, now: Instant = Instant.now()): VaultToken {
            try {
                val auth = json.parseToJsonElement(body).jsonObject["auth"]?.jsonObject
                    ?: throw VaultLoginException("Vault 로그인 응답에 auth 가 없습니다")
                val token = auth["client_token"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    ?: throw VaultLoginException("Vault 로그인 응답에 client_token 이 없습니다")
                val lease = auth["lease_duration"]?.jsonPrimitive?.longOrNull
                if (lease == null || lease <= 0L) {
                    throw VaultLoginException("Vault 로그인 응답에 lease_duration 이 없습니다")
                }
                return VaultToken(token, now.plusSeconds(lease))
            } catch (e: VaultLoginException) {
                throw e
            } catch (e: Exception) {
                throw VaultLoginException("Vault 로그인 응답을 읽지 못했습니다")
            }
        }
    }
}
