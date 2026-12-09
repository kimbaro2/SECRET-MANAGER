# 클라이언트 → WSM API

- 대상: app{N} 이 WSM 을 호출하는 HTTP
- 구현 기준: `witcom-secret-manager`
- Vault 경로와 토큰은 이 문서에 없다. WSM 이 Vault 를 호출하는 규격은 `WSM-Vault.md` 이다.

WSM 수신은 HTTP 이다. mTLS 는 쓰지 않는다. 기본 포트는 8080 이다.

```text
http://{wsm-host}:8080/api/v1
```

`/` 와 `/json/kotlinx-serialization` 은 샘플이다. 이 규격의 API 가 아니다.

## 스웨거

랩에서 이 문서의 API 를 호출하는 화면이다. 이 규격의 API 가 아니다. `application.yaml` 의 `swagger.enabled` 가 `true` 일 때만 연다. 없거나 `false` 이면 경로가 없다. 수신은 API 와 같은 HTTP 이고 mTLS 는 쓰지 않는다.

```text
http://{wsm-host}:8080/swagger
```

기동 로그 `Responding at` 다음 줄에 `(with swagger http://{host}:{port}/swagger)` 가 남는다. `{host}:{port}` 는 그 앞줄의 주소이다. 랩에서 앞줄이 `http://127.0.0.1:8080` 이면 화면은 `http://127.0.0.1:8080/swagger` 이다.

`POST /api/v1/auth/token` 으로 JWT 를 받은 뒤 Authorize 에 토큰만 넣는다. 화면이 Bearer 를 붙인다. `POST /api/v1/ssh-certificates` 는 `private_key` 와 `signed_key` 까지이고, 대상 서버로 SSH 세션을 열지 않는다.

## 공통

| 항목 | 값 |
|---|---|
| `Content-Type` | 본문이 있으면 `application/json` |
| `Authorization` | 토큰 발급 이후 `Bearer {JWT}` |
| `X-Request-Id` | UUID. 있으면 그 값을 쓰고, 없거나 UUID 가 아니면 WSM 이 만든다. 응답 헤더에 같은 값을 돌려준다 |

JWT:

| 클레임 | 값 |
|---|---|
| `sub` | Client ID. 현재 등록 값은 `witcom` |
| `iss` | `wsm` |
| `aud` | `wsm` |
| 서명 | HMAC-SHA256. 키는 기동 시 32바이트 난수이고 힙에만 있다 |
| 만료 | 발급 시각부터 15분 |

Client 판별은 JWT `sub` 만 사용한다. Body 나 쿼리의 `client_id` 는 다른 Client 가 되지 않는다. 재시작하면 서명 키가 바뀌고 이전 JWT 는 거부된다.

로그에는 JWT, 서명 키, Secret 값을 남기지 않는다. 접근 로그는 메서드, 경로, 클라이언트 주소, 상태, 소요, Request ID 만 남긴다. 요청 처리에서 Vault 를 호출하면 `received` 줄, Vault 줄, 응답 줄 순서로 같은 Request ID 로 남긴다.

## 구현된 API

### POST /api/v1/auth/token

Client 에 묶인 JWT 를 발급한다. `Authorization` 은 없다.

요청:

```json
{ "client_id": "witcom" }
```

| 필드 | 필수 | 설명 |
|---|---|---|
| `client_id` | 예 | 등록된 Client ID. 앞뒤 공백은 버린다 |

응답 `200`:

```json
{ "token": "{JWT}" }
```

| 상태 | 조건 | 본문 |
|---|---|---|
| 400 | `client_id` 가 없음 또는 공백 | 없음 |
| 401 | 등록되지 않은 Client | 없음 |

### GET /api/v1/auth/client

인증된 Client 를 반환한다.

요청 헤더: `Authorization: Bearer {JWT}`

응답 `200`:

```json
{ "client_id": "witcom" }
```

| 상태 | 조건 | 본문 |
|---|---|---|
| 401 | JWT 없음, 서명 불일치, 만료, `sub` 없음 | 없음 |

쿼리 `client_id` 가 있어도 JWT 의 `sub` 를 반환한다.

## KV CRUD 규격

마운트는 `secret` 으로 고정한다. 클라이언트가 고르는 값은 `kv_path` 하나다. Java 샘플과 같이 `mariadb-db`, `cmss-db` 같은 한 구간이다. WSM 코드는 허용 경로 목록이나 접두어를 두지 않는다. 접근할 수 있는 경로는 Vault 로그인 role 정책이 결정한다.

### GET /api/v1/secrets/kv

Vault에 등록된 전체 `kv_path` 를 반환한다. 요청 처리에서 Vault metadata LIST를 호출한다. 응답에 `fields` 와 Secret 값은 포함하지 않는다.

요청 헤더: `Authorization: Bearer {JWT}`

응답 `200`:

```json
{
  "kv_paths": ["mariadb-db", "cmss-db", "other-db"]
}
```

`other-db`는 Vault에만 있고 아직 WSM 메모리에 등록되지 않았을 수 있다. 필요한 경로는 `POST /api/v1/secrets/kv`로 등록할 수 있다.

Vault를 읽지 못하면 메모리 목록으로 대신하지 않고 그 실패를 그대로 전한다. 목록 조회는 메모리를 바꾸지 않는다.

| 상태 | 조건 | 본문 |
|---|---|---|
| 401 | JWT 가 유효하지 않음 | 없음 |
| 403 | Vault role 정책에 `secret/metadata/` list 권한이 없음. 로그에는 권한 미설정만 남긴다 | 없음 |
| 503 | Vault 연결 실패, 봉인, 읽을 수 있는 노드 없음 등 그 외 Vault 실패 | 없음 |

### POST /api/v1/secrets/kv

요청한 `kv_path` 를 Vault에서 읽어 메모리에 등록한다. 응답에는 경로 이름만 넣는다. `fields` 는 반환하지 않는다.

요청 헤더: `Authorization: Bearer {JWT}`

요청:

```json
{ "kv_path": "mariadb-db" }
```

`kv_path` 는 슬래시와 `..` 가 없는 한 구간이다.

응답 `200`:

```json
{ "kv_path": "mariadb-db" }
```

| 상태 | 조건 |
|---|---|
| 400 | `kv_path` 가 없거나 한 구간이 아님 |
| 401 | JWT 가 유효하지 않음 |
| 404 | Vault 에 해당 경로가 없음 |
| 503 | Vault 호출 실패. 기존 메모리는 유지 |

### GET /api/v1/secrets/kv/{kv_path}

이미 메모리에 있는 KV 스냅샷만 읽는다. 이 요청 처리에서 Vault 를 호출하지 않는다. 접근 로그는 클라이언트 줄 하나다.

요청 헤더: `Authorization: Bearer {JWT}`

`{kv_path}` 는 슬래시와 `..` 가 없는 한 구간이다. 예: `/api/v1/secrets/kv/mariadb-db`. 마운트 이름이나 Vault 주소는 받지 않는다.

응답 `200`:

```json
{
  "kv_path": "mariadb-db",
  "data": {
    "id": "db-user",
    "pw": "db-pass"
  }
}
```

`data` 는 메모리 스냅샷에 들어 있는 Vault `data` 그대로다. 이 조회는 Vault 를 다시 읽지 않는다.

| 상태 | 조건 |
|---|---|
| 400 | `kv_path` 가 없거나 한 구간이 아님 |
| 401 | JWT 가 유효하지 않음 |
| 404 | 스냅샷에 없는 `kv_path` |

### POST /api/v1/secrets/kv/{kv_path}

Vault에 새 KV를 만들고, 성공하면 메모리에 upsert 한다. 요청 본문 전체가 Vault의 `data`다. WSM은 JSON 객체인지 여부만 확인하고, 필드 이름과 값은 그대로 저장한다. 응답에는 경로 이름만 넣고 값을 반환하지 않는다.

요청 헤더: `Authorization: Bearer {JWT}`

요청:

```json
{
  "A": {
    "A": "123",
    "B": "456"
  },
  "id": "db-user",
  "pw": "db-pass"
}
```

중첩 객체, 배열, 숫자, 논리값, `null`도 그대로 저장한다. 최상위가 객체가 아니면 `400`이다.

응답 `201`:

```json
{ "kv_path": "mariadb-db" }
```

### PUT /api/v1/secrets/kv/{kv_path}

Vault의 KV를 전체 교체하고, 성공하면 메모리에 upsert 한다. 요청 본문은 POST 생성과 같다. 응답은 `200` 이며, 본문은 경로 이름만 담는다.

### DELETE /api/v1/secrets/kv/{kv_path}

Vault의 KV를 삭제하고, 성공하면 메모리의 항목도 제거한다. 응답은 `200` 이며, 본문은 경로 이름만 담는다.

### CRUD 공통 상태

| 상태 | 조건 |
|---|---|
| 200 | 수정 또는 삭제 성공 |
| 201 | 신규 생성 성공 |
| 400 | `kv_path` 형식이 잘못되었거나 본문이 JSON 객체가 아님 |
| 401 | JWT 가 유효하지 않음 |
| 403 | Vault role 정책이 해당 경로를 허용하지 않음 |
| 404 | Vault에 해당 경로가 없음. 삭제 요청이 이미 없는 경로인 경우는 성공으로 본다 |
| 409 | 생성 요청인데 Vault에 이미 있음 |
| 503 | Vault 호출 실패. 기존 메모리는 유지 |

필드 이름과 값을 클라이언트가 보낸다. WSM은 `id` 와 `pw` 로 고정하지 않는다. Secret 값은 응답과 로그에 남기지 않는다.

### POST /api/v1/ssh-certificates

WSM이 `vault.sshKeyType`으로 키 쌍을 만들고 공개키를 Vault로 서명한 뒤, 개인키와 사용자 인증서를 반환한다. 암호 방식은 `ed25519`, `rsa`, `ecdsa-p256`이다. 두 값은 응답 후 보관하지 않으며 KV 스냅샷과 로그에 넣지 않는다. 접속은 클라이언트가 한다.

요청 헤더: `Authorization: Bearer {JWT}`

```json
{ "target": "ems@121.124.125.219" }
```

| 필드 | 필수 | 설명 |
|---|---|---|
| `target` | 예 | `계정@호스트`. `application.yaml`의 `vault.ssh`에 있는 항목만 서명한다 |

응답 `200`:

```json
{
  "private_key": "-----BEGIN OPENSSH PRIVATE KEY-----\n...",
  "signed_key": "ssh-ed25519-cert-v01@openssh.com AAAA..."
}
```

| 상태 | 조건 | 본문 |
|---|---|---|
| 400 | 본문이 JSON 객체가 아니거나 `target` 형식이 아님 | 없음 |
| 401 | JWT 없음, 서명 불일치, 만료 | 없음 |
| 403 | `target`이 설정에 없거나 Vault 가 계정 또는 권한을 거부 | 없음 |
| 503 | 캐시 토큰이 없거나 활성 노드가 없거나 Vault 호출 실패 | 없음 |

`ttl` 은 보내지 않는다. 인증서 TTL 은 Vault SSH role 값을 따른다. 대상마다 요청을 한 번씩 보낸다.

## 이 규격에 없는 API

- 감사 `GET /api/v1/audit-logs`
- Database Secrets Engine, Lease 발급, Lease 폐기
- 클라이언트가 Vault URL 을 직접 호출하는 API
