# MVP 4. Client와 권한

- 기준: `docs/vault_security_management_v0.2.md`
- 대상: `witcom-secret-manager`
- 선행: MVP 1부터 3

목표: 인증된 Client의 허용 `resource_ref`와 동작을 메모리에서 판단한다.

작업:

- `GET /auth/client`가 Client와 허용 `resource_ref`를 반환한다.
- 권한은 읽기, 발급, 갱신, 폐기와 비활성화다.
- 허용되지 않은 `resource_ref`를 막는다.
- 인증 모듈은 KV 값과 SSH 서명을 호출하지 않는다.
- 권한 데이터는 인증, KV, SSH 객체의 필드에 넣지 않는다.

완료:

- [ ] 허용된 Client와 거부된 `resource_ref`가 확인된다.
