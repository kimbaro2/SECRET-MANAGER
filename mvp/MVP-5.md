# MVP 5. KV 스냅샷

- 기준: `docs/vault_security_management_v0.2.md`
- 대상: `witcom-secret-manager`
- 선행: MVP 4

목표: 주기 작업이 Vault KV를 동기화해 힙 스냅샷을 만들고, HTTP 조회는 그 스냅샷만 읽는다. KV는 생성·수정·삭제까지 지원한다.

작업:

- `LIST /v1/secret/metadata/`와 `GET /v1/secret/data/{kv_path}`. 응답 `data.data`를 항목의 필드 맵 전체로 본다.
- `POST /v1/secret/data/{kv_path}`는 신규 생성(CAS 0)과 전체 교체에 쓴다. `DELETE /v1/secret/data/{kv_path}`는 소프트 삭제다.
- `POST /secrets/kv`는 요청한 `kv_path`를 Vault에서 읽어 메모리에 등록한다. 응답에는 경로 이름만 있다.
- `POST /secrets/kv/{kv_path}`는 생성, `PUT`은 교체, `DELETE`는 삭제를 호출하고, 성공 후에만 메모리를 upsert 한다.
- `GET /secrets/kv`는 Vault에 있는 전체 경로를 반환하고, `GET /secrets/kv/{kv_path}`는 저장된 경로 이름만 반환한다. `fields` 는 반환하지 않는다.
- 필드 이름과 값은 `id`, `pw`로 고정하지 않는다. Lease와 별도 DB API는 없다.
- Vault 경로는 `kv_path` 뒤에 두며, WSM 코드는 경로를 제한하지 않는다. Vault role 정책이 접근 범위를 정한다.
- 새 스냅샷을 만든 뒤 참조를 교체한다. 진행 중인 조회는 이전 스냅샷으로 끝낸다.
- 이전 스냅샷은 그 요청이 끝나면 GC 대상이다.
- Vault 호출은 MVP 3의 토큰을 쓴다.
- Secret을 로그, 파일, Redis, 메타데이터 DB에 두지 않는다.

완료:

- [ ] 갱신 없이 두 번째 조회가 Vault를 다시 호출하지 않는다.
- [ ] 교체 중 진행 중인 조회가 이전 값으로 응답한다.

갱신 주기와 스냅샷 TTL은 이 MVP에서 정한다.
