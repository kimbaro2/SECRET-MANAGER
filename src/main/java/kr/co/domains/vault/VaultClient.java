package kr.co.domains.vault;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import kr.co.http.CallContext;
import kr.co.http.HttpTrace;
import tools.jackson.databind.node.ObjectNode;

public final class VaultClient implements VaultTransport, AutoCloseable {
    private final VaultSettings settings;
    private final ReentrantLock gate = new ReentrantLock();
    private final AtomicBoolean closed = new AtomicBoolean();
    private HttpClient http;

    public VaultClient(VaultSettings settings, ClientTls initial) {
        this.settings = settings;
        this.http = open(initial);
    }

    @Override
    public VaultToken login(CallContext call, String address) {
        URI uri = settings.loginUri(address);
        HttpResponse<String> response = roundTrip(call, "POST", uri, current -> {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(3))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(settings.loginBody()))
                    .build();
            return send(current, request);
        });
        if (response.statusCode() != 200) {
            throw VaultLoginException.rejected("Vault 로그인이 거부되었습니다", response.statusCode(), response.body());
        }
        return VaultToken.parse(response.body());
    }

    @Override
    public IssuedCertificate issue(CallContext call, VaultToken token, String commonName, String address) {
        URI uri = settings.issueUri(address);
        HttpResponse<String> response = roundTrip(call, "POST", uri, current -> {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(3))
                    .header("Content-Type", "application/json")
                    .header("X-Vault-Token", token.value())
                    .POST(HttpRequest.BodyPublishers.ofString(settings.issueBody(commonName)))
                    .build();
            return send(current, request);
        });
        if (response.statusCode() != 200) {
            throw VaultLoginException.rejected("Secret Zero 재발급이 거부되었습니다", response.statusCode(), response.body());
        }
        return IssuedCertificate.parse(response.body());
    }

    @Override
    public ObjectNode read(CallContext call, VaultToken token, String kvPath, String address) {
        URI uri = settings.kvUri(address, kvPath);
        HttpResponse<String> response = roundTrip(call, "GET", uri, current -> {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(3))
                    .header("X-Vault-Token", token.value())
                    .GET()
                    .build();
            return send(current, request);
        });
        if (response.statusCode() != 200) {
            throw VaultLoginException.rejected("KV 조회가 거부되었습니다", response.statusCode(), response.body());
        }
        return KvData.parse(response.body());
    }

    @Override
    public List<String> list(CallContext call, VaultToken token, String address) {
        URI uri = settings.kvListUri(address);
        HttpResponse<String> response = roundTrip(call, "LIST", uri, current -> {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(3))
                    .header("X-Vault-Token", token.value())
                    .method("LIST", HttpRequest.BodyPublishers.noBody())
                    .build();
            return send(current, request);
        });
        if (response.statusCode() == 404) {
            return List.of();
        }
        if (response.statusCode() != 200) {
            throw VaultLoginException.rejected("KV 목록 조회가 거부되었습니다", response.statusCode(), response.body());
        }
        return KvData.parseList(response.body());
    }

    @Override
    public void create(CallContext call, VaultToken token, String kvPath, ObjectNode data, String address) {
        write(call, token, kvPath, data, address, 0, "KV 생성이 거부되었습니다");
    }

    @Override
    public void update(CallContext call, VaultToken token, String kvPath, ObjectNode data, String address) {
        write(call, token, kvPath, data, address, null, "KV 갱신이 거부되었습니다");
    }

    @Override
    public void delete(CallContext call, VaultToken token, String kvPath, String address) {
        URI uri = settings.kvUri(address, kvPath);
        HttpResponse<String> response = roundTrip(call, "DELETE", uri, current -> {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(3))
                    .header("X-Vault-Token", token.value())
                    .DELETE()
                    .build();
            return send(current, request);
        });
        int status = response.statusCode();
        if (status != 200 && status != 204 && status != 404) {
            throw VaultLoginException.rejected("KV 삭제가 거부되었습니다", status, response.body());
        }
    }

    @Override
    public String sign(
            CallContext call,
            VaultToken token,
            String publicKey,
            String principal,
            String mount,
            String role,
            String address
    ) {
        URI uri = settings.signUri(address, mount, role);
        String body = settings.signBody(publicKey, principal);
        HttpResponse<String> response = roundTrip(call, "POST", uri, current -> {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(3))
                    .header("Content-Type", "application/json")
                    .header("X-Vault-Token", token.value())
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            return send(current, request);
        });
        if (response.statusCode() != 200) {
            throw VaultLoginException.rejected("SSH 서명이 거부되었습니다", response.statusCode(), response.body());
        }
        return SshCertificate.parse(response.body());
    }

    @Override
    public int health(CallContext call, String address) {
        URI uri = settings.healthUri(address);
        HttpResponse<String> response = roundTrip(call, "GET", uri, current -> {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(2))
                    .GET()
                    .build();
            return send(current, request);
        });
        return response.statusCode();
    }

    public void reload() {
        ClientTls next = ClientTls.load(settings.caPath(), settings.certPath(), settings.keyPath());
        HttpClient previous;
        gate.lock();
        try {
            previous = http;
            http = open(next);
        } finally {
            gate.unlock();
        }
        previous.close();
    }

    @Override
    public void close() {
        gate.lock();
        try {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            http.close();
        } finally {
            gate.unlock();
        }
    }

    private void write(
            CallContext call,
            VaultToken token,
            String kvPath,
            ObjectNode data,
            String address,
            Integer cas,
            String failure
    ) {
        URI uri = settings.kvUri(address, kvPath);
        String body = kvWriteBody(data, cas);
        HttpResponse<String> response = roundTrip(call, "POST", uri, current -> {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(3))
                    .header("Content-Type", "application/json")
                    .header("X-Vault-Token", token.value())
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            return send(current, request);
        });
        int status = response.statusCode();
        if (status != 200 && status != 204) {
            throw VaultLoginException.rejected(failure, status, response.body());
        }
    }

    private String kvWriteBody(ObjectNode data, Integer cas) {
        ObjectNode body = Jsons.object();
        body.set("data", data);
        if (cas != null) {
            body.putObject("options").put("cas", cas);
        }
        return Jsons.write(body);
    }

    private HttpResponse<String> roundTrip(
            CallContext call,
            String method,
            URI uri,
            Function<HttpClient, HttpResponse<String>> block
    ) {
        call.announceVault();
        long started = System.nanoTime();
        HttpResponse<String> response;
        try {
            response = send(block);
        } catch (VaultLoginException e) {
            HttpTrace.info(
                    HttpTrace.VAULT_LOGGER,
                    call,
                    HttpTrace.vaultLine(method, uri.getPath(), serverOf(uri), null, elapsedMs(started))
            );
            throw e;
        }
        HttpTrace.info(
                HttpTrace.VAULT_LOGGER,
                call,
                HttpTrace.vaultLine(method, uri.getPath(), serverOf(uri), response.statusCode(), elapsedMs(started))
        );
        return response;
    }

    private <T> T send(Function<HttpClient, T> block) {
        gate.lock();
        try {
            return block.apply(http);
        } finally {
            gate.unlock();
        }
    }

    private static HttpClient open(ClientTls tls) {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(3))
                .sslContext(tls.context())
                .sslParameters(ClientTls.parameters())
                .build();
    }

    private static HttpResponse<String> send(HttpClient current, HttpRequest request) {
        try {
            return current.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new VaultLoginException("Vault에 연결하지 못했습니다", e);
        } catch (VaultLoginException e) {
            throw e;
        } catch (Exception e) {
            throw new VaultLoginException("Vault에 연결하지 못했습니다", e);
        }
    }

    private static long elapsedMs(long started) {
        return (System.nanoTime() - started) / 1_000_000;
    }

    private static String serverOf(URI uri) {
        String host = uri.getHost();
        if (host == null) {
            return "-";
        }
        return uri.getPort() == -1 ? host : host + ":" + uri.getPort();
    }
}
