package kr.co.domains.vault

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class IssuedCertificate(
    val certificatePem: String,
    val privateKeyPem: String,
) {
    override fun toString(): String = "IssuedCertificate"

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(body: String): IssuedCertificate {
            try {
                val data = json.parseToJsonElement(body).jsonObject["data"]?.jsonObject
                    ?: throw VaultLoginException("Secret Zero 응답에 data 가 없습니다")
                val certificate = data["certificate"]?.jsonPrimitive?.content?.trim().orEmpty()
                val key = data["private_key"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (!certificate.contains("BEGIN CERTIFICATE") || !key.contains("PRIVATE KEY")) {
                    throw VaultLoginException("Secret Zero 응답에 인증서 또는 개인키가 없습니다")
                }
                return IssuedCertificate(certificate, key)
            } catch (e: VaultLoginException) {
                throw e
            } catch (e: Exception) {
                throw VaultLoginException("Secret Zero 응답을 읽지 못했습니다")
            }
        }
    }
}
