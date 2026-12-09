package kr.co.domains.adapter;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import tools.jackson.databind.node.ObjectNode;

public final class KvMemory {
    private final AtomicReference<Map<String, ObjectNode>> state = new AtomicReference<>(Map.of());

    public ObjectNode read(String path) {
        return state.get().get(path);
    }

    public Map<String, ObjectNode> snapshot() {
        return state.get();
    }

    public void remove(String path) {
        while (true) {
            Map<String, ObjectNode> current = state.get();
            if (!current.containsKey(path)) {
                return;
            }
            Map<String, ObjectNode> next = new java.util.LinkedHashMap<>(current);
            next.remove(path);
            if (state.compareAndSet(current, Map.copyOf(next))) {
                return;
            }
        }
    }

    /** JSON 트리는 바꿀 수 없는 값이라 복사하지 않고 그대로 둔다. */
    public void upsert(String path, ObjectNode data) {
        while (true) {
            Map<String, ObjectNode> current = state.get();
            Map<String, ObjectNode> next = new java.util.LinkedHashMap<>(current);
            next.put(path, data);
            if (state.compareAndSet(current, Map.copyOf(next))) {
                return;
            }
        }
    }
}
