package kr.co;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.auth0.jwt.JWT;
import com.auth0.jwt.exceptions.SignatureVerificationException;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.co.domains.vault.Jsons;
import kr.co.domains.wsm.KvBoard;
import kr.co.domains.wsm.KvListResult;
import kr.co.domains.wsm.KvOperationResult;
import kr.co.domains.wsm.RegisterResult;
import kr.co.domains.wsm.SigningKey;
import kr.co.domains.wsm.SshCatalog;
import kr.co.domains.wsm.SshRole;
import kr.co.domains.wsm.SshSign;
import kr.co.http.CallContext;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

class AuthTest {
    @Test
    void 등록된_Client는_JWT를_받고_그_클레임으로_조회된다() throws Exception {
        ApiHarness api = ApiHarness.open();
        String token = issue(api, "witcom");
        MvcResult me = api.mvc.perform(get("/api/v1/auth/client").param("client_id", "other").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        assertEquals("witcom", jsonField(me.getResponse().getContentAsString(), "client_id"));
    }

    @Test
    void JWT가_없으면_거부한다() throws Exception {
        ApiHarness api = ApiHarness.open();
        api.mvc.perform(get("/api/v1/auth/client")).andExpect(status().isUnauthorized());
    }

    @Test
    void SSH_서명은_서빙_맵의_개인키와_인증서를_반환한다() throws Exception {
        ApiHarness api = ApiHarness.open(
                new kr.co.domains.adapter.Adapter(),
                target -> {
                    if ("ems@121.124.125.219".equals(target)) {
                        return new SshSign.Signed(
                                "-----BEGIN OPENSSH PRIVATE KEY-----\nA\n-----END OPENSSH PRIVATE KEY-----\n",
                                "ssh-ed25519-cert-v01@openssh.com AAAA"
                        );
                    }
                    return new SshSign.Failed();
                },
                new SshCatalog(List.of(new SshRole("ems-ssh", "ssh", List.of("ems@121.124.125.219"))))
        );
        String token = issue(api, "witcom");
        MvcResult response = api.mvc.perform(post("/api/v1/ssh-certificates")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target\":\"ems@121.124.125.219\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertEquals("ssh-ed25519-cert-v01@openssh.com AAAA", jsonField(response.getResponse().getContentAsString(), "signed_key"));
        assertTrue(jsonField(response.getResponse().getContentAsString(), "private_key").contains("BEGIN OPENSSH PRIVATE KEY"));
        api.mvc.perform(post("/api/v1/ssh-certificates")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target\":\"ems@121.124.125.219\"}"))
                .andExpect(status().isOk());
        api.mvc.perform(post("/api/v1/ssh-certificates")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target\":\"nobody@10.0.0.1\"}"))
                .andExpect(status().isForbidden());
        api.mvc.perform(post("/api/v1/ssh-certificates")).andExpect(status().isUnauthorized());
    }

    @Test
    void 등록되지_않은_Client는_발급되지_않는다() throws Exception {
        ApiHarness api = ApiHarness.open();
        api.mvc.perform(post("/api/v1/auth/token").contentType(MediaType.APPLICATION_JSON).content("{\"client_id\":\"unknown\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 만료된_JWT는_거부한다() throws Exception {
        ApiHarness api = ApiHarness.open();
        String expired = JWT.create()
                .withSubject("witcom")
                .withIssuer("wsm")
                .withAudience("wsm")
                .withExpiresAt(Date.from(Instant.now().minusSeconds(60)))
                .sign(api.signingKey.algorithm());
        api.mvc.perform(get("/"));
        api.mvc.perform(get("/api/v1/auth/client").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void kv_path_목록은_값_없이_반환한다() throws Exception {
        Map<String, ObjectNode> values = new LinkedHashMap<>();
        values.put("mariadb-db", obj());
        values.put("cmss-db", obj());
        ApiHarness api = ApiHarness.open(new MemoryBoard(values), target -> new SshSign.Failed(), new SshCatalog(List.of()));
        String token = issue(api, "witcom");
        MvcResult response = api.mvc.perform(get("/api/v1/secrets/kv").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode paths = Jsons.parse(response.getResponse().getContentAsString()).get("kv_paths");
        assertEquals(List.of("mariadb-db", "cmss-db"), texts(paths));
        assertTrue(!response.getResponse().getContentAsString().contains("pw"));
    }

    @Test
    void kv_값은_메모리에_있는_항목만_반환한다() throws Exception {
        Map<String, ObjectNode> values = new LinkedHashMap<>();
        values.put("mariadb-db", obj("id", "db-user", "pw", "db-pass"));
        ApiHarness api = ApiHarness.open(new MemoryBoard(values), target -> new SshSign.Failed(), new SshCatalog(List.of()));
        String token = issue(api, "witcom");
        MvcResult found = api.mvc.perform(get("/api/v1/secrets/kv/mariadb-db").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        assertEquals(Jsons.parse("{\"kv_path\":\"mariadb-db\",\"data\":{\"id\":\"db-user\",\"pw\":\"db-pass\"}}"), Jsons.parse(found.getResponse().getContentAsString()));
        api.mvc.perform(get("/api/v1/secrets/kv/cmss-db").header("Authorization", "Bearer " + token)).andExpect(status().isNotFound());
        api.mvc.perform(get("/api/v1/secrets/kv/a..b").header("Authorization", "Bearer " + token)).andExpect(status().isBadRequest());
    }

    @Test
    void POST로_등록한_kv_path만_조회된다() throws Exception {
        ApiHarness api = ApiHarness.open(new RegisterBoard(), target -> new SshSign.Failed(), new SshCatalog(List.of()));
        String token = issue(api, "witcom");
        MvcResult registered = api.mvc.perform(post("/api/v1/secrets/kv")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kv_path\":\"mariadb-db\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertEquals("{\"kv_path\":\"mariadb-db\"}", registered.getResponse().getContentAsString());
        assertTrue(!registered.getResponse().getContentAsString().contains("pw"));
        MvcResult listed = api.mvc.perform(get("/api/v1/secrets/kv").header("Authorization", "Bearer " + token)).andReturn();
        assertEquals("{\"kv_paths\":[\"mariadb-db\"]}", listed.getResponse().getContentAsString());
        api.mvc.perform(post("/api/v1/secrets/kv").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content("{\"kv_path\":\"a..b\"}"))
                .andExpect(status().isBadRequest());
        api.mvc.perform(post("/api/v1/secrets/kv").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content("{\"kv_path\":\"missing-db\"}"))
                .andExpect(status().isNotFound());
        api.mvc.perform(post("/api/v1/secrets/kv").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content("{\"kv_path\":\"down-db\"}"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void KV_CRUD를_마치고_경로만_조회한다() throws Exception {
        ApiHarness api = ApiHarness.open(new CrudBoard(), target -> new SshSign.Failed(), new SshCatalog(List.of()));
        String token = issue(api, "witcom");
        MvcResult created = api.mvc.perform(post("/api/v1/secrets/kv/mariadb-db")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"A\":{\"A\":\"123\",\"B\":\"456\"},\"id\":\"db-user\",\"pw\":\"db-pass\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String createdBody = created.getResponse().getContentAsString();
        assertEquals("{\"kv_path\":\"mariadb-db\"}", createdBody);
        assertTrue(!createdBody.contains("pw"));
        assertTrue(!createdBody.contains("db-pass"));
        assertTrue(!createdBody.contains("123"));
        MvcResult listed = api.mvc.perform(get("/api/v1/secrets/kv").header("Authorization", "Bearer " + token)).andReturn();
        assertEquals("{\"kv_paths\":[\"mariadb-db\"]}", listed.getResponse().getContentAsString());
        MvcResult updated = api.mvc.perform(put("/api/v1/secrets/kv/mariadb-db")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"other-user\",\"pw\":\"other-pass\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertEquals("{\"kv_path\":\"mariadb-db\"}", updated.getResponse().getContentAsString());
        MvcResult replaced = api.mvc.perform(get("/api/v1/secrets/kv/mariadb-db").header("Authorization", "Bearer " + token)).andReturn();
        assertEquals(
                Jsons.parse("{\"kv_path\":\"mariadb-db\",\"data\":{\"id\":\"other-user\",\"pw\":\"other-pass\"}}"),
                Jsons.parse(replaced.getResponse().getContentAsString())
        );
        api.mvc.perform(post("/api/v1/secrets/kv/mariadb-db")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"third-user\",\"pw\":\"third-pass\"}"))
                .andExpect(status().isConflict());
        api.mvc.perform(post("/api/v1/secrets/kv/empty-db")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[]"))
                .andExpect(status().isBadRequest());
        MvcResult deleted = api.mvc.perform(delete("/api/v1/secrets/kv/mariadb-db").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        assertEquals("{\"kv_path\":\"mariadb-db\"}", deleted.getResponse().getContentAsString());
        api.mvc.perform(get("/api/v1/secrets/kv/mariadb-db").header("Authorization", "Bearer " + token)).andExpect(status().isNotFound());
    }

    @Test
    void 목록_조회는_Vault에_있는_전체_경로를_반환한다() throws Exception {
        Map<String, ObjectNode> values = new LinkedHashMap<>();
        values.put("mariadb-db", obj());
        ApiHarness api = ApiHarness.open(
                new VaultListBoard(values, new KvListResult.Listed(List.of("cmss-db", "mariadb-db", "other-db"))),
                target -> new SshSign.Failed(),
                new SshCatalog(List.of())
        );
        String token = issue(api, "witcom");
        MvcResult response = api.mvc.perform(get("/api/v1/secrets/kv").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        assertEquals("{\"kv_paths\":[\"cmss-db\",\"mariadb-db\",\"other-db\"]}", response.getResponse().getContentAsString());
        assertTrue(!response.getResponse().getContentAsString().contains("fields"));
    }

    @Test
    void Vault_목록_조회가_실패하면_메모리로_덮지_않고_실패를_전한다() throws Exception {
        Map<String, ObjectNode> values = new LinkedHashMap<>();
        values.put("mariadb-db", obj());
        ApiHarness api = ApiHarness.open(new VaultListBoard(values, new KvListResult.Forbidden()), target -> new SshSign.Failed(), new SshCatalog(List.of()));
        String token = issue(api, "witcom");
        MvcResult forbidden = api.mvc.perform(get("/api/v1/secrets/kv").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andReturn();
        assertTrue(!forbidden.getResponse().getContentAsString().contains("mariadb-db"));
    }

    @Test
    void Vault_연결_실패는_503으로_전한다() throws Exception {
        Map<String, ObjectNode> values = new LinkedHashMap<>();
        values.put("mariadb-db", obj());
        ApiHarness api = ApiHarness.open(new VaultListBoard(values, new KvListResult.Failed()), target -> new SshSign.Failed(), new SshCatalog(List.of()));
        String token = issue(api, "witcom");
        MvcResult response = api.mvc.perform(get("/api/v1/secrets/kv").header("Authorization", "Bearer " + token))
                .andExpect(status().isServiceUnavailable())
                .andReturn();
        assertTrue(!response.getResponse().getContentAsString().contains("mariadb-db"));
    }

    @Test
    void kv_path_목록은_JWT_없이_거부한다() throws Exception {
        ApiHarness.open().mvc.perform(get("/api/v1/secrets/kv")).andExpect(status().isUnauthorized());
    }

    @Test
    void 재시작으로_바뀐_서명_키는_이전_JWT를_거부한다() {
        SigningKey first = new SigningKey();
        SigningKey second = new SigningKey();
        String token = JWT.create()
                .withSubject("witcom")
                .withIssuer("wsm")
                .withAudience("wsm")
                .withExpiresAt(Date.from(Instant.now().plusSeconds(60)))
                .sign(first.algorithm());
        var verifier = JWT.require(second.algorithm()).withIssuer("wsm").withAudience("wsm").build();
        assertThrows(SignatureVerificationException.class, () -> verifier.verify(token));
    }

    private static String issue(ApiHarness api, String clientId) throws Exception {
        MvcResult response = api.mvc.perform(post("/api/v1/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"client_id\":\"" + clientId + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String token = jsonField(response.getResponse().getContentAsString(), "token");
        assertTrue(!token.isBlank());
        return token;
    }

    private static final class RegisterBoard implements KvBoard {
        private final Set<String> stored = new LinkedHashSet<>();

        @Override
        public List<String> paths() {
            return List.copyOf(stored);
        }

        @Override
        public ObjectNode fields(String path) {
            return stored.contains(path) ? obj("id", "hidden") : null;
        }

        @Override
        public RegisterResult register(CallContext call, String path) {
            return switch (path) {
                case "missing-db" -> RegisterResult.UNKNOWN;
                case "down-db" -> RegisterResult.FAILED;
                default -> {
                    stored.add(path);
                    yield RegisterResult.STORED;
                }
            };
        }
    }

    private static final class CrudBoard implements KvBoard {
        private final Map<String, ObjectNode> values = new LinkedHashMap<>();

        @Override
        public List<String> paths() {
            return values.keySet().stream().sorted().toList();
        }

        @Override
        public ObjectNode fields(String path) {
            return values.get(path);
        }

        @Override
        public RegisterResult register(CallContext call, String path) {
            values.put(path, obj("id", "hidden"));
            return RegisterResult.STORED;
        }

        @Override
        public KvOperationResult create(CallContext call, String path, ObjectNode data) {
            if (values.containsKey(path)) {
                return KvOperationResult.CONFLICT;
            }
            values.put(path, data);
            return KvOperationResult.OK;
        }

        @Override
        public KvOperationResult update(CallContext call, String path, ObjectNode data) {
            if (!values.containsKey(path)) {
                return KvOperationResult.MISSING;
            }
            values.put(path, data);
            return KvOperationResult.OK;
        }

        @Override
        public KvOperationResult delete(CallContext call, String path) {
            values.remove(path);
            return KvOperationResult.OK;
        }
    }

    private static final class MemoryBoard implements KvBoard {
        private final Map<String, ObjectNode> values;

        private MemoryBoard(Map<String, ObjectNode> values) {
            this.values = values;
        }

        @Override
        public List<String> paths() {
            return List.copyOf(values.keySet());
        }

        @Override
        public ObjectNode fields(String path) {
            return values.get(path);
        }
    }

    private static final class VaultListBoard implements KvBoard {
        private final Map<String, ObjectNode> values;
        private final KvListResult vault;

        private VaultListBoard(Map<String, ObjectNode> values, KvListResult vault) {
            this.values = values;
            this.vault = vault;
        }

        @Override
        public List<String> paths() {
            return values.keySet().stream().sorted().toList();
        }

        @Override
        public ObjectNode fields(String path) {
            return values.get(path);
        }

        @Override
        public KvListResult vaultPaths(CallContext call) {
            return vault;
        }
    }

    private static String jsonField(String body, String name) {
        return Jsons.parse(body).get(name).asString();
    }

    private static List<String> texts(JsonNode array) {
        java.util.ArrayList<String> values = new java.util.ArrayList<>();
        for (JsonNode item : array) {
            values.add(item.asString());
        }
        return values;
    }

    private static ObjectNode obj(String... entries) {
        ObjectNode node = Jsons.object();
        for (int index = 0; index < entries.length; index += 2) {
            node.put(entries[index], entries[index + 1]);
        }
        return node;
    }
}
