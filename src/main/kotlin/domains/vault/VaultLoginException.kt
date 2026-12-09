package kr.co.domains.vault

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class VaultLoginException(
    message: String,
    cause: Throwable? = null,
    val status: Int? = null,
    val detail: String? = null,
) : RuntimeException(message, cause) {
    fun outcome(): String {
        val code = status ?: return message ?: "Vault 호출에 실패했습니다"
        val reason = detail?.let { ". $it" }.orEmpty()
        return "HTTP $code$reason"
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun rejected(message: String, status: Int, body: String): VaultLoginException =
            VaultLoginException(message, status = status, detail = detail(body))

        private fun detail(body: String): String? {
            if (body.contains("client_token") || body.contains("BEGIN ")) return null
            return try {
                json.parseToJsonElement(body).jsonObject["errors"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.content.trim().takeIf(String::isNotEmpty) }
                    ?.joinToString("; ")
                    ?.take(200)
                    ?.takeIf(String::isNotEmpty)
            } catch (e: Exception) {
                null
            }
        }
    }
}
