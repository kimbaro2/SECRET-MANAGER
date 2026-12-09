package kr.co;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.co.domains.adapter.Adapter;
import kr.co.domains.vault.Jsons;
import kr.co.domains.vault.KvData;
import kr.co.domains.vault.VaultLoginException;
import kr.co.domains.wsm.KvListResult;
import kr.co.domains.wsm.KvOperationResult;
import kr.co.domains.wsm.RegisterResult;
import kr.co.http.CallContext;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

class AdapterTest {
    @Test
    void 목록은_Vault에서_가져오고_실패한_저장은_기존_값을_남긴다() {
        int[] generation = {0};
        Set<String>[] fail = new Set[]{Set.of("cmss-db")};
        List<String>[] listed = new List[]{List.of("mariadb-db", "cmss-db")};
        Adapter adapter = new Adapter(
                (call, path) -> {
                    if (fail[0].contains(path)) {
                        throw new VaultLoginException("연결 실패");
                    }
                    return obj("id", path, "pw", "v" + generation[0]);
                },
                call -> listed[0]
        );
        adapter.store();
        assertEquals(List.of("mariadb-db"), adapter.paths());
        assertEquals(obj("id", "mariadb-db", "pw", "v0"), adapter.fields("mariadb-db"));
        assertNull(adapter.fields("cmss-db"));

        fail[0] = Set.of();
        generation[0] = 1;
        adapter.store();
        assertEquals(obj("id", "mariadb-db", "pw", "v1"), adapter.fields("mariadb-db"));
        assertEquals(obj("id", "cmss-db", "pw", "v1"), adapter.fields("cmss-db"));

        fail[0] = Set.of("cmss-db");
        generation[0] = 2;
        adapter.store();
        assertEquals(obj("id", "mariadb-db", "pw", "v2"), adapter.fields("mariadb-db"));
        assertEquals(obj("id", "cmss-db", "pw", "v1"), adapter.fields("cmss-db"));

        listed[0] = List.of("mariadb-db");
        adapter.store();
        assertEquals(List.of("mariadb-db"), adapter.paths());

        ObjectNode parsed = KvData.parse("""
                {"data":{"data":{"id":"a","pw":"b","n":1,"A":{"A":"123","B":"456"}},"metadata":{"version":1}}}""");
        assertEquals("{\"id\":\"a\",\"pw\":\"b\",\"n\":1,\"A\":{\"A\":\"123\",\"B\":\"456\"}}", parsed.toString());
        assertEquals(List.of("mariadb-db", "cmss-db"), KvData.parseList("""
                {"data":{"keys":["mariadb-db","cmss-db/","cmss-db"]}}"""));

        CallContext call = CallContext.background();
        assertEquals(RegisterResult.FAILED, adapter.register(call, "cmss-db"));
        assertEquals(List.of("mariadb-db"), adapter.paths());
        fail[0] = Set.of();
        assertEquals(RegisterResult.STORED, adapter.register(call, "other-db"));
        assertEquals(List.of("mariadb-db", "other-db"), adapter.paths());
        assertEquals(Jsons.object("{\"id\":\"other-db\",\"pw\":\"v2\"}"), adapter.fields("other-db"));
    }

    @Test
    void 목록_조회는_메모리를_바꾸지_않는다() {
        VaultLoginException[] failure = {null};
        Adapter adapter = new Adapter(call -> {
            if (failure[0] != null) {
                throw failure[0];
            }
            return List.of("mariadb-db", "cmss-db");
        });
        assertEquals(
                new KvListResult.Listed(List.of("cmss-db", "mariadb-db")),
                adapter.vaultPaths(CallContext.background())
        );
        assertEquals(List.of(), adapter.paths());
        failure[0] = new VaultLoginException("허용되지 않음", 403);
        assertEquals(new KvListResult.Forbidden(), adapter.vaultPaths(CallContext.background()));
        failure[0] = new VaultLoginException("Vault에 연결하지 못했습니다");
        assertEquals(new KvListResult.Failed(), adapter.vaultPaths(CallContext.background()));
        assertEquals(List.of(), adapter.paths());
    }

    @Test
    void Vault_성공_후에만_CRUD_결과를_메모리에_반영한다() {
        boolean[] conflict = {false};
        boolean[] forbidden = {false};
        Map<String, ObjectNode> values = new LinkedHashMap<>();
        Adapter adapter = new Adapter(
                (call, path, data) -> {
                    if (forbidden[0]) {
                        throw new VaultLoginException("허용되지 않음", 403);
                    }
                    if (values.containsKey(path) || conflict[0]) {
                        throw new VaultLoginException("중복", 400);
                    }
                    values.put(path, data);
                },
                (call, path, data) -> {
                    if (forbidden[0]) {
                        throw new VaultLoginException("허용되지 않음", 403);
                    }
                    values.put(path, data);
                },
                (call, path) -> values.remove(path)
        );
        CallContext call = CallContext.background();
        ObjectNode data = obj("id", "db-user", "pw", "db-pass");
        assertEquals(KvOperationResult.OK, adapter.create(call, "mariadb-db", data));
        assertEquals(data, adapter.fields("mariadb-db"));
        assertEquals(KvOperationResult.CONFLICT, adapter.create(call, "mariadb-db", data));
        assertEquals(data, adapter.fields("mariadb-db"));

        ObjectNode replacement = obj("id", "other-user", "pw", "other-pass");
        assertEquals(KvOperationResult.OK, adapter.update(call, "mariadb-db", replacement));
        assertEquals(replacement, adapter.fields("mariadb-db"));

        forbidden[0] = true;
        assertEquals(KvOperationResult.FORBIDDEN, adapter.update(call, "mariadb-db", data));
        assertEquals(replacement, adapter.fields("mariadb-db"));

        forbidden[0] = false;
        assertEquals(KvOperationResult.OK, adapter.delete(call, "mariadb-db"));
        assertEquals(List.of(), adapter.paths());
        assertEquals(KvOperationResult.OK, adapter.delete(call, "mariadb-db"));
    }

    private static ObjectNode obj(String... entries) {
        ObjectNode node = Jsons.object();
        for (int index = 0; index < entries.length; index += 2) {
            node.put(entries[index], entries[index + 1]);
        }
        return node;
    }
}
