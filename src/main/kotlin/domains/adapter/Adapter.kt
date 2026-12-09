package kr.co.domains.adapter

import java.util.concurrent.ConcurrentHashMap
import kr.co.domains.vault.VaultLoginException
import kr.co.domains.wsm.KvBoard
import kr.co.domains.wsm.KvListResult
import kr.co.domains.wsm.KvOperationResult
import kr.co.domains.wsm.RegisterResult
import kr.co.http.CallContext
import kr.co.http.HttpTrace
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory

class Adapter(
    private val memory: KvMemory = KvMemory(),
    private val readKv: suspend (CallContext, String) -> JsonObject = { _, _ -> JsonObject(emptyMap()) },
    private val listKv: suspend (CallContext) -> List<String> = { emptyList() },
    private val createKv: suspend (CallContext, String, JsonObject) -> Unit =
        { _, _, _ -> throw VaultLoginException("KV 쓰기가 구성되지 않았습니다") },
    private val updateKv: suspend (CallContext, String, JsonObject) -> Unit =
        { _, _, _ -> throw VaultLoginException("KV 쓰기가 구성되지 않았습니다") },
    private val deleteKv: suspend (CallContext, String) -> Unit =
        { _, _ -> throw VaultLoginException("KV 쓰기가 구성되지 않았습니다") },
) : KvBoard {
    private val pathLocks = ConcurrentHashMap<String, Mutex>()

    override fun paths(): List<String> = memory.snapshot().keys.sorted()

    override fun fields(path: String): JsonObject? = memory.read(path)

    /** Vault에 있는 경로만 읽는다. 메모리는 바꾸지 않고, 권한 없음과 그 외 실패를 구분해 전한다. */
    override suspend fun vaultPaths(call: CallContext): KvListResult =
        try {
            KvListResult.Listed(listKv(call).distinct().filter { it.isNotBlank() }.sorted())
        } catch (e: CancellationException) {
            throw e
        } catch (e: VaultLoginException) {
            warn(call, "KV 경로 목록을 가져오지 못했습니다. {}", e.outcome())
            if (e.status == 403) KvListResult.Forbidden else KvListResult.Failed
        } catch (e: Exception) {
            warn(call, "KV 경로 목록을 가져오지 못했습니다")
            KvListResult.Failed
        }

    /**
     * Vault metadata LIST로 현재 경로를 확인한 뒤, 알려진 경로를 조회해 메모리를 동기화한다.
     * 목록이나 개별 조회를 실패하면 기존 값을 유지하고, LIST에 없는 경로만 메모리의 오래된 항목으로 제거한다.
     */
    suspend fun store(call: CallContext = CallContext.background()) {
        val knownBefore = paths()
        val listed = try {
            listKv(call).distinct().filter { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: VaultLoginException) {
            warn(call, "KV 경로 목록을 가져오지 못했습니다. {}", e.outcome())
            return
        } catch (e: Exception) {
            warn(call, "KV 경로 목록을 가져오지 못했습니다")
            return
        }

        for (path in listed) {
            if (register(call, path) == RegisterResult.UNKNOWN) {
                remove(path)
            }
        }
        for (path in knownBefore) {
            if (path !in listed) {
                remove(path)
            }
        }
    }

    override suspend fun register(call: CallContext, path: String): RegisterResult =
        withPath(path) {
            try {
                memory.upsert(path, readKv(call, path))
                RegisterResult.STORED
            } catch (e: CancellationException) {
                throw e
            } catch (e: VaultLoginException) {
                warn(call, "KV 를 메모리에 저장하지 못했습니다. path={} {}", path, e.outcome())
                if (e.status == 404) RegisterResult.UNKNOWN else RegisterResult.FAILED
            } catch (e: Exception) {
                warn(call, "KV 를 메모리에 저장하지 못했습니다. path={}", path)
                RegisterResult.FAILED
            }
        }

    override suspend fun create(
        call: CallContext,
        path: String,
        data: JsonObject,
    ): KvOperationResult = withPath(path) {
        try {
            createKv(call, path, data)
            memory.upsert(path, data)
            KvOperationResult.OK
        } catch (e: CancellationException) {
            throw e
        } catch (e: VaultLoginException) {
            warn(call, "KV 를 생성하지 못했습니다. path={} {}", path, e.outcome())
            operationResult(e)
        } catch (e: Exception) {
            warn(call, "KV 를 생성하지 못했습니다. path={}", path)
            KvOperationResult.FAILED
        }
    }

    override suspend fun update(
        call: CallContext,
        path: String,
        data: JsonObject,
    ): KvOperationResult = withPath(path) {
        try {
            updateKv(call, path, data)
            memory.upsert(path, data)
            KvOperationResult.OK
        } catch (e: CancellationException) {
            throw e
        } catch (e: VaultLoginException) {
            warn(call, "KV 를 갱신하지 못했습니다. path={} {}", path, e.outcome())
            operationResult(e)
        } catch (e: Exception) {
            warn(call, "KV 를 갱신하지 못했습니다. path={}", path)
            KvOperationResult.FAILED
        }
    }

    override suspend fun delete(call: CallContext, path: String): KvOperationResult = withPath(path) {
        try {
            deleteKv(call, path)
            memory.remove(path)
            KvOperationResult.OK
        } catch (e: CancellationException) {
            throw e
        } catch (e: VaultLoginException) {
            if (e.status == 404) {
                memory.remove(path)
                return@withPath KvOperationResult.OK
            }
            warn(call, "KV 를 삭제하지 못했습니다. path={} {}", path, e.outcome())
            operationResult(e)
        } catch (e: Exception) {
            warn(call, "KV 를 삭제하지 못했습니다. path={}", path)
            KvOperationResult.FAILED
        }
    }

    private suspend fun remove(path: String) = withPath(path) {
        memory.remove(path)
    }

    private fun warn(call: CallContext, message: String, vararg args: Any?) {
        HttpTrace.within(call) { log.warn(message, *args) }
    }

    private fun operationResult(e: VaultLoginException): KvOperationResult = when (e.status) {
        400 -> KvOperationResult.CONFLICT
        403 -> KvOperationResult.FORBIDDEN
        404 -> KvOperationResult.MISSING
        else -> KvOperationResult.FAILED
    }

    private suspend fun <T> withPath(path: String, block: suspend () -> T): T =
        pathLocks.computeIfAbsent(path) { Mutex() }.withLock { block() }

    companion object {
        private val log = LoggerFactory.getLogger(Adapter::class.java)
    }
}
