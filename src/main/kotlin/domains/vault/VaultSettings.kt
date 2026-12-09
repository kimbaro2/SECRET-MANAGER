package kr.co.domains.vault

import java.net.URI
import java.net.URLEncoder
import java.time.Duration
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class VaultSettings(
    val address: String,
    val mount: String,
    val role: String,
    val caPath: String,
    val certPath: String,
    val keyPath: String,
    val pkiMount: String,
    val renewPercent: Int,
    val replaceMissingPem: Boolean,
    val custodyCertPath: String,
    val custodyKeyPath: String,
    val checkInterval: Duration,
    val tokenRenewBefore: Duration,
    val sshRefreshInterval: Duration = checkInterval,
    val sshRoles: List<VaultSshRole> = emptyList(),
    val sshKeyType: String = "ed25519",
) {
    val addresses: List<String> = parseAddresses(address)

    fun loginUri(address: String = addresses.first()): URI =
        nodeUri(address, "auth/${encode(mount)}/login")

    fun loginBody(): String = json.encodeToString(LoginBody(role))

    fun issueUri(address: String = addresses.first()): URI =
        nodeUri(address, "${encode(pkiMount)}/issue/${encode(role)}")

    fun healthUri(address: String): URI = nodeUri(address, "sys/health")

    fun kvUri(address: String, kvPath: String): URI = nodeUri(address, "secret/data/${encode(kvPath)}")

    fun kvListUri(address: String = addresses.first()): URI = nodeUri(address, "secret/metadata/")

    fun signUri(address: String = addresses.first(), mount: String, role: String): URI =
        nodeUri(address, "${encode(mount)}/sign/${encode(role)}")

    fun signBody(publicKey: String, principal: String): String =
        json.encodeToString(SignBody(publicKey, principal))

    fun issueBody(commonName: String): String = json.encodeToString(IssueBody(commonName))

    private fun nodeUri(address: String, path: String): URI {
        if (address !in addresses) {
            throw VaultLoginException("vault.address 는 호스트:포트 형식이어야 합니다")
        }
        return URI("https://$address/v1/$path")
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")

    companion object {
        fun load(resource: String = "application.yaml"): VaultSettings {
            val text = VaultSettings::class.java.classLoader.getResourceAsStream(resource)?.bufferedReader()?.use { it.readText() }
                ?: throw VaultLoginException("$resource 이 없습니다")
            return fromYaml(text)
        }

        fun fromYaml(text: String): VaultSettings {
            val root = org.yaml.snakeyaml.Yaml().load<Map<String, Any>>(text)
                ?: throw VaultLoginException("vault 설정이 없습니다")
            val vault = root["vault"] as? Map<*, *>
                ?: throw VaultLoginException("vault 설정이 없습니다")
            val address = required(vault, "address")
            parseAddresses(address)
            val certPath = required(vault, "certPath")
            val keyPath = required(vault, "keyPath")
            val replaceMissingPem = flag(vault, "replaceMissingPem")
            val custodyCertPath = if (replaceMissingPem) required(vault, "custodyCertPath") else optional(vault, "custodyCertPath")
            val custodyKeyPath = if (replaceMissingPem) required(vault, "custodyKeyPath") else optional(vault, "custodyKeyPath")
            if (replaceMissingPem && (custodyCertPath == certPath || custodyKeyPath == keyPath)) {
                throw VaultLoginException("vault 보관 경로는 사용 중인 pem 과 달라야 합니다")
            }
            val checkInterval = Duration.ofSeconds(seconds(vault, "checkIntervalSeconds"))
            return VaultSettings(
                address = address,
                mount = required(vault, "mount"),
                role = required(vault, "role"),
                caPath = required(vault, "caPath"),
                certPath = certPath,
                keyPath = keyPath,
                pkiMount = required(vault, "pkiMount"),
                renewPercent = percent(vault, "renewPercent"),
                replaceMissingPem = replaceMissingPem,
                custodyCertPath = custodyCertPath,
                custodyKeyPath = custodyKeyPath,
                checkInterval = checkInterval,
                tokenRenewBefore = Duration.ofSeconds(seconds(vault, "tokenRenewBeforeSeconds")),
                sshRefreshInterval = if (vault["sshRefreshIntervalSeconds"] == null) {
                    checkInterval
                } else {
                    Duration.ofSeconds(seconds(vault, "sshRefreshIntervalSeconds"))
                },
                sshRoles = sshRoles(vault),
                sshKeyType = sshKeyType(vault),
            )
        }

        private fun flag(vault: Map<*, *>, name: String): Boolean {
            val raw = vault[name] ?: throw VaultLoginException("vault.$name 값이 없습니다")
            return when (raw) {
                is Boolean -> raw
                else -> when (raw.toString().trim().lowercase()) {
                    "true" -> true
                    "false" -> false
                    else -> throw VaultLoginException("vault.$name 은 true 또는 false 여야 합니다")
                }
            }
        }

        private fun optional(vault: Map<*, *>, name: String): String = vault[name]?.toString()?.trim().orEmpty()

        private fun seconds(vault: Map<*, *>, name: String): Long {
            val raw = vault[name] ?: throw VaultLoginException("vault.$name 값이 없습니다")
            val value = when (raw) {
                is Number -> raw.toLong()
                else -> raw.toString().trim().toLongOrNull()
            } ?: throw VaultLoginException("vault.$name 값이 없습니다")
            if (value <= 0L) throw VaultLoginException("vault.$name 은 1초 이상이어야 합니다")
            return value
        }

        private fun percent(vault: Map<*, *>, name: String): Int {
            val raw = vault[name] ?: throw VaultLoginException("vault.$name 값이 없습니다")
            val value = when (raw) {
                is Number -> raw.toInt()
                else -> raw.toString().trim().toIntOrNull()
            } ?: throw VaultLoginException("vault.$name 값이 없습니다")
            if (value !in 1..99) throw VaultLoginException("vault.$name 은 1 부터 99 사이여야 합니다")
            return value
        }

        /**
         * 쉼표로 나눈 호스트:포트. 같은 주소는 하나다.
         * IP 가 다르면 클러스터가 다르고, 포트는 같아도 된다.
         */
        fun parseAddresses(raw: String): List<String> {
            val parts = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.isEmpty()) {
                throw VaultLoginException("vault.address 는 호스트:포트 형식이어야 합니다")
            }
            val seen = LinkedHashSet<String>()
            for (part in parts) {
                val host = part.substringBefore(':')
                val portText = part.substringAfter(':', missingDelimiterValue = "")
                val port = portText.toIntOrNull()
                val oneColon = part.count { it == ':' } == 1
                if (
                    !oneColon ||
                    host.isEmpty() ||
                    "/" in part ||
                    "://" in part ||
                    port == null ||
                    port !in 1..65535 ||
                    portText != port.toString()
                ) {
                    throw VaultLoginException("vault.address 는 호스트:포트 형식이어야 합니다")
                }
                seen.add(part)
            }
            return seen.toList()
        }

        private fun sshKeyType(vault: Map<*, *>): String {
            val value = optional(vault, "sshKeyType").ifEmpty { "ed25519" }
            if (value !in setOf("ed25519", "rsa", "ecdsa-p256")) {
                throw VaultLoginException("vault.sshKeyType 은 ed25519, rsa, ecdsa-p256 중 하나여야 합니다")
            }
            return value
        }

        private fun sshRoles(vault: Map<*, *>): List<VaultSshRole> {
            val raw = vault["ssh"] ?: return emptyList()
            val items = raw as? List<*> ?: throw VaultLoginException("vault.ssh 는 역할 목록이어야 합니다")
            val seen = HashSet<String>()
            return items.map { item ->
                val role = item as? Map<*, *> ?: throw VaultLoginException("vault.ssh 는 역할 목록이어야 합니다")
                val name = required(role, "role")
                val mount = required(role, "mount")
                val hosts = role["hosts"] as? List<*> ?: throw VaultLoginException("vault.ssh.$name.hosts 가 없습니다")
                val targets = hosts.map { it?.toString()?.trim().orEmpty() }.filter { it.isNotEmpty() }
                if (targets.isEmpty()) throw VaultLoginException("vault.ssh.$name.hosts 가 없습니다")
                targets.forEach { target ->
                    if (!target.matches(SSH_HOST) || !seen.add(target)) {
                        throw VaultLoginException("vault.ssh.$name.hosts 의 $target 을 쓸 수 없습니다")
                    }
                }
                VaultSshRole(name, mount, targets)
            }
        }

        private val SSH_HOST = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}@[A-Za-z0-9][A-Za-z0-9.:_-]{0,253}")

        private fun required(vault: Map<*, *>, name: String): String =
            vault[name]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw VaultLoginException("vault.$name 값이 없습니다")
    }
}

data class VaultSshRole(
    val role: String,
    val mount: String,
    val hosts: List<String>,
)

@Serializable
private data class LoginBody(val name: String)

@Serializable
private data class IssueBody(val common_name: String)

@Serializable
private data class SignBody(
    val public_key: String,
    val valid_principals: String,
)

private val json = Json
