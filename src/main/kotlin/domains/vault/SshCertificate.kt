package kr.co.domains.vault

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object SshCertificate {
    fun parse(body: String): String {
        val signed = try {
            Json.parseToJsonElement(body).jsonObject["data"]?.jsonObject?.get("signed_key")?.jsonPrimitive?.content
        } catch (e: Exception) {
            null
        }?.trim().orEmpty()
        if (signed.isEmpty() || signed == "null") {
            throw VaultLoginException("SSH 서명 응답에 signed_key 가 없습니다")
        }
        return signed
    }
}
