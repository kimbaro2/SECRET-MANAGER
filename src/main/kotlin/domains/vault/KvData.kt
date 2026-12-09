package kr.co.domains.vault

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

object KvData {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(body: String): JsonObject {
        try {
            val data = json.parseToJsonElement(body).jsonObject["data"]?.jsonObject
                ?: throw VaultLoginException("KV 응답에 data 가 없습니다")
            val fields = data["data"]?.jsonObject
                ?: throw VaultLoginException("KV 응답에 data.data 가 없습니다")
            return fields
        } catch (e: VaultLoginException) {
            throw e
        } catch (e: Exception) {
            throw VaultLoginException("KV 응답을 읽지 못했습니다")
        }
    }

    fun parseList(body: String): List<String> {
        try {
            val data = json.parseToJsonElement(body).jsonObject["data"]?.jsonObject
                ?: throw VaultLoginException("KV 목록 응답에 data 가 없습니다")
            val keys = data["keys"]?.jsonArray ?: return emptyList()
            return keys.mapNotNull { item ->
                (item as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && !it.endsWith("/") }
            }.distinct()
        } catch (e: VaultLoginException) {
            throw e
        } catch (e: Exception) {
            throw VaultLoginException("KV 목록 응답을 읽지 못했습니다")
        }
    }
}
