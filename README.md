# witcom-secret-manager

Vault 앞단의 시크릿 게이트웨이입니다. 클라이언트는 이 프로세스의 HTTP API만 호출하고, Vault 호출은 WSM이 TLS 클라이언트 인증서로 대신합니다.

수신은 Spring Boot 내장 Tomcat입니다. 요청 처리와 스케줄 대기는 JDK 25 가상 스레드에서 합니다. 패키지는 `kr.co`, `kr.co.route`, `kr.co.schedule`, `kr.co.http`, `kr.co.domains.wsm`, `kr.co.domains.adapter`, `kr.co.domains.vault`입니다.

## 실행

| 명령 | 설명 |
|---|---|
| `./gradlew test` | 테스트 |
| `./gradlew bootRun` | 서버 기동. 포트 8080 |
| `./gradlew bootJar` | 실행 JAR |

`bootRun`은 힙 256MB, G1, 메타스페이스 128MB, 다이렉트 메모리 64MB로 띄웁니다. `java -jar`로 띄울 때는 같은 JVM 옵션을 실행 환경에 둡니다.

메인 클래스는 `kr.co.Main`입니다. Vault 주소와 인증서 경로는 `src/main/resources/application.yaml`의 `vault`입니다. `swagger.enabled`가 참이면 `http://{host}:8080/swagger`가 열립니다.
