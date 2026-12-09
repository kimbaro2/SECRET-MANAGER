# WSM 기술명세서

## 문서 정보

| 항목 | 내용 |
|---|---|
| 문서명 | WSM 기술명세서 |
| 시스템 | Witcom Secret Manager (WSM) |
| 구현 기준 | `witcom-secret-manager` |
| 버전 | 0.5 |
| 상태 | 초안 |
| 문서번호 | 협의 필요 |

## 개정 이력

| 버전 | 일자 | 개정 내용 |
|---|---|---|
| 0.1 | 2026-12-08 | 초안. 클라이언트·Vault 인터페이스, HMEM, 스케줄러 |
| 0.2 | 2026-12-08 | API 명세 상세, HMEM JSON 예시, 사양, 운영, 초기 배포 체크리스트 |
| 0.3 | 2026-12-08 | 9절을 동작 체크리스트로 나눔. 초기 동작 전 설정, 기능 검증 |
| 0.4 | 2026-12-08 | 랩용 스웨거 화면. `swagger.enabled`로 같은 포트에 켠다. SSH 세션은 열지 않는다 |
| 0.5 | 2026-12-08 | 스웨거 접속 주소. `Responding at` 다음 줄의 URL |

## 1. 개요

### 1.1 목적

본 문서는 Vault 서버를 원본으로 둘 때 WSM의 동작을 규정한다. WSM은 Vault 앞의 시크릿 게이트웨이이다.

WSM을 두는 목적은 다음 세 가지이다.

- AI에 취약점이 노출되지 않도록 하고, 차세대 보안 아키텍처를 적용한다.
- 보안업체가 제공하는 Secret Manager를 도입할 때 발생할 수 있는 비용 리스크를 줄인다.
- 운영 중 서드파티와 연계할 때 연동 작업으로 발생할 수 있는 매몰비용을 줄인다.

### 1.2 적용 범위

다음을 규정한다.

- 클라이언트와 WSM이 주고받는 API
- WSM과 Vault가 주고받는 API
- HMEM 데이터세트와 갱신 규칙
- 스케줄러의 동작 규칙과 주기 설정 키
- 기동 전에 관리자·클라이언트와 합의할 항목
- WSM 사양, 운영 유의사항, 동작 체크리스트

### 1.3 적용하지 않는 범위

- Vault 클러스터 구축, 정책 작성, 시크릿 엔진 설치
- 클라이언트가 Vault를 직접 호출하는 방식
- Database Secrets Engine, Lease 발급·폐기, 감사 로그 API
- 대상 서버 `sshd` 접속. 클라이언트는 SSH 사용자 인증서를 WSM HTTP 응답으로 받는다

Vault 운영 서버는 이미 구축되어 있고, 연동을 위한 인증정보는 협의가 완료되었다고 가정한다.

### 1.4 규격의 읽는 법

본문의 「한다」는 규격이다. 절 3과 절 6.3의 「협의 필요」는 키가 정해진 미결 값이며, 적힌 숫자는 랩 예시이다. 그 숫자를 제품 기준값으로 보지 않는다.

호출은 한 방향이다. 상대의 응답만 돌아오며, 콜백 API는 없다.

### 1.5 용어

| 용어 | 정의 |
|---|---|
| 클라이언트 | GIP, EMS, VVIS 등 WSM HTTP만 호출하는 시스템 |
| Vault 서버 | 시크릿 원본. WSM만 호출한다 |
| HMEM | WSM 힙의 서빙 캐시. KV 스냅샷과 SSH 서빙 맵 |
| JWT | WSM이 클라이언트에 발급하는 접속 토큰. Vault 토큰이 아니다 |
| Secret Zero | WSM이 Vault에 접속할 때 쓰는 클라이언트 인증서 |
| `kv_path` | KV v2 마운트 `secret` 아래의 한 구간 이름 |

### 1.6 참조

| 문서 | 관계 |
|---|---|
| `src/main/resources/application.yaml` | `vault` 설정 키의 구현 |
| `api/클라이언트-WSM.md` | 클라이언트 API 상세. 본 문서와 어긋나면 본 문서의 스케줄러·HMEM 규격을 따른다 |
| `api/WSM-Vault.md` | Vault API 상세. 본 문서와 어긋나면 본 문서의 스케줄러·HMEM 규격을 따른다 |

## 2. 구성

```mermaid
flowchart LR
  C[클라이언트]
  W[WSM]
  V[Vault서버]

  C -->|"HTTP JWT"| W
  W -->|"TLS 1.3 Cert Auth"| V
```

```mermaid
sequenceDiagram
  participant C as 클라이언트
  participant W as WSM
  participant V as Vault서버

  W->>V: 헬스 로그인 KV SSH Secret Zero
  V-->>W: 토큰 HMEM
  C->>W: JWT KV SSH인증서
  W-->>C: 응답
```

WSM은 단일 프로세스이다. 내부는 API(`route`), HMEM(`adapter`), 스케줄러이다. 클라이언트 요청은 API, Wsm, adapter 순으로 처리한다. Wsm은 Vault를 호출하지 않는다. 로그인, 헬스, Secret Zero는 스케줄러가 Vault를 호출한다.

사이트 주소는 코드에 두지 않고 `application.yaml`의 `vault`에 둔다. YAML에 이름을 적어도 Vault에 마운트나 role이 생기지는 않는다.

## 3. 사전 합의

기동 전에 다음을 합의하고, 받은 값을 `vault` 설정에 둔다.

| ID | 합의 상대 | 항목 | 규격 | 설정 키 | 랩 예시 |
|---|---|---|---|---|---|
| AGR-01 | Vault 관리자 | 노드 | `호스트:포트`. 여러 대면 쉼표. Raft가 나뉘면 정책과 SSH role은 각 노드에 둔다 | `address` | 협의 필요 |
| AGR-02 | Vault 관리자 | Cert Auth | 마운트 이름과 로그인 role 이름 | `mount`, `role` | 협의 필요 |
| AGR-03 | Vault 관리자 | 신원 | Vault TLS 검증 CA, 클라이언트 인증서, 개인키. 최초 1회 배치 후 사람이 pem을 다시 넣지 않는다 | `caPath`, `certPath`, `keyPath` | 협의 필요 |
| AGR-04 | Vault 관리자 | 보관본 | 활성 pem과 다른 경로. 활성 파일이 없으면 되돌린 뒤 재발급한다 | `custodyCertPath`, `custodyKeyPath`, `replaceMissingPem` | 협의 필요 |
| AGR-05 | Vault 관리자 | 토큰 수명 | TTL은 요청하지 않는다. 로그인 응답 `lease_duration`을 쓴다. 남은 시간이 임계 이하이면 재로그인한다 | `tokenRenewBeforeSeconds` | 3560초. 협의 필요 |
| AGR-06 | Vault 관리자 | KV | 마운트 이름은 `secret`(KV v2)으로 고정한다. 경로 범위는 role 정책이 정한다. WSM은 경로 목록을 코드에 두지 않는다 | 정책 | 협의 필요 |
| AGR-07 | Vault 관리자 | SSH | 마운트, role, `계정@호스트`. role은 Vault에 만든다. 인증서 TTL은 SSH 갱신 주기보다 길다 | `ssh`, `sshKeyType` | 협의 필요 |
| AGR-08 | Vault 관리자 | Secret Zero | 발급 마운트와 role. 인증서 TTL은 PKI role 값이다. 발급 요청에 `ttl`을 보내지 않는다 | `pkiMount`, `renewPercent` | `renewPercent` 70. 협의 필요 |
| AGR-09 | 클라이언트 | 수신 | `http://{wsm}:{port}/api/v1`. mTLS를 쓰지 않는다 | 포트 | 8080. 협의 필요 |
| AGR-10 | 클라이언트 | Client ID | 등록된 ID만 JWT를 발급한다 | 등록 값 | `witcom`. 협의 필요 |
| AGR-11 | 클라이언트 | JWT 만료 | 발급 시각부터 만료한다. 재시작하면 서명 키가 바뀌고 이전 JWT는 `401`이다 | 만료 | 15분. 협의 필요 |

## 4. API 명세

`/`와 `/json/kotlinx-serialization`은 샘플이다. 본 규격의 API가 아니다.

`/swagger`는 클라이언트 API가 아니다. `application.yaml`의 `swagger.enabled`가 참일 때만 연다. 없거나 거짓이면 그 경로는 없다. 참·거짓이 아니면 기동하지 않는다. 수신은 API와 같은 HTTP이고 mTLS를 쓰지 않는다. 포트도 API와 같다.

| 항목 | 규격 |
|---|---|
| 화면 | `http://{host}:{port}/swagger` |
| 로그 | `Responding at` 다음 줄에 `(with swagger http://{host}:{port}/swagger)`. `{host}:{port}`는 그 앞줄의 주소이다 |
| 호출 | 이 절의 HTTP만 호출한다. IF-C-01로 JWT를 받은 뒤 Authorize에 토큰만 넣는다 |
| SSH | IF-C-09는 `private_key`와 `signed_key`까지이다. 대상 서버 SSH 세션은 열지 않는다 |

랩에서 `Responding at`이 `http://127.0.0.1:8080`이면 화면은 `http://127.0.0.1:8080/swagger`이다. 이 주소는 랩 예시이다.

### 4.1 클라이언트와 WSM

방향은 클라이언트 요청, WSM 응답뿐이다. 클라이언트는 Vault를 호출하지 않는다.

| 항목 | 규격 |
|---|---|
| Base URL | `http://{wsm}:{port}/api/v1` |
| `Content-Type` | 본문이 있으면 `application/json` |
| `Authorization` | IF-C-01 이후 `Bearer {JWT}` |
| `X-Request-Id` | UUID이면 그 값을 응답 헤더에 돌려준다. 아니거나 없으면 WSM이 만든다 |
| JWT `sub` | Client ID. 본문이나 쿼리의 `client_id`로 Client를 바꾸지 않는다 |
| JWT `iss`, `aud` | `wsm` |
| JWT 서명 | HMAC-SHA256. 키는 기동 시 32바이트 난수이고 힙에만 둔다 |
| 로그 | JWT, 서명 키, Secret 값을 남기지 않는다. 접근 로그는 메서드, 경로, 클라이언트 주소, 상태, 소요, Request ID만 남긴다 |

`kv_path`는 슬래시와 `..`가 없는 한 구간이어야 한다. 마운트 이름과 Vault 주소는 받지 않는다.

#### IF-C-01 `POST /api/v1/auth/token`

Client에 묶인 JWT를 발급한다. `Authorization`은 없다. Vault와 HMEM을 쓰지 않는다.

요청:

```json
{ "client_id": "witcom" }
```

| 필드 | 필수 | 규격 |
|---|---|---|
| `client_id` | 예 | 등록된 Client ID. 앞뒤 공백은 버린다 |

응답 `200`:

```json
{ "token": "{JWT}" }
```

| 상태 | 조건 | 본문 |
|---|---|---|
| 400 | `client_id`가 없음 또는 공백 | 없음 |
| 401 | 등록되지 않은 Client | 없음 |

#### IF-C-02 `GET /api/v1/auth/client`

인증된 Client를 반환한다. 쿼리 `client_id`가 있어도 JWT `sub`를 반환한다.

요청 헤더: `Authorization: Bearer {JWT}`

응답 `200`:

```json
{ "client_id": "witcom" }
```

| 상태 | 조건 | 본문 |
|---|---|---|
| 401 | JWT 없음, 서명 불일치, 만료, `sub` 없음 | 없음 |

#### IF-C-03 `GET /api/v1/secrets/kv`

Vault에 있는 `kv_path` 목록을 반환한다. 요청 처리에서 IF-V-04를 호출한다. 응답에 Secret 값은 넣지 않는다. Vault를 읽지 못하면 HMEM 목록으로 대신하지 않는다. HMEM을 바꾸지 않는다.

요청 헤더: `Authorization: Bearer {JWT}`

응답 `200`:

```json
{ "kv_paths": ["cmss-db", "mariadb-db"] }
```

| 상태 | 조건 | 본문 |
|---|---|---|
| 401 | JWT가 유효하지 않음 | 없음 |
| 403 | Vault role에 `secret/metadata/` list 권한이 없음 | 없음 |
| 503 | 그 외 Vault 실패 | 없음 |

#### IF-C-04 `POST /api/v1/secrets/kv`

요청한 `kv_path`를 Vault에서 읽어 HMEM에 등록한다. 응답에는 경로만 넣는다.

요청 헤더: `Authorization: Bearer {JWT}`

요청:

```json
{ "kv_path": "cmss-db" }
```

응답 `200`:

```json
{ "kv_path": "cmss-db" }
```

| 상태 | 조건 | 본문 |
|---|---|---|
| 400 | `kv_path`가 없거나 한 구간이 아님 | 없음 |
| 401 | JWT가 유효하지 않음 | 없음 |
| 404 | Vault에 해당 경로가 없음 | 없음 |
| 503 | Vault 호출 실패. 기존 HMEM은 유지 | 없음 |

#### IF-C-05 `GET /api/v1/secrets/kv/{kv_path}`

HMEM의 KV 스냅샷만 읽는다. 이 요청에서 Vault를 호출하지 않는다.

요청 헤더: `Authorization: Bearer {JWT}`

응답 `200`:

```json
{
  "kv_path": "cmss-db",
  "data": {
    "id": "db-user",
    "pw": "db-pass"
  }
}
```

`data`는 HMEM에 있는 JSON 객체 그대로이다. 필드 이름을 WSM이 정하지 않는다.

| 상태 | 조건 | 본문 |
|---|---|---|
| 400 | `kv_path`가 없거나 한 구간이 아님 | 없음 |
| 401 | JWT가 유효하지 않음 | 없음 |
| 404 | HMEM에 없는 `kv_path` | 없음 |

#### IF-C-06 `POST /api/v1/secrets/kv/{kv_path}`

Vault에 새 KV를 만들고, 성공하면 HMEM에 upsert한다. 요청 본문 전체가 Vault `data`이다. WSM은 JSON 객체인지만 확인하고 필드와 값은 그대로 저장한다. 응답에는 경로만 넣는다.

요청 헤더: `Authorization: Bearer {JWT}`

요청:

```json
{
  "id": "db-user",
  "pw": "db-pass",
  "options": { "pool": 4 }
}
```

중첩 객체, 배열, 숫자, 논리값, `null`도 그대로 저장한다. 최상위가 객체가 아니면 `400`이다.

응답 `201`:

```json
{ "kv_path": "cmss-db" }
```

#### IF-C-07 `PUT /api/v1/secrets/kv/{kv_path}`

Vault의 KV를 전체 교체하고, 성공하면 HMEM에 upsert한다. 요청 본문은 IF-C-06과 같다. 응답 `200`의 본문은 경로만이다.

```json
{ "kv_path": "cmss-db" }
```

#### IF-C-08 `DELETE /api/v1/secrets/kv/{kv_path}`

Vault의 KV를 삭제하고, 성공하면 HMEM에서 제거한다. 요청 본문은 없다. 응답 `200`의 본문은 경로만이다.

```json
{ "kv_path": "cmss-db" }
```

#### IF-C-06, IF-C-07, IF-C-08 공통 상태

| 상태 | 조건 | 본문 |
|---|---|---|
| 200 | 교체 또는 삭제 성공 | 경로 |
| 201 | 생성 성공 | 경로 |
| 400 | `kv_path` 형식 오류, 또는 본문이 JSON 객체가 아님 | 없음 |
| 401 | JWT가 유효하지 않음 | 없음 |
| 403 | Vault role이 해당 경로를 허용하지 않음 | 없음 |
| 404 | Vault에 해당 경로가 없음. 삭제가 이미 없는 경로이면 성공 | 경로 또는 없음 |
| 409 | 생성인데 Vault에 이미 있음 | 없음 |
| 503 | Vault 호출 실패. 기존 HMEM은 유지 | 없음 |

#### IF-C-09 `POST /api/v1/ssh-certificates`

HMEM SSH 서빙 맵만 읽는다. 이 요청에서 Vault를 호출하지 않는다. `target`은 `vault.ssh`에 있는 `계정@호스트`여야 한다.

요청 헤더: `Authorization: Bearer {JWT}`

요청:

```json
{ "target": "ems@10.0.0.1" }
```

| 필드 | 필수 | 규격 |
|---|---|---|
| `target` | 예 | `계정@호스트`. 계정과 호스트는 비어 있으면 안 된다 |

응답 `200`:

```json
{
  "private_key": "-----BEGIN OPENSSH PRIVATE KEY-----\n...\n-----END OPENSSH PRIVATE KEY-----\n",
  "signed_key": "ssh-ed25519-cert-v01@openssh.com AAAA..."
}
```

| 상태 | 조건 | 본문 |
|---|---|---|
| 400 | 본문이 JSON 객체가 아니거나 `target` 형식이 아님 | 없음 |
| 401 | JWT 없음, 서명 불일치, 만료 | 없음 |
| 403 | `target`이 `vault.ssh`에 없음 | 없음 |
| 503 | 서빙 맵에 없음 | 없음 |

### 4.2 WSM과 Vault

방향은 WSM 요청, Vault 응답뿐이다. 클라이언트는 이 경로를 호출하지 않는다.

| 항목 | 규격 |
|---|---|
| Base URL | `https://{host}:{port}/v1/...` |
| 전송 | TLS 1.3, HTTP/1.1. 연결 제한은 3초. 헬스는 2초 |
| 신원 | `certPath`, `keyPath`. 서버 검증은 `caPath` |
| 토큰 | 로그인 외에는 `X-Vault-Token`. 노드마다 힙에만 둔다. 로그와 클라이언트 응답에 넣지 않는다 |
| 쓰기 | ACTIVE만 사용한다. 헬스 전이면 한 번은 시도한다 |
| 읽기, LIST | PERF를 포함한다. ACTIVE가 둘이면 헬스 응답이 짧은 쪽을 먼저 고른다 |
| 로그인 | `schedule.vault_login_check`만 IF-V-02를 호출한다. 그 외는 캐시 토큰만 읽고, 없으면 로그인하지 않고 실패한다 |

#### IF-V-01 `GET /v1/sys/health`

`schedule.vault_health`가 호출한다. 토큰 헤더는 붙이지 않는다. 본문은 읽지 않고 상태 코드만 사용한다.

| 상태 | WSM 역할 |
|---|---|
| 200 | ACTIVE |
| 473 | PERF |
| 429 | STANDBY |
| 503 | SEALED |
| 그 외 | DOWN |
| 시간 초과 | LNGTIME |
| 연결 실패 | DOWN |

#### IF-V-02 `POST /v1/auth/{mount}/login`

Cert Auth 로그인이다. `{mount}`는 `vault.mount`이다. 신원은 TLS 클라이언트 인증서이다. 토큰이 없거나, 만료됐거나, 남은 시간이 `tokenRenewBeforeSeconds` 이하이면 호출한다. TTL은 요청하지 않는다.

요청:

```json
{ "name": "{role}" }
```

응답 `200`에서 WSM이 읽는 필드:

```json
{
  "auth": {
    "client_token": "{vault-token}",
    "lease_duration": 3600
  }
}
```

| 필드 | 규격 |
|---|---|
| `auth.client_token` | 그 노드의 세션 토큰. 비어 있으면 거부한다 |
| `auth.lease_duration` | 초. 0 이하이거나 없으면 거부한다 |

그 외 필드는 무시한다. 실패해도 프로세스와 HTTP 포트는 유지한다. 재로그인에 실패하면 남아 있는 토큰을 유지한다.

#### IF-V-03 `POST /v1/{pki}/issue/{role}`

Secret Zero 재발급이다. `{pki}`는 `vault.pkiMount`, `{role}`는 `vault.role`이다. `schedule.vault_cert_check`만 호출한다. 조건은 수명의 `renewPercent` 이후이면서 만료 전이다. 활성 pem이 없고 보관본이 있으면 되돌린 뒤 수명과 관계없이 재발급한다. 만료된 인증서는 재발급하지 않는다. CA 파일은 바꾸지 않는다. `ttl`은 보내지 않는다.

요청 헤더: `X-Vault-Token`

요청:

```json
{ "common_name": "{현재 인증서의 CN}" }
```

응답 `200`에서 WSM이 읽는 필드:

```json
{
  "data": {
    "certificate": "-----BEGIN CERTIFICATE-----\n...\n-----END CERTIFICATE-----\n",
    "private_key": "-----BEGIN PRIVATE KEY-----\n...\n-----END PRIVATE KEY-----\n"
  }
}
```

| 필드 | 규격 |
|---|---|
| `data.certificate` | `BEGIN CERTIFICATE`가 있는 PEM |
| `data.private_key` | `PRIVATE KEY`가 있는 PEM |

둘 중 하나라도 형식이 아니면 파일을 바꾸지 않는다. CN이 현재 인증서와 같고 인증서와 개인키가 쌍일 때만 활성 파일을 교체하고 TLS를 다시 읽는다.

#### IF-V-04 `LIST /v1/secret/metadata/`

KV v2 경로 이름 목록이다. `schedule.vault_kv`와 IF-C-03이 호출한다. KV v2는 `secret/data/`에 LIST를 지원하지 않는다. 폴더(`이름/`)는 한 구간이 아니면 제외한다.

요청 헤더: `X-Vault-Token`

응답 `200`에서 WSM이 읽는 필드:

```json
{ "data": { "keys": ["cmss-db", "mariadb-db"] } }
```

항목이 없어 Vault가 `404`를 주면 빈 목록으로 본다. 권한이 없으면 `403`이고, IF-C-03은 클라이언트에 `403`을 전한다.

#### IF-V-05 `GET /v1/secret/data/{kv_path}`

KV v2 조회이다. `schedule.vault_kv`와 IF-C-04가 호출한다.

요청 헤더: `X-Vault-Token`

응답 `200`에서 WSM이 읽는 필드:

```json
{
  "data": {
    "data": {
      "id": "db-user",
      "pw": "db-pass"
    }
  }
}
```

`data.data`만 HMEM에 둔다. 그 위 메타데이터는 저장하지 않는다.

#### IF-V-06 `POST /v1/secret/data/{kv_path}`

KV v2 쓰기이다. 쓰기는 ACTIVE만 사용한다. IF-C-06과 IF-C-07이 호출한다.

생성 요청. `options.cas`는 0이다.

```json
{
  "options": { "cas": 0 },
  "data": { "id": "db-user", "pw": "db-pass" }
}
```

교체 요청. `options`는 넣지 않는다.

```json
{ "data": { "id": "db-user", "pw": "db-pass" } }
```

Vault `200` 또는 `204`를 성공으로 본다. CAS 충돌은 클라이언트 `409`, 정책 거부는 `403`, 경로 없음은 `404`, 그 외는 `503`이다. 성공 후에만 HMEM에 upsert한다.

#### IF-V-07 `DELETE /v1/secret/data/{kv_path}`

KV v2 소프트 삭제이다. 쓰기는 ACTIVE만 사용한다. IF-C-08이 호출한다. 요청 본문은 없다. Vault `200`, `204`, `404`를 성공으로 보고 HMEM에서 제거한다. 정책으로 막히면 클라이언트 `403`이다.

#### IF-V-08 `POST /v1/{ssh}/sign/{role}`

SSH 사용자 인증서 서명이다. `{ssh}`와 `{role}`은 `vault.ssh`에서 그 `계정@호스트`가 들어 있는 항목이다. `schedule.vault_ssh`만 호출한다. IF-C-09는 호출하지 않는다. `ttl`은 보내지 않는다. 인증서 TTL은 Vault SSH role 값이다.

요청 헤더: `X-Vault-Token`

요청:

```json
{
  "public_key": "ssh-ed25519 AAAA...",
  "valid_principals": "ems"
}
```

| 필드 | 규격 |
|---|---|
| `public_key` | 스케줄러가 `vault.sshKeyType`으로 만든 공개키. 클라이언트가 보내지 않는다 |
| `valid_principals` | `target`의 `@` 앞 계정 |

응답 `200`에서 WSM이 읽는 필드:

```json
{ "data": { "signed_key": "ssh-ed25519-cert-v01@openssh.com AAAA..." } }
```

`data.signed_key`와 그 요청에서 만든 개인키를 HMEM 서빙 맵에 둔다. 로그에는 넣지 않는다.

## 5. HMEM

HMEM은 힙의 서빙 캐시이다. 시크릿 값은 파일과 로그에 두지 않는다. 재시작하면 비고, 스케줄러가 다시 채운다.

### 5.1 KV 스냅샷

키는 `kv_path`이다. 값은 IF-V-05의 `data.data` JSON 객체이다. 파일로 두지 않는다.

```json
{
  "cmss-db": {
    "id": "db-user",
    "pw": "db-pass",
    "options": { "pool": 4 }
  },
  "mariadb-db": {
    "id": "db-user",
    "pw": "db-pass"
  }
}
```

필드 이름과 값의 종류는 고정하지 않는다. 문자열, 숫자, 논리값, `null`, 객체, 배열을 그대로 둔다.

| ID | 규격 |
|---|---|
| MEM-01 | LIST 성공 후 각 경로를 GET하고, 성공한 것만 upsert한다 |
| MEM-02 | LIST에 없는 경로는 제거한다 |
| MEM-03 | LIST 실패 시 메모리를 바꾸지 않는다 |
| MEM-04 | 개별 GET 실패 시 그 경로의 기존 값을 유지한다 |
| MEM-05 | 클라이언트 쓰기는 Vault 성공 후에만 upsert 또는 제거한다 |

### 5.2 SSH 서빙 맵

키는 `계정@호스트`이다. 값은 `private_key`와 `signed_key`이다. 파일로 두지 않는다. 아래는 서빙 맵 한 장의 예시이다. next 맵은 같은 객체이고, 채운 뒤에 서빙 맵과 통째로 바꾼다.

```json
{
  "ems@10.0.0.1": {
    "private_key": "-----BEGIN OPENSSH PRIVATE KEY-----\n...\n-----END OPENSSH PRIVATE KEY-----\n",
    "signed_key": "ssh-ed25519-cert-v01@openssh.com AAAA..."
  },
  "sms@10.0.0.2": {
    "private_key": "-----BEGIN OPENSSH PRIVATE KEY-----\n...\n-----END OPENSSH PRIVATE KEY-----\n",
    "signed_key": "ssh-ed25519-cert-v01@openssh.com AAAA..."
  }
}
```

| ID | 규격 |
|---|---|
| MEM-06 | 스케줄러가 카탈로그 대상마다 키를 만들고 서명한 뒤 next를 채우고 serving을 통째로 교체한다 |
| MEM-07 | 서명에 실패한 대상은 이전 serving 값을 유지한다 |
| MEM-08 | IF-C-09는 serving만 읽는다 |
| MEM-09 | 키는 `계정@호스트`이다. 호스트만 쓰면 같은 주소의 계정이 덮인다 |

HMEM이 아닌 힙에는 노드별 Vault 토큰과 JWT HMAC 키를 둔다.

## 6. 스케줄러

Vault가 없어도 HTTP 수신은 연다. KV 조회와 SSH 인증서 API는 캐시에 값이 있으면 응답한다.

### 6.1 규칙

| ID | 이름 | 주기 키 | 규격 | 실패 시 |
|---|---|---|---|---|
| SCH-01 | `schedule.vault_health` | `checkIntervalSeconds` | 노드 역할과 응답 시간을 기록한다 | HTTP 유지 |
| SCH-02 | `schedule.vault_login_check` | `checkIntervalSeconds` | 토큰이 없거나 남은 시간이 `tokenRenewBeforeSeconds` 이하이면 재로그인한다. 로그인 API의 유일한 호출자이다 | 기존 토큰 유지 |
| SCH-03 | `schedule.vault_kv` | `checkIntervalSeconds` | LIST와 GET으로 KV 스냅샷을 맞춘다. 캐시 토큰만 사용한다 | 메모리 유지 |
| SCH-04 | `schedule.vault_cert_check` | `checkIntervalSeconds` | 수명의 `renewPercent`가 지났고 만료 전이면 pem을 재발급한다. 활성 pem이 없고 보관본이 있으면 되돌린 뒤 재발급한다. 만료된 인증서는 재발급하지 않는다 | 기존 pem 유지 |
| SCH-05 | `schedule.vault_ssh` | `sshRefreshIntervalSeconds` | SSH 서빙 맵을 갱신한다. 캐시 토큰만 사용한다 | 대상별 이전 값 유지 |
| SCH-06 | KV, SSH | — | 토큰이 없으면 로그인하지 않고 그 주기는 실패한다 | — |
| SCH-07 | SSH TTL | — | Vault role의 인증서 TTL은 `sshRefreshIntervalSeconds`보다 길어야 한다 | — |

### 6.2 로그

상태 블록은 기동 직후 한 번 남긴다. 이후에는 IO 스레드 수, 힙 10MB, 스케줄 생존, 인증서 남은 일수, 토큰 남은 시간 60초, 노드 역할, SSH 캐시 수가 바뀔 때만 같은 블록을 다시 남긴다. CPU만 바뀌거나 Vault 풀의 사용 중 연결 수만 바뀌면 다시 남기지 않는다. 시각과 레벨은 첫 줄에만 붙는다. 스케줄 로그의 Request ID와 클라이언트 주소는 `[-|-]`이다. JWT, Vault 토큰 값, PEM, Secret, SSH 개인키는 남기지 않는다.

한 사이클:

```text
2026-12-08 15:50:00.000 INFO  [-|-] kr.co.schedule.RuntimeWatch - WITCOM SECRET MANAGER
- HTTP INBOUND POOL [6/64]
- VAULT SERVICE POOL [6/64]
- VAULT NODES [10.0.0.11:8200 ACTIVE 3/32] [10.0.0.12:8200 DOWN 0/32]
- HMEM [27MB/8044MB]
- USED CPU [0%]
- schedule.vault_health [OK]
- schedule.vault_cert_check [OK]
- schedule.vault_login_check [OK]
- schedule.vault_kv [OK]
- schedule.vault_ssh [OK]
- SECRET ZERO CERT LIFETIME [357] DAYS
- VAULT TOKEN LIFETIME [10.0.0.11:8200 3364s] [10.0.0.12:8200 -]
- SSH CACHE [4/4]
```

괄호 안 숫자는 한 번 남긴 블록의 예이다. 줄 순서와 항목 이름은 규격이다.

### 6.3 랩 예시

다음은 규격이 아니다.

| 키 | 랩 예시 | 상태 |
|---|---|---|
| `checkIntervalSeconds` | 60초 | 협의 필요 |
| `tokenRenewBeforeSeconds` | 3560초 | 협의 필요 |
| `renewPercent` | 70 | 협의 필요 |
| `sshRefreshIntervalSeconds` | 18초 | 협의 필요 |

## 7. 기동

본 절은 WSM 사양이다. WSM은 단일 프로세스이다. Vault 로그인 성공을 기다리지 않고 HTTP를 연다.

| 항목 | 규격 |
|---|---|
| 런타임 | JDK 25 |
| 엔진 | Spring Boot 내장 Tomcat. 요청 처리와 스케줄은 가상 스레드에서 돈다 |
| 수신 | HTTP. mTLS 없음. 구현 포트는 8080이다. AGR-09, 협의 필요 |
| 스웨거 | 절 4의 접속. `swagger.enabled`가 참이면 같은 포트의 `/swagger`. 로그는 `Responding at` 다음 줄 |
| 힙 | `-Xms256m -Xmx256m`, G1 |
| 메타스페이스 | `-XX:MaxMetaspaceSize=128m` |
| 다이렉트 메모리 | `-XX:MaxDirectMemorySize=64m` |
| OOM | `-XX:-HeapDumpOnOutOfMemoryError`. 힙 덤프를 남기지 않는다 |
| 기동 | `./gradlew bootRun`. 메인 클래스는 `kr.co.Main` |
| 설정 | `application.yaml`의 `vault`. 사이트 주소는 코드에 두지 않는다 |
| 저장 | HMEM만 사용한다. SQLite, H2, Redis, 시크릿 파일을 쓰지 않는다 |
| 프로세스 | 둘 이상이면 HMEM과 JWT 서명 키가 프로세스마다 다르다 |

기동 순서는 설정 로드, 없는 활성 pem의 보관본 복구, TLS 로드, 스케줄러 시작, HTTP 수신이다.

## 8. 운영

| ID | 유의사항 |
|---|---|
| OPS-01 | 재시작하면 JWT 서명 키가 바뀐다. 이전 JWT는 `401`이다. 클라이언트는 IF-C-01을 다시 호출한다 |
| OPS-02 | 재시작 직후 HMEM은 비어 있다. 스케줄이 채우기 전에는 IF-C-05가 `404`, IF-C-09가 `503`일 수 있다. HTTP 포트는 열려 있다 |
| OPS-03 | Vault가 죽어도 HTTP는 유지한다. HMEM에 값이 있으면 IF-C-05와 IF-C-09는 응답한다. IF-C-03은 Vault LIST라 실패하면 `503`이다 |
| OPS-04 | KV·SSH 스케줄은 캐시 토큰이 없으면 로그인하지 않고 그 주기는 실패한다. 기존 HMEM은 유지한다 |
| OPS-05 | 재로그인이 실패해도 남아 있는 Vault 토큰은 유지한다 |
| OPS-06 | 활성 pem은 최초 배치 후 사람이 다시 넣지 않는다. 파일이 없으면 보관본으로 되돌린 뒤 Secret Zero가 재발급한다. 보관본까지 없으면 재발급하지 않는다. CA 파일은 바꾸지 않는다 |
| OPS-07 | Vault SSH 인증서 TTL은 `sshRefreshIntervalSeconds`보다 길어야 한다. 짧으면 서빙 맵의 인증서가 다음 갱신 전에 만료된다 |
| OPS-08 | `tokenRenewBeforeSeconds`가 토큰 TTL에 가까우면 거의 매 주기 재로그인한다. 값은 AGR-05이며 협의 필요이다 |
| OPS-09 | 로그, 접근 로그, 상태 블록에 JWT, Vault 토큰, PEM, Secret, SSH 개인키, 서명 키를 남기지 않는다 |
| OPS-10 | 클라이언트는 Vault URL, Vault 토큰, WSM pem을 다루지 않는다 |
| OPS-11 | Raft가 나뉜 노드는 정책과 SSH role을 노드마다 둔다. YAML에 이름을 적어도 Vault에 role이 생기지는 않는다 |
| OPS-12 | SSH 인증서가 만료되면 새 SSH 접속만 실패한다. 이미 열린 세션은 유지된다 |

## 9. 동작 체크리스트

초기 동작 전에 설정을 확인하고, 기동 후 기능 검증에서 아래 항목을 본다.

### 9.1 초기 동작 전 설정

| ID | 항목 | 확인 |
|---|---|---|
| CHK-01 | 노드 | `vault.address`가 `호스트:포트`이다. IP:PORT 형태로 입력하며 여러 대인 경우 쉼표로 연속해서 작성한다. |
| CHK-02 | Cert Auth | `vault.mount`, `vault.role`은 Vault Mount 규칙과 Role을 관리자와 협의한다. |
| CHK-03 | 신원 | `caPath`, `certPath`, `keyPath`는 Vault 서버 관리자에게 받아야 한다. |
| CHK-04 | 토큰·주기 | `tokenRenewBeforeSeconds`, `checkIntervalSeconds`, `renewPercent`, `sshRefreshIntervalSeconds`는 토큰 갱신, 확인 주기, 인증서 갱신 비율, SSH 갱신 주기를 관리자와 협의하고 입력한다. |
| CHK-05 | KV 정책 | `secret/metadata/` list와 `secret/data/` 읽기·쓰기 권한을 Vault 관리자에게 받는다. Raft가 나뉘면 노드마다 같은 정책을 둔다. |
| CHK-06 | SSH | `vault.ssh`의 mount, role, `계정@호스트`를 Vault 관리자와 협의한다. SSH 인증서 TTL은 `sshRefreshIntervalSeconds`보다 길게 받는다. |
| CHK-07 | Secret Zero | `pkiMount`와 role은 WSM 인증서 발급용으로 Vault 관리자에게 받는다. 발급 요청에는 `ttl`을 넣지 않는다. |
| CHK-08 | 수신·Client | 수신 포트, Client ID, JWT 만료는 클라이언트와 협의한다. 런타임은 절 7의 JDK와 힙 옵션을 따른다. |

### 9.2 기능 검증

| ID | 항목 | 확인 |
|---|---|---|
| CHK-09 | HTTP 수신 | 기동 후 Vault 로그인 성공을 기다리지 않고 HTTP 포트가 열리는지 본다. CIO가 HTTP 요청에 응답하는지 확인한다. |
| CHK-10 | 상태 블록 | 기동 직후 `WITCOM SECRET MANAGER` 블록 한 사이클을 본다. 스케줄 다섯, 토큰 남은 시간, `SSH CACHE [채워진 수/대상 수]`가 있고 비밀값은 없는지 확인한다. |
| CHK-11 | 로그인 | `schedule.vault_login_check`만 Vault 로그인을 호출하는지 본다. 클라이언트 요청마다 로그인하지 않는지, 실패해도 프로세스가 유지되는지 확인한다. |
| CHK-12 | JWT | `POST /api/v1/auth/token`은 등록된 Client만 토큰을 주는지 본다. 이후 API는 Bearer JWT가 없으면 거부하고, 재시작 후 이전 JWT도 거부하는지 확인한다. |
| CHK-13 | KV 목록·등록 | `GET /api/v1/secrets/kv`는 경로 이름만 반환하는지 본다. 권한 없음과 Vault 실패를 구분하고, `POST /api/v1/secrets/kv` 응답에는 경로만 있는지 확인한다. |
| CHK-14 | KV 조회 | `GET /api/v1/secrets/kv/{kv_path}`는 HMEM의 `data`를 반환하는지 본다. 이 요청에서 Vault를 호출하지 않는지, 없는 경로는 거부하는지 확인한다. |
| CHK-15 | KV 쓰기 | 생성·교체·삭제 성공 응답에 경로만 있는지 본다. Vault 성공 후에만 HMEM이 바뀌는지, 필드 이름을 `id`와 `pw`로 고정하지 않는지 확인한다. |
| CHK-16 | SSH | `schedule.vault_ssh`가 서빙 맵을 채운 뒤 `POST /api/v1/ssh-certificates`가 `private_key`와 `signed_key`를 주는지 본다. 이 요청에서 Vault를 호출하지 않는지, 목록에 없는 대상과 맵에 없는 대상을 구분하는지 확인한다. |
| CHK-17 | 로그 | 접근 로그에 메서드, 경로, 클라이언트 주소, 상태, 소요, Request ID만 있는지 본다. JWT, Vault 토큰, PEM, Secret, SSH 개인키가 없는지 확인한다. |
