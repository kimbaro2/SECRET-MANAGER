package kr.co.domains.adapter

import java.util.concurrent.atomic.AtomicReference

data class SshCached(
    val privateKey: String,
    val signedKey: String,
)

/**
 * 서빙 맵과 갱신 맵을 나눈다.
 * API 는 serving 만 읽고, 스케줄러는 next 를 채운 뒤 통째로 교체한다.
 * 키는 YAML 의 계정@호스트다. 호스트만 쓰면 같은 IP 의 계정이 덮인다.
 */
class SshMaps {
    private val serving = AtomicReference<Map<String, SshCached>>(emptyMap())

    fun get(target: String): SshCached? = serving.get()[target]

    fun publish(next: Map<String, SshCached>) {
        serving.set(next)
    }

    fun snapshot(): Map<String, SshCached> = serving.get()
}
