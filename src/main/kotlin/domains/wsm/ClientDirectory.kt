package kr.co.domains.wsm

class ClientDirectory(
    private val ids: Set<String> = setOf("witcom"),
) {
    fun isRegistered(clientId: String): Boolean = clientId in ids
}
