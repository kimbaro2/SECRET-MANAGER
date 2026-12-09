package kr.co.domains.adapter

import kr.co.domains.vault.VaultLoginException
import kr.co.domains.wsm.SshBoard
import kr.co.domains.wsm.SshCatalog
import kr.co.domains.wsm.SshKeys
import kr.co.domains.wsm.SshSign
import kr.co.http.CallContext
import kr.co.http.HttpTrace
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory

/**
 * 스케줄러가 Vault 에 서명한 결과를 serving 맵에 둔다.
 * 클라이언트 API 는 그 맵만 읽는다.
 */
class SshAdapter(
    private val catalog: SshCatalog = SshCatalog(emptyList()),
    private val keyType: String = "ed25519",
    private val maps: SshMaps = SshMaps(),
    private val signKey: suspend (CallContext, String, String, String, String) -> String = { _, _, _, _, _ ->
        throw VaultLoginException("SSH 서명이 구성되지 않았습니다")
    },
) : SshBoard {
    override fun cached(target: String): SshSign {
        val cached = maps.get(target) ?: return SshSign.Failed
        return SshSign.Signed(cached.privateKey, cached.signedKey)
    }

    suspend fun store(call: CallContext) {
        val previous = maps.snapshot()
        val next = linkedMapOf<String, SshCached>()
        for (target in catalog.targets()) {
            val signed = signOne(call, target)
            if (signed != null) {
                next[target] = signed
            } else {
                previous[target]?.let { next[target] = it }
            }
        }
        maps.publish(next)
    }

    fun cacheSize(): Pair<Int, Int> = maps.snapshot().size to catalog.targets().size

    private suspend fun signOne(call: CallContext, target: String): SshCached? {
        val route = catalog.find(target) ?: return null
        val material = try {
            SshKeys.generate(keyType)
        } catch (e: Exception) {
            HttpTrace.within(call) { log.warn("SSH 키를 만들지 못했습니다. target={}", target) }
            return null
        }
        return try {
            val signedKey = signKey(call, material.publicKey, route.principal, route.mount, route.role)
            SshCached(material.privateKey, signedKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: VaultLoginException) {
            HttpTrace.within(call) { log.warn("SSH 서명에 실패했습니다. role={} {}", route.role, e.outcome()) }
            null
        } catch (e: Exception) {
            HttpTrace.within(call) { log.warn("SSH 서명에 실패했습니다. role={}", route.role) }
            null
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(SshAdapter::class.java)
    }
}
