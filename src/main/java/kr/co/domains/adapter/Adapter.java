package kr.co.domains.adapter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import kr.co.domains.vault.VaultLoginException;
import kr.co.domains.wsm.KvBoard;
import kr.co.domains.wsm.KvListResult;
import kr.co.domains.wsm.KvOperationResult;
import kr.co.domains.wsm.RegisterResult;
import kr.co.http.CallContext;
import kr.co.http.HttpTrace;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.node.ObjectNode;

public final class Adapter implements KvBoard {
    @FunctionalInterface
    public interface ReadKv {
        ObjectNode read(CallContext call, String path);
    }

    @FunctionalInterface
    public interface ListKv {
        List<String> list(CallContext call);
    }

    @FunctionalInterface
    public interface CreateKv {
        void create(CallContext call, String path, ObjectNode data);
    }

    @FunctionalInterface
    public interface UpdateKv {
        void update(CallContext call, String path, ObjectNode data);
    }

    @FunctionalInterface
    public interface DeleteKv {
        void delete(CallContext call, String path);
    }

    private static final Logger log = LoggerFactory.getLogger(Adapter.class);
    private final KvMemory memory;
    private final ReadKv readKv;
    private final ListKv listKv;
    private final CreateKv createKv;
    private final UpdateKv updateKv;
    private final DeleteKv deleteKv;
    private final ConcurrentHashMap<String, ReentrantLock> pathLocks = new ConcurrentHashMap<>();

    public Adapter() {
        this((call, path) -> kr.co.domains.vault.Jsons.object(), call -> List.of());
    }

    public Adapter(ListKv listKv) {
        this((call, path) -> kr.co.domains.vault.Jsons.object(), listKv);
    }

    public Adapter(ReadKv readKv, ListKv listKv) {
        this(readKv, listKv, unavailable("KV 쓰기가 구성되지 않았습니다"), unavailableUpdate(), unavailableDelete());
    }

    public Adapter(CreateKv createKv, UpdateKv updateKv, DeleteKv deleteKv) {
        this((call, path) -> kr.co.domains.vault.Jsons.object(), call -> List.of(), createKv, updateKv, deleteKv);
    }

    public Adapter(ReadKv readKv, ListKv listKv, CreateKv createKv, UpdateKv updateKv, DeleteKv deleteKv) {
        this(new KvMemory(), readKv, listKv, createKv, updateKv, deleteKv);
    }

    public Adapter(KvMemory memory, ReadKv readKv, ListKv listKv, CreateKv createKv, UpdateKv updateKv, DeleteKv deleteKv) {
        this.memory = memory;
        this.readKv = readKv;
        this.listKv = listKv;
        this.createKv = createKv;
        this.updateKv = updateKv;
        this.deleteKv = deleteKv;
    }

    @Override
    public List<String> paths() {
        return memory.snapshot().keySet().stream().sorted().toList();
    }

    @Override
    public ObjectNode fields(String path) {
        return memory.read(path);
    }

    /** Vault에 있는 경로만 읽는다. 메모리는 바꾸지 않고, 권한 없음과 그 외 실패를 구분해 전한다. */
    @Override
    public KvListResult vaultPaths(CallContext call) {
        try {
            return new KvListResult.Listed(clean(listKv.list(call)));
        } catch (VaultLoginException e) {
            warn(call, "KV 경로 목록을 가져오지 못했습니다. {}", e.outcome());
            if (e.status() != null && e.status() == 403) {
                return new KvListResult.Forbidden();
            }
            return new KvListResult.Failed();
        } catch (RuntimeException e) {
            if (interrupted(e)) {
                throw e;
            }
            warn(call, "KV 경로 목록을 가져오지 못했습니다");
            return new KvListResult.Failed();
        }
    }

    /**
     * Vault metadata LIST로 현재 경로를 확인한 뒤, 알려진 경로를 조회해 메모리를 동기화한다.
     * 목록이나 개별 조회를 실패하면 기존 값을 유지하고, LIST에 없는 경로만 메모리의 오래된 항목으로 제거한다.
     */
    public void store() {
        store(CallContext.background());
    }

    public void store(CallContext call) {
        List<String> knownBefore = paths();
        List<String> listed;
        try {
            listed = clean(listKv.list(call));
        } catch (VaultLoginException e) {
            warn(call, "KV 경로 목록을 가져오지 못했습니다. {}", e.outcome());
            return;
        } catch (RuntimeException e) {
            if (interrupted(e)) {
                throw e;
            }
            warn(call, "KV 경로 목록을 가져오지 못했습니다");
            return;
        }
        for (String path : listed) {
            if (register(call, path) == RegisterResult.UNKNOWN) {
                remove(path);
            }
        }
        for (String path : knownBefore) {
            if (!listed.contains(path)) {
                remove(path);
            }
        }
    }

    @Override
    public RegisterResult register(CallContext call, String path) {
        return withPath(path, () -> {
            try {
                memory.upsert(path, readKv.read(call, path));
                return RegisterResult.STORED;
            } catch (VaultLoginException e) {
                if (interrupted(e)) {
                    throw e;
                }
                warn(call, "KV 를 메모리에 저장하지 못했습니다. path={} {}", path, e.outcome());
                return e.status() != null && e.status() == 404 ? RegisterResult.UNKNOWN : RegisterResult.FAILED;
            } catch (RuntimeException e) {
                if (interrupted(e)) {
                    throw e;
                }
                warn(call, "KV 를 메모리에 저장하지 못했습니다. path={}", path);
                return RegisterResult.FAILED;
            }
        });
    }

    @Override
    public KvOperationResult create(CallContext call, String path, ObjectNode data) {
        return withPath(path, () -> {
            try {
                createKv.create(call, path, data);
                memory.upsert(path, data);
                return KvOperationResult.OK;
            } catch (VaultLoginException e) {
                if (interrupted(e)) {
                    throw e;
                }
                warn(call, "KV 를 생성하지 못했습니다. path={} {}", path, e.outcome());
                return operationResult(e);
            } catch (RuntimeException e) {
                if (interrupted(e)) {
                    throw e;
                }
                warn(call, "KV 를 생성하지 못했습니다. path={}", path);
                return KvOperationResult.FAILED;
            }
        });
    }

    @Override
    public KvOperationResult update(CallContext call, String path, ObjectNode data) {
        return withPath(path, () -> {
            try {
                updateKv.update(call, path, data);
                memory.upsert(path, data);
                return KvOperationResult.OK;
            } catch (VaultLoginException e) {
                if (interrupted(e)) {
                    throw e;
                }
                warn(call, "KV 를 갱신하지 못했습니다. path={} {}", path, e.outcome());
                return operationResult(e);
            } catch (RuntimeException e) {
                if (interrupted(e)) {
                    throw e;
                }
                warn(call, "KV 를 갱신하지 못했습니다. path={}", path);
                return KvOperationResult.FAILED;
            }
        });
    }

    @Override
    public KvOperationResult delete(CallContext call, String path) {
        return withPath(path, () -> {
            try {
                deleteKv.delete(call, path);
                memory.remove(path);
                return KvOperationResult.OK;
            } catch (VaultLoginException e) {
                if (interrupted(e)) {
                    throw e;
                }
                if (e.status() != null && e.status() == 404) {
                    memory.remove(path);
                    return KvOperationResult.OK;
                }
                warn(call, "KV 를 삭제하지 못했습니다. path={} {}", path, e.outcome());
                return operationResult(e);
            } catch (RuntimeException e) {
                if (interrupted(e)) {
                    throw e;
                }
                warn(call, "KV 를 삭제하지 못했습니다. path={}", path);
                return KvOperationResult.FAILED;
            }
        });
    }

    private void remove(String path) {
        withPath(path, () -> {
            memory.remove(path);
            return null;
        });
    }

    private static void warn(CallContext call, String message, Object... args) {
        HttpTrace.within(call, () -> log.warn(message, args));
    }

    private static KvOperationResult operationResult(VaultLoginException error) {
        if (error.status() == null) {
            return KvOperationResult.FAILED;
        }
        return switch (error.status()) {
            case 400 -> KvOperationResult.CONFLICT;
            case 403 -> KvOperationResult.FORBIDDEN;
            case 404 -> KvOperationResult.MISSING;
            default -> KvOperationResult.FAILED;
        };
    }

    private <T> T withPath(String path, Supplier<T> block) {
        ReentrantLock lock = pathLocks.computeIfAbsent(path, key -> new ReentrantLock());
        lock.lock();
        try {
            return block.get();
        } finally {
            lock.unlock();
        }
    }

    private static List<String> clean(List<String> listed) {
        List<String> values = new ArrayList<>();
        for (String path : listed) {
            if (path != null && !path.isBlank() && !values.contains(path)) {
                values.add(path);
            }
        }
        return values.stream().sorted().toList();
    }

    private static boolean interrupted(Throwable error) {
        if (Thread.currentThread().isInterrupted()) {
            return true;
        }
        Throwable current = error;
        while (current != null) {
            if (current instanceof InterruptedException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static CreateKv unavailable(String message) {
        return (call, path, data) -> {
            throw new VaultLoginException(message);
        };
    }

    private static UpdateKv unavailableUpdate() {
        return (call, path, data) -> {
            throw new VaultLoginException("KV 쓰기가 구성되지 않았습니다");
        };
    }

    private static DeleteKv unavailableDelete() {
        return (call, path) -> {
            throw new VaultLoginException("KV 쓰기가 구성되지 않았습니다");
        };
    }
}
