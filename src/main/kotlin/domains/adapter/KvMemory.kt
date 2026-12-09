package kr.co.domains.adapter

import java.util.concurrent.atomic.AtomicReference
import kotlinx.serialization.json.JsonObject

class KvMemory {
    private val state = AtomicReference<Map<String, JsonObject>>(emptyMap())

    fun read(path: String): JsonObject? = state.get()[path]

    fun snapshot(): Map<String, JsonObject> = state.get()

    fun remove(path: String) {
        while (true) {
            val current = state.get()
            if (path !in current) return
            val next = current - path
            if (state.compareAndSet(current, next)) return
        }
    }

    /** JSON 트리는 바꿀 수 없는 값이라 복사하지 않고 그대로 둔다. */
    fun upsert(path: String, data: JsonObject) {
        while (true) {
            val current = state.get()
            val next = current + (path to data)
            if (state.compareAndSet(current, next)) return
        }
    }
}
