package kr.co.domains.wsm

import kr.co.http.CallContext
import kotlinx.serialization.json.JsonObject

interface KvBoard {
    fun paths(): List<String>

    /** 메모리에 든 스냅샷. JSON 객체를 그대로 둔다. */
    fun fields(path: String): JsonObject?

    /**
     * Vault에 있는 경로 전체. Vault 연동이 없는 보드는 자기 경로를 그대로 준다.
     * Vault가 거부하거나 실패하면 메모리로 덮지 않고 그 결과를 그대로 전한다.
     */
    suspend fun vaultPaths(call: CallContext): KvListResult = KvListResult.Listed(paths())

    suspend fun register(call: CallContext, path: String): RegisterResult = RegisterResult.UNKNOWN

    suspend fun create(call: CallContext, path: String, data: JsonObject): KvOperationResult =
        KvOperationResult.FAILED

    suspend fun update(call: CallContext, path: String, data: JsonObject): KvOperationResult =
        KvOperationResult.FAILED

    suspend fun delete(call: CallContext, path: String): KvOperationResult = KvOperationResult.FAILED
}

sealed interface KvListResult {
    data class Listed(val paths: List<String>) : KvListResult
    data object Forbidden : KvListResult
    data object Failed : KvListResult
}

enum class RegisterResult {
    STORED,
    UNKNOWN,
    FAILED,
}

enum class KvOperationResult {
    OK,
    MISSING,
    FORBIDDEN,
    CONFLICT,
    FAILED,
}
