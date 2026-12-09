package kr.co.domains.vault

import kr.co.http.CallContext
import kotlinx.serialization.json.JsonObject

interface VaultTransport {
    suspend fun login(call: CallContext, address: String): VaultToken

    suspend fun issue(call: CallContext, token: VaultToken, commonName: String, address: String): IssuedCertificate

    suspend fun read(call: CallContext, token: VaultToken, kvPath: String, address: String): JsonObject

    suspend fun list(call: CallContext, token: VaultToken, address: String): List<String>

    suspend fun create(
        call: CallContext,
        token: VaultToken,
        kvPath: String,
        data: JsonObject,
        address: String,
    )

    suspend fun update(
        call: CallContext,
        token: VaultToken,
        kvPath: String,
        data: JsonObject,
        address: String,
    )

    suspend fun sign(
        call: CallContext,
        token: VaultToken,
        publicKey: String,
        principal: String,
        mount: String,
        role: String,
        address: String,
    ): String

    suspend fun delete(call: CallContext, token: VaultToken, kvPath: String, address: String)

    /** `/v1/sys/health` 상태 코드. 토큰은 붙이지 않는다. */
    suspend fun health(call: CallContext, address: String): Int
}
