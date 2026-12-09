package kr.co

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kr.co.domains.adapter.Adapter
import kr.co.domains.vault.KvData
import kr.co.domains.vault.VaultLoginException
import kr.co.domains.wsm.KvListResult
import kr.co.domains.wsm.KvOperationResult
import kr.co.domains.wsm.RegisterResult
import kr.co.http.CallContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AdapterTest {
    @Test
    fun `목록은 Vault에서 가져오고 실패한 저장은 기존 값을 남긴다`() = runBlocking {
        var generation = 0
        var fail = setOf("cmss-db")
        var listed = listOf("mariadb-db", "cmss-db")
        val adapter = Adapter(
            readKv = { _, path ->
                if (path in fail) throw VaultLoginException("연결 실패")
                obj("id" to path, "pw" to "v$generation")
            },
            listKv = { listed },
        )
        adapter.store()
        assertEquals(listOf("mariadb-db"), adapter.paths())
        assertEquals(obj("id" to "mariadb-db", "pw" to "v0"), adapter.fields("mariadb-db"))
        assertNull(adapter.fields("cmss-db"))

        fail = emptySet()
        generation = 1
        adapter.store()
        assertEquals(obj("id" to "mariadb-db", "pw" to "v1"), adapter.fields("mariadb-db"))
        assertEquals(obj("id" to "cmss-db", "pw" to "v1"), adapter.fields("cmss-db"))

        fail = setOf("cmss-db")
        generation = 2
        adapter.store()
        assertEquals(obj("id" to "mariadb-db", "pw" to "v2"), adapter.fields("mariadb-db"))
        assertEquals(obj("id" to "cmss-db", "pw" to "v1"), adapter.fields("cmss-db"))

        listed = listOf("mariadb-db")
        adapter.store()
        assertEquals(listOf("mariadb-db"), adapter.paths())

        val parsed = KvData.parse("""{"data":{"data":{"id":"a","pw":"b","n":1,"A":{"A":"123","B":"456"}},"metadata":{"version":1}}}""")
        assertEquals("""{"id":"a","pw":"b","n":1,"A":{"A":"123","B":"456"}}""", parsed.toString())
        assertEquals(
            listOf("mariadb-db", "cmss-db"),
            KvData.parseList("""{"data":{"keys":["mariadb-db","cmss-db/","cmss-db"]}}"""),
        )

        val call = CallContext.background()
        assertEquals(RegisterResult.FAILED, adapter.register(call, "cmss-db"))
        assertEquals(listOf("mariadb-db"), adapter.paths())
        fail = emptySet()
        assertEquals(RegisterResult.STORED, adapter.register(call, "other-db"))
        assertEquals(listOf("mariadb-db", "other-db"), adapter.paths())
        assertEquals(
            Json.parseToJsonElement("""{"id":"other-db","pw":"v2"}""").jsonObject,
            adapter.fields("other-db"),
        )
    }

    @Test
    fun `목록 조회는 메모리를 바꾸지 않는다`() = runBlocking {
        var failure: VaultLoginException? = null
        val adapter = Adapter(
            listKv = {
                failure?.let { throw it }
                listOf("mariadb-db", "cmss-db")
            },
        )
        assertEquals(
            KvListResult.Listed(listOf("cmss-db", "mariadb-db")),
            adapter.vaultPaths(CallContext.background()),
        )
        assertEquals(listOf<String>(), adapter.paths())
        failure = VaultLoginException("허용되지 않음", status = 403)
        assertEquals(KvListResult.Forbidden, adapter.vaultPaths(CallContext.background()))
        failure = VaultLoginException("Vault에 연결하지 못했습니다")
        assertEquals(KvListResult.Failed, adapter.vaultPaths(CallContext.background()))
        assertEquals(listOf<String>(), adapter.paths())
    }

    @Test
    fun `Vault 성공 후에만 CRUD 결과를 메모리에 반영한다`() = runBlocking {
        var conflict = false
        var forbidden = false
        val values = mutableMapOf<String, JsonObject>()
        val adapter = Adapter(
            createKv = { _, path, data ->
                if (forbidden) throw VaultLoginException("허용되지 않음", status = 403)
                if (path in values || conflict) {
                    throw VaultLoginException("중복", status = 400)
                }
                values[path] = data
            },
            updateKv = { _, path, data ->
                if (forbidden) throw VaultLoginException("허용되지 않음", status = 403)
                values[path] = data
            },
            deleteKv = { _, path -> values.remove(path) },
        )
        val call = CallContext.background()
        val data = obj("id" to "db-user", "pw" to "db-pass")

        assertEquals(KvOperationResult.OK, adapter.create(call, "mariadb-db", data))
        assertEquals(data, adapter.fields("mariadb-db"))
        assertEquals(KvOperationResult.CONFLICT, adapter.create(call, "mariadb-db", data))
        assertEquals(data, adapter.fields("mariadb-db"))

        val replacement = obj("id" to "other-user", "pw" to "other-pass")
        assertEquals(KvOperationResult.OK, adapter.update(call, "mariadb-db", replacement))
        assertEquals(replacement, adapter.fields("mariadb-db"))

        forbidden = true
        assertEquals(KvOperationResult.FORBIDDEN, adapter.update(call, "mariadb-db", data))
        assertEquals(replacement, adapter.fields("mariadb-db"))

        forbidden = false
        assertEquals(KvOperationResult.OK, adapter.delete(call, "mariadb-db"))
        assertEquals(listOf<String>(), adapter.paths())
        assertEquals(KvOperationResult.OK, adapter.delete(call, "mariadb-db"))
    }

    private fun obj(vararg entries: Pair<String, String>): JsonObject =
        JsonObject(entries.associate { (key, value) -> key to JsonPrimitive(value) })
}
