package kr.co.domains.wsm

import kr.co.http.CallContext

fun interface SshSigner {
    suspend fun sign(call: CallContext, publicKey: String, principal: String, mount: String, role: String): SshSign
}

sealed interface SshSign {
    data class Signed(val privateKey: String, val signedKey: String) : SshSign
    data object Invalid : SshSign
    data object Forbidden : SshSign
    data object Failed : SshSign
}

data class SshRole(
    val role: String,
    val mount: String,
    val hosts: List<String>,
)

data class SshRoute(
    val role: String,
    val mount: String,
    val principal: String,
)

class SshCatalog(roles: List<SshRole>) {
    private val routes = roles.flatMap { role ->
        role.hosts.map { host -> host to SshRoute(role.role, role.mount, host.substringBefore('@')) }
    }.toMap()

    fun find(target: String): SshRoute? = routes[target]

    fun targets(): List<String> = routes.keys.toList()
}

object SshRequest {
    fun validKey(publicKey: String): Boolean {
        if (publicKey.length !in 32..4096) return false
        if ("PRIVATE KEY" in publicKey || publicKey.contains('\n')) return false
        val parts = publicKey.split(' ')
        return parts.size >= 2 && parts[0].matches(KEY_TYPE) && parts[1].isNotEmpty()
    }

    fun validTarget(target: String): Boolean = target.matches(TARGET)

    private val TARGET = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}@[A-Za-z0-9][A-Za-z0-9.:_-]{0,253}")
    private val KEY_TYPE = Regex("ssh-(ed25519|rsa|dss|ecdsa-sha2-nistp256|ecdsa-sha2-nistp384|ecdsa-sha2-nistp521)")
}
