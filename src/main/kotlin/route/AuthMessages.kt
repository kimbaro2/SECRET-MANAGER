package kr.co.route

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class TokenRequest(val client_id: String? = null)

@Serializable
data class TokenResponse(val token: String)

@Serializable
data class ClientResponse(val client_id: String)

@Serializable
data class KvPathListResponse(val kv_paths: List<String>)

@Serializable
data class KvReadRequest(val kv_path: String? = null)

@Serializable
data class KvReadResponse(val kv_path: String)

@Serializable
data class KvSnapshotResponse(
    val kv_path: String,
    val data: JsonObject,
)

@Serializable
data class SshCertificateRequest(
    val target: String? = null,
)

@Serializable
data class SshCertificateResponse(
    val private_key: String,
    val signed_key: String,
)
