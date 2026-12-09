package kr.co.domains.vault

import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kr.co.http.CallContext
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject

/**
 * IP 마다 다른 클러스터다.
 * 토큰 갱신은 loginDue 만 한다. 연결이 끊겨 있어도 주소마다 시도하고, 역할은 바꾸지 않는다.
 * 그 외 호출은 캐시의 토큰만 읽는다. 요청 방향은 헬스 결과다.
 * active 가 둘이면 응답이 짧은 쪽을 먼저 고른다.
 */
class VaultCluster(
    private val settings: VaultSettings,
    private val transport: VaultTransport,
    private val vaultSize: Int = 64,
) {
    private val shares = VaultRouting.shares(vaultSize, settings.addresses.size)
    private val nodes = settings.addresses.mapIndexed { index, address ->
        Node(
            address = address,
            max = shares[index],
            session = VaultSession(
                renewBefore = settings.tokenRenewBefore,
                retryAfter = settings.checkInterval,
                label = address,
                issue = { call -> transport.login(call, address) },
            ),
        )
    }
    private val cursor = AtomicInteger()
    private val probed = AtomicBoolean(false)

    suspend fun probe(call: CallContext = CallContext.background()) {
        for (node in nodes) {
            val started = System.nanoTime()
            val role = try {
                VaultNodeRole.fromStatus(transport.health(call, node.address))
            } catch (e: VaultLoginException) {
                VaultNodeRole.fromFailure(e)
            }
            node.role.set(role)
            node.healthMs.set((System.nanoTime() - started) / 1_000_000)
        }
        probed.set(true)
    }

    /**
     * 주소마다 남은 시간이 임계치 이하인지만 보고 로그인한다.
     * 헬스 역할이 DOWN 이어도 시도한다. 실패해도 다음 주기에 다시 한다.
     */
    suspend fun loginDue(call: CallContext = CallContext.background()) {
        for (node in nodes) {
            if (!node.session.needsLogin()) continue
            lease(node) { node.session.login(call = call) }
        }
    }

    suspend fun issue(call: CallContext, commonName: String): IssuedCertificate {
        val writable = nodes.filter { it.role.get().acceptsWrite() }
        if (writable.isEmpty()) {
            throw VaultLoginException("활성 Vault 클러스터가 없습니다")
        }
        val ordered = VaultRouting.candidates(endpoints(), cursor.getAndIncrement(), write = true)
        if (ordered.isEmpty()) {
            throw VaultLoginException("Vault 연결 풀이 가득 찼습니다")
        }
        var last: VaultLoginException? = null
        for (endpoint in ordered) {
            val node = nodes.first { it.address == endpoint.address }
            try {
                return lease(node) {
                    val token = cachedToken(node)
                    transport.issue(call, token, commonName, node.address)
                }
            } catch (e: VaultLoginException) {
                last = e
                noteDisconnect(node, e)
            }
        }
        throw last ?: VaultLoginException("활성 Vault 클러스터가 없습니다")
    }

    suspend fun read(call: CallContext, kvPath: String): JsonObject =
        attemptNodes(write = false, "읽을 수 있는 Vault 클러스터가 없습니다") { node ->
            val token = cachedToken(node)
            transport.read(call, token, kvPath, node.address)
        }

    suspend fun list(call: CallContext): List<String> =
        attemptNodes(write = false, "읽을 수 있는 Vault 클러스터가 없습니다") { node ->
            val token = cachedToken(node)
            transport.list(call, token, node.address)
        }

    suspend fun create(call: CallContext, kvPath: String, data: JsonObject) =
        attemptNodes(write = true, "쓸 수 있는 Vault 클러스터가 없습니다") { node ->
            val token = cachedToken(node)
            transport.create(call, token, kvPath, data, node.address)
        }

    suspend fun update(call: CallContext, kvPath: String, data: JsonObject) =
        attemptNodes(write = true, "쓸 수 있는 Vault 클러스터가 없습니다") { node ->
            val token = cachedToken(node)
            transport.update(call, token, kvPath, data, node.address)
        }

    suspend fun delete(call: CallContext, kvPath: String) =
        attemptNodes(write = true, "쓸 수 있는 Vault 클러스터가 없습니다") { node ->
            val token = cachedToken(node)
            transport.delete(call, token, kvPath, node.address)
        }

    /** 요청 시점에만 서명한다. 반환값은 호출자가 응답으로 보낸 뒤 보관하지 않는다. */
    suspend fun sign(call: CallContext, publicKey: String, principal: String, mount: String, role: String): String =
        attemptNodes(write = true, "쓸 수 있는 Vault 클러스터가 없습니다") { node ->
            val token = cachedToken(node)
            transport.sign(call, token, publicKey, principal, mount, role, node.address)
        }

    private suspend fun <T> attemptNodes(
        write: Boolean,
        missingMessage: String,
        block: suspend (Node) -> T,
    ): T {
        val ordered = VaultRouting.candidates(endpoints(), cursor.getAndIncrement(), write = write)
        if (ordered.isEmpty()) {
            throw VaultLoginException(missingMessage)
        }
        var last: VaultLoginException? = null
        for (endpoint in ordered) {
            val node = nodes.first { it.address == endpoint.address }
            try {
                return lease(node) { block(node) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: VaultLoginException) {
                last = e
                noteDisconnect(node, e)
            }
        }
        throw last ?: VaultLoginException(missingMessage)
    }

    fun watch(now: Instant = Instant.now()): VaultWatch = VaultWatch(
        live = nodes.sumOf { it.inFlight.get().coerceAtLeast(0) },
        size = vaultSize,
        nodes = nodes.map { node ->
            VaultNodeReport(
                address = node.address,
                role = node.role.get().label(),
                used = node.inFlight.get().coerceAtLeast(0),
                max = node.max,
            )
        },
        tokens = nodes.map { node -> node.address to node.session.remainingSeconds(now) },
        health = healthLabel(),
    )

    private fun healthLabel(): String {
        if (!probed.get()) return "OK"
        val roles = nodes.map { it.role.get() }
        if (roles.any { it == VaultNodeRole.ACTIVE }) return "OK"
        if (roles.any { it == VaultNodeRole.PERF }) return "DEGRADED"
        return "FAILED"
    }

    /** 호출이 Vault 까지 닿지 못한 경우만 역할을 갱신한다. 토큰이 없는 실패는 그대로 둔다. */
    private fun noteDisconnect(node: Node, error: VaultLoginException) {
        if (error.status == null && error.cause != null) node.role.set(VaultNodeRole.fromFailure(error))
    }

    private fun cachedToken(node: Node): VaultToken =
        node.session.current() ?: throw VaultLoginException("Vault 로그인이 필요합니다")

    private fun endpoints(): List<VaultEndpoint> = nodes.map { node ->
        VaultEndpoint(node.address, node.role.get(), node.inFlight.get(), node.max, node.healthMs.get())
    }

    private suspend fun <T> lease(node: Node, block: suspend () -> T): T {
        node.inFlight.incrementAndGet()
        try {
            return block()
        } finally {
            node.inFlight.decrementAndGet()
        }
    }

    private class Node(
        val address: String,
        val max: Int,
        val session: VaultSession,
    ) {
        val role = AtomicReference(VaultNodeRole.UNKNOWN)
        val healthMs = AtomicLong(Long.MAX_VALUE)
        val inFlight = AtomicInteger()
    }
}

data class VaultNodeReport(
    val address: String,
    val role: String,
    val used: Int,
    val max: Int,
)

data class VaultWatch(
    val live: Int,
    val size: Int,
    val nodes: List<VaultNodeReport>,
    val tokens: List<Pair<String, Long?>>,
    val health: String,
)
