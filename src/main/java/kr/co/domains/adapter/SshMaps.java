package kr.co.domains.adapter;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 서빙 맵과 갱신 맵을 나눈다.
 * API 는 serving 만 읽고, 스케줄러는 next 를 채운 뒤 통째로 교체한다.
 * 키는 YAML 의 계정@호스트다. 호스트만 쓰면 같은 IP 의 계정이 덮인다.
 */
public final class SshMaps {
    private final AtomicReference<Map<String, SshCached>> serving = new AtomicReference<>(Map.of());

    public SshCached get(String target) {
        return serving.get().get(target);
    }

    public void publish(Map<String, SshCached> next) {
        serving.set(Map.copyOf(next));
    }

    public Map<String, SshCached> snapshot() {
        return serving.get();
    }
}
