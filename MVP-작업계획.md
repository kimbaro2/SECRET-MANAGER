# WSM MVP 작업계획

- 기준: `docs/vault_security_management_v0.2.md`, `동작-체크리스트.md`
- 대상: `witcom-secret-manager`
- 런타임: Spring Boot 4, 내장 Tomcat, JDK 25, 가상 스레드. 프로세스는 하나다.
- MVP 1부터 3을 확인한 뒤에 MVP 4부터 진행한다.
- 로그 암호화, Database Secrets Engine, PKI, Transit, SQLite, H2는 이 계획에 넣지 않는다.

| MVP | 문서 | 목표 |
|---|---|---|
| 1 | [mvp/MVP-1.md](mvp/MVP-1.md) | HTTP 호출과 수신 |
| 2 | [mvp/MVP-2.md](mvp/MVP-2.md) | JWT 검증 |
| 3 | [mvp/MVP-3.md](mvp/MVP-3.md) | Vault 로그인 |
| 4 | [mvp/MVP-4.md](mvp/MVP-4.md) | Client와 권한 |
| 5 | [mvp/MVP-5.md](mvp/MVP-5.md) | KV 스냅샷 |
| 6 | [mvp/MVP-6.md](mvp/MVP-6.md) | Signed SSH |
| 7 | [mvp/MVP-7.md](mvp/MVP-7.md) | 감사와 장애 |
