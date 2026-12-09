# MVP 2. JWT 검증

- 기준: `docs/vault_security_management_v0.2.md`
- 대상: `witcom-secret-manager`
- 선행: MVP 1

목표: WSM이 Client에 묶인 JWT를 발급하고, 이후 요청에서 그 JWT만으로 인증한다.

작업:

- 기동할 때 서명 키를 난수로 만들어 힙에만 둔다. 재시작하면 키가 바뀌고, 이전 JWT는 모두 무효다.
- 고정 문자열 `secret`은 제거한다.
- `POST /auth/token`으로 JWT를 발급한다.
- 이후 요청은 `Authorization: Bearer {JWT}`가 없으면 거부한다.
- Client ID는 `witcom` 하나다. app{N}이 이 값을 같이 쓴다. JWT 클레임에서 읽고, Body의 `client_id`, `server_id`, `service_id`는 권한 근거로 쓰지 않는다.
- 등록되지 않은 Client의 발급을 막고, 만료된 JWT를 거부한다.
- 검증과 라우팅은 요청을 받은 가상 스레드 하나에서 이어진다.
- 서명 키와 토큰을 로그에 남기지 않는다.
- WSM이 재시작되면 app{N}은 `POST /auth/token`으로 JWT를 다시 받는다.

완료:

- [ ] 발급, 정상 요청, JWT 없음, 만료, 등록되지 않은 Client가 각각 확인된다.
- [ ] 프로세스를 재시작하면 이전 JWT가 거부된다.

이번 MVP에서 하지 않음: Vault 호출, `resource_ref` 인가. 인가에 쓸 Client 목록의 적재 위치는 발급 차단이 동작하는 범위에서만 둔다.
