# MVP 7. 감사와 장애

- 기준: `docs/vault_security_management_v0.2.md`
- 대상: `witcom-secret-manager`
- 선행: MVP 5. SSH 감사가 필요하면 MVP 6 이후 같은 기록에 넣는다.

목표: 발급과 접근을 Request ID로 남기고, 비밀값 없이 장애 동작을 확인한다.

작업:

- `X-Request-Id`를 감사 기록에 남긴다.
- `GET /audit-logs` 응답에 JWT, Vault 토큰, Secret, 개인키가 없다.
- Vault 장애 시 스냅샷을 유지할지 여부는 항목별로 적용한다.
- Call Logging 플러그인은 넣지 않는다.

완료:

- [ ] 감사 조회에서 비밀값이 보이지 않는다.
- [ ] Vault가 응답하지 않을 때 정한 스냅샷 동작이 확인된다.
