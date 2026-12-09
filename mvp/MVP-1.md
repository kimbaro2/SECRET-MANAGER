# MVP 1. HTTP 호출과 수신

- 기준: `docs/vault_security_management_v0.2.md`
- 대상: `witcom-secret-manager`
- 런타임: Spring Boot 4, 내장 Tomcat, JDK 25, 가상 스레드. 프로세스는 하나다.

목표: app{N}이 WSM에 HTTP로 요청하고 응답을 받는다.

작업:

- JDK 툴체인을 25로 올린다.
- 수신은 Spring Boot 내장 Tomcat으로 연다.
- 샘플 라우트 하나로 요청과 응답을 확인한다.
- 가상 스레드를 켠다.
- 힙 옵션은 `-Xms256m -Xmx256m`, G1, `MaxMetaspaceSize=128m`, `MaxDirectMemorySize=64m`, 힙 덤프 끄기다.

완료:

- [ ] HTTP 요청 한 번과 응답 한 번이 확인된다.
- [ ] 설정 파일을 읽지 않는다.

이번 MVP에서 하지 않음: JWT, Vault.
