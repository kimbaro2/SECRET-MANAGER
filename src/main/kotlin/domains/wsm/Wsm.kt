package kr.co.domains.wsm

import kr.co.http.CallContext
import kotlinx.serialization.json.JsonObject

class Wsm(
    private val clients: ClientDirectory,
    private val tokens: JwtTokens,
    private val kv: KvBoard,
    private val ssh: SshBoard = SshBoard { SshSign.Failed },
    private val sshCatalog: SshCatalog = SshCatalog(emptyList()),
) {
    fun issueToken(clientId: String?): TokenIssue {
        val id = clientId?.trim().orEmpty()
        if (id.isEmpty()) return TokenIssue.Blank
        if (!clients.isRegistered(id)) return TokenIssue.Unregistered
        return TokenIssue.Issued(tokens.issue(id))
    }

    fun client(subject: String?): String? = subject?.trim()?.takeIf { it.isNotEmpty() }

    fun kvPaths(): List<String> = kv.paths()

    /** Vault에 있는 전체 경로. 실패는 메모리 목록으로 숨기지 않고 그대로 돌려준다. */
    suspend fun allKvPaths(call: CallContext): KvListResult = kv.vaultPaths(call)

    fun lookup(kvPath: String?): KvLookup {
        val path = kvPath?.trim().orEmpty()
        if (!KvPath.valid(path)) return KvLookup.Invalid
        val data = kv.fields(path) ?: return KvLookup.Missing
        return KvLookup.Found(path, data)
    }

    suspend fun register(call: CallContext, kvPath: String?): KvRegistration {
        val path = kvPath?.trim().orEmpty()
        if (!KvPath.valid(path)) return KvRegistration.Invalid
        return when (kv.register(call, path)) {
            RegisterResult.STORED -> KvRegistration.Stored(path)
            RegisterResult.UNKNOWN -> KvRegistration.Missing
            RegisterResult.FAILED -> KvRegistration.Failed
        }
    }

    /** 요청 본문 전체가 Vault의 data다. 경로 형식과 JSON 객체인지 여부만 본다. */
    suspend fun create(
        call: CallContext,
        kvPath: String?,
        data: JsonObject?,
    ): KvMutation {
        val path = kvPath?.trim().orEmpty()
        if (!KvPath.valid(path) || data == null) {
            return KvMutation.Invalid
        }
        return mutation(kv.create(call, path, data), path)
    }

    /** 요청 본문 전체가 Vault의 data다. 경로 형식과 JSON 객체인지 여부만 본다. */
    suspend fun update(
        call: CallContext,
        kvPath: String?,
        data: JsonObject?,
    ): KvMutation {
        val path = kvPath?.trim().orEmpty()
        if (!KvPath.valid(path) || data == null) {
            return KvMutation.Invalid
        }
        return mutation(kv.update(call, path, data), path)
    }

    /** 계정@호스트만 받는다. 값은 스케줄러가 채운 서빙 맵에서만 읽는다. */
    fun signSsh(target: String?): SshSign {
        val host = target?.trim().orEmpty()
        if (!SshRequest.validTarget(host)) return SshSign.Invalid
        if (sshCatalog.find(host) == null) return SshSign.Forbidden
        return ssh.cached(host)
    }

    suspend fun delete(call: CallContext, kvPath: String?): KvMutation {
        val path = kvPath?.trim().orEmpty()
        if (!KvPath.valid(path)) return KvMutation.Invalid
        return mutation(kv.delete(call, path), path)
    }

    private fun mutation(result: KvOperationResult, path: String): KvMutation = when (result) {
        KvOperationResult.OK -> KvMutation.Changed(path)
        KvOperationResult.MISSING -> KvMutation.Missing
        KvOperationResult.FORBIDDEN -> KvMutation.Forbidden
        KvOperationResult.CONFLICT -> KvMutation.Conflict
        KvOperationResult.FAILED -> KvMutation.Failed
    }
}

sealed interface KvRegistration {
    data class Stored(val path: String) : KvRegistration
    data object Invalid : KvRegistration
    data object Missing : KvRegistration
    data object Failed : KvRegistration
}

sealed interface KvMutation {
    data class Changed(val path: String) : KvMutation
    data object Invalid : KvMutation
    data object Missing : KvMutation
    data object Forbidden : KvMutation
    data object Conflict : KvMutation
    data object Failed : KvMutation
}

sealed interface KvLookup {
    data class Found(val path: String, val data: JsonObject) : KvLookup
    data object Invalid : KvLookup
    data object Missing : KvLookup
}

sealed interface TokenIssue {
    data class Issued(val token: String) : TokenIssue
    data object Blank : TokenIssue
    data object Unregistered : TokenIssue
}
