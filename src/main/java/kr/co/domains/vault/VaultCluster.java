package kr.co.domains.vault;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import kr.co.http.CallContext;
import tools.jackson.databind.node.ObjectNode;

/**
 * IP 마다 다른 클러스터다.
 * 토큰 갱신은 loginDue 만 한다. 연결이 끊겨 있어도 주소마다 시도하고, 역할은 바꾸지 않는다.
 * 그 외 호출은 캐시의 토큰만 읽는다. 요청 방향은 헬스 결과다.
 * active 가 둘이면 응답이 짧은 쪽을 먼저 고른다.
 */
public final class VaultCluster {
    private final VaultTransport transport;
    private final int vaultSize;
    private final List<Node> nodes;
    private final AtomicInteger cursor = new AtomicInteger();
    private final AtomicBoolean probed = new AtomicBoolean();

    public VaultCluster(VaultSettings settings, VaultTransport transport) {
        this(settings, transport, 64);
    }

    public VaultCluster(VaultSettings settings, VaultTransport transport, int vaultSize) {
        this.transport = transport;
        this.vaultSize = vaultSize;
        List<Integer> shares = VaultRouting.shares(vaultSize, settings.addresses().size());
        List<Node> built = new ArrayList<>();
        List<String> addresses = settings.addresses();
        for (int index = 0; index < addresses.size(); index++) {
            String address = addresses.get(index);
            built.add(new Node(
                    address,
                    shares.get(index),
                    new VaultSession(
                            settings.tokenRenewBefore(),
                            settings.checkInterval(),
                            address,
                            call -> transport.login(call, address)
                    )
            ));
        }
        this.nodes = List.copyOf(built);
    }

    public void probe() {
        probe(CallContext.background());
    }

    public void probe(CallContext call) {
        for (Node node : nodes) {
            long started = System.nanoTime();
            VaultNodeRole role;
            try {
                role = VaultNodeRole.fromStatus(transport.health(call, node.address));
            } catch (VaultLoginException e) {
                role = VaultNodeRole.fromFailure(e);
            }
            node.role.set(role);
            node.healthMs.set((System.nanoTime() - started) / 1_000_000);
        }
        probed.set(true);
    }

    /**
     * 주소마다 남은 시간이 임계치 이하인지만 보고 로그인한다.
     * 헬스 역할이 DOWN 이어도 시도한다. 실패해도 다음 주기에 다시 한다.
     */
    public void loginDue() {
        loginDue(CallContext.background());
    }

    public void loginDue(CallContext call) {
        for (Node node : nodes) {
            if (!node.session.needsLogin()) {
                continue;
            }
            lease(node, () -> {
                node.session.login(call);
                return null;
            });
        }
    }

    public IssuedCertificate issue(CallContext call, String commonName) {
        boolean writable = false;
        for (Node node : nodes) {
            if (node.role.get().acceptsWrite()) {
                writable = true;
                break;
            }
        }
        if (!writable) {
            throw new VaultLoginException("활성 Vault 클러스터가 없습니다");
        }
        List<VaultEndpoint> ordered = VaultRouting.candidates(endpoints(), cursor.getAndIncrement(), true);
        if (ordered.isEmpty()) {
            throw new VaultLoginException("Vault 연결 풀이 가득 찼습니다");
        }
        VaultLoginException last = null;
        for (VaultEndpoint endpoint : ordered) {
            Node node = node(endpoint.address());
            try {
                return lease(node, () -> transport.issue(call, cachedToken(node), commonName, node.address));
            } catch (VaultLoginException e) {
                if (Thread.currentThread().isInterrupted()) {
                    throw e;
                }
                last = e;
                noteDisconnect(node, e);
            }
        }
        throw last == null ? new VaultLoginException("활성 Vault 클러스터가 없습니다") : last;
    }

    public ObjectNode read(CallContext call, String kvPath) {
        return attemptNodes(false, "읽을 수 있는 Vault 클러스터가 없습니다", node -> {
            return transport.read(call, cachedToken(node), kvPath, node.address);
        });
    }

    public List<String> list(CallContext call) {
        return attemptNodes(false, "읽을 수 있는 Vault 클러스터가 없습니다", node -> {
            return transport.list(call, cachedToken(node), node.address);
        });
    }

    public void create(CallContext call, String kvPath, ObjectNode data) {
        attemptNodes(true, "쓸 수 있는 Vault 클러스터가 없습니다", node -> {
            transport.create(call, cachedToken(node), kvPath, data, node.address);
            return null;
        });
    }

    public void update(CallContext call, String kvPath, ObjectNode data) {
        attemptNodes(true, "쓸 수 있는 Vault 클러스터가 없습니다", node -> {
            transport.update(call, cachedToken(node), kvPath, data, node.address);
            return null;
        });
    }

    public void delete(CallContext call, String kvPath) {
        attemptNodes(true, "쓸 수 있는 Vault 클러스터가 없습니다", node -> {
            transport.delete(call, cachedToken(node), kvPath, node.address);
            return null;
        });
    }

    /** 요청 시점에만 서명한다. 반환값은 호출자가 응답으로 보낸 뒤 보관하지 않는다. */
    public String sign(CallContext call, String publicKey, String principal, String mount, String role) {
        return attemptNodes(true, "쓸 수 있는 Vault 클러스터가 없습니다", node -> {
            return transport.sign(call, cachedToken(node), publicKey, principal, mount, role, node.address);
        });
    }

    public VaultWatch watch() {
        return watch(Instant.now());
    }

    public VaultWatch watch(Instant now) {
        int live = 0;
        List<VaultNodeReport> reports = new ArrayList<>();
        List<TokenLifetime> tokens = new ArrayList<>();
        for (Node node : nodes) {
            int used = Math.max(node.inFlight.get(), 0);
            live += used;
            reports.add(new VaultNodeReport(node.address, node.role.get().label(), used, node.max));
            tokens.add(new TokenLifetime(node.address, node.session.remainingSeconds(now)));
        }
        return new VaultWatch(live, vaultSize, reports, tokens, healthLabel());
    }

    private <T> T attemptNodes(boolean write, String missingMessage, Function<Node, T> block) {
        List<VaultEndpoint> ordered = VaultRouting.candidates(endpoints(), cursor.getAndIncrement(), write);
        if (ordered.isEmpty()) {
            throw new VaultLoginException(missingMessage);
        }
        VaultLoginException last = null;
        for (VaultEndpoint endpoint : ordered) {
            Node node = node(endpoint.address());
            try {
                return lease(node, () -> block.apply(node));
            } catch (VaultLoginException e) {
                if (Thread.currentThread().isInterrupted()) {
                    throw e;
                }
                last = e;
                noteDisconnect(node, e);
            }
        }
        throw last == null ? new VaultLoginException(missingMessage) : last;
    }

    private String healthLabel() {
        if (!probed.get()) {
            return "OK";
        }
        boolean active = false;
        boolean perf = false;
        for (Node node : nodes) {
            VaultNodeRole role = node.role.get();
            if (role == VaultNodeRole.ACTIVE) {
                active = true;
            }
            if (role == VaultNodeRole.PERF) {
                perf = true;
            }
        }
        if (active) {
            return "OK";
        }
        if (perf) {
            return "DEGRADED";
        }
        return "FAILED";
    }

    /** 호출이 Vault 까지 닿지 못한 경우만 역할을 갱신한다. 토큰이 없는 실패는 그대로 둔다. */
    private static void noteDisconnect(Node node, VaultLoginException error) {
        if (error.status() == null && error.getCause() != null) {
            node.role.set(VaultNodeRole.fromFailure(error));
        }
    }

    private static VaultToken cachedToken(Node node) {
        VaultToken token = node.session.current();
        if (token == null) {
            throw new VaultLoginException("Vault 로그인이 필요합니다");
        }
        return token;
    }

    private List<VaultEndpoint> endpoints() {
        List<VaultEndpoint> endpoints = new ArrayList<>();
        for (Node node : nodes) {
            endpoints.add(new VaultEndpoint(
                    node.address,
                    node.role.get(),
                    node.inFlight.get(),
                    node.max,
                    node.healthMs.get()
            ));
        }
        return endpoints;
    }

    private Node node(String address) {
        for (Node node : nodes) {
            if (node.address.equals(address)) {
                return node;
            }
        }
        throw new VaultLoginException("활성 Vault 클러스터가 없습니다");
    }

    private static <T> T lease(Node node, java.util.function.Supplier<T> block) {
        node.inFlight.incrementAndGet();
        try {
            return block.get();
        } finally {
            node.inFlight.decrementAndGet();
        }
    }

    private static final class Node {
        private final String address;
        private final int max;
        private final VaultSession session;
        private final AtomicReference<VaultNodeRole> role = new AtomicReference<>(VaultNodeRole.UNKNOWN);
        private final AtomicLong healthMs = new AtomicLong(Long.MAX_VALUE);
        private final AtomicInteger inFlight = new AtomicInteger();

        private Node(String address, int max, VaultSession session) {
            this.address = address;
            this.max = max;
            this.session = session;
        }
    }
}
