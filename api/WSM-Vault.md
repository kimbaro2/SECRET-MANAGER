# WSM → Vault API

- 대상: WSM 이 Vault 를 호출하는 HTTP
- 구현 기준: `witcom-secret-manager`
- app{N} 은 이 경로를 호출하지 않는다. 클라이언트가 WSM 을 호출하는 규격은 `클라이언트-WSM.md` 이다.

주소는 `application.yaml` 의 `vault.address` 이다. `호스트:포트` 이고, 클러스터가 여러 대면 쉼표를 쓴다. 코드에 사이트 주소를 넣지 않는다.

```text
https://{host}:{port}/v1/...
```

## 공통

| 항목 | 값 |
|---|---|
| 프로토콜 | HTTP/1.1 |
| TLS | TLS 1.3. 서버 검증은 `caPath`, 클라이언트 인증서는 `certPath` 와 `keyPath` |
| 연결 시간 제한 | 3초. `/v1/sys/health` 는 2초 |
| 토큰 헤더 | 필요한 호출만 `X-Vault-Token` |
| 본문 | JSON 이면 `Content-Type: application/json` |

토큰은 노드(주소)마다 힙에만 둔다. 로그, 파일, 클라이언트 응답에 넣지 않는다. PEM 과 요청·응답 본문도 로그에 넣지 않는다.

Vault HTTP 한 번이 접근 로그 한 줄이다. 클라이언트 요청이 없으면 Request ID 는 그 스케줄 실행의 UUID 이고 클라이언트 주소는 `-` 이다.

쓰기는 active 노드만 사용한다. 헬스 전이면 한 번은 시도한다. 읽기는 active 와 performance standby 를 사용한다. active 가 둘이면 `schedule.vault_health` 가 잰 응답 시간이 짧은 쪽을 먼저 고르고, 실패하면 다음 후보를 쓴다. 토큰 확인과 로그인은 `schedule.vault_login_check` 만 한다. 그 외 호출은 메모리의 토큰만 읽고, 없으면 로그인하지 않고 실패한다.

## 구현된 API

### GET /v1/sys/health

`schedule.vault_health` 가 `checkIntervalSeconds` 마다 노드 역할을 확인한다. 토큰 헤더는 붙이지 않는다. 본문은 읽지 않고 상태 코드만 사용한다.

| 상태 | WSM 역할 |
|---|---|
| 200 | ACTIVE |
| 473 | PERF. performance standby |
| 429 | STANDBY |
| 503 | SEALED |
| 그 외 | DOWN |
| 시간 초과 | LNGTIME |
| 연결 실패 | DOWN |

### POST /v1/auth/{mount}/login

Cert Auth 로그인이다. `{mount}` 는 `vault.mount` 이다. 신원은 TLS 클라이언트 인증서이고, 본문은 role 이름만 담는다.

`schedule.vault_login` 이 노드마다 확인한다. 토큰이 없거나, 만료됐거나, 남은 시간이 `tokenRenewBeforeSeconds` 이하이면 호출한다. 토큰 TTL 은 이 요청으로 보내지 않는다. Vault role 의 `token_ttl` 이 `auth.lease_duration` 으로 돌아온다.

요청:

```json
{ "name": "{role}" }
```

`{role}` 은 `vault.role` 이다.

응답 `200` 에서 WSM 이 읽는 필드:

| 필드 | 설명 |
|---|---|
| `auth.client_token` | 그 노드의 세션 토큰. 비어 있으면 거부 |
| `auth.lease_duration` | 초. 0 이하거나 없으면 거부 |

그 외 필드는 무시한다. 실패해도 프로세스와 HTTP 포트는 유지된다. 재로그인에 실패하면 남아 있는 토큰을 유지한다.

### POST /v1/{pki}/issue/{role}

Secret Zero 재발급이다. `{pki}` 는 `vault.pkiMount`, `{role}` 은 `vault.role` 이다. `schedule.vault_issue_cert` 만 호출한다.

조건은 인증서 수명의 `renewPercent` 이후이면서 만료 전이다. 활성 pem 이 없고 `replaceMissingPem` 이 켜져 있으며 보관본이 있으면, 보관본으로 되돌린 뒤 수명과 관계없이 재발급한다. 만료된 인증서는 재발급하지 않는다. CA 파일은 바꾸지 않는다.

요청 헤더: `X-Vault-Token` 은 그 노드의 세션 토큰이다. 토큰이 없거나 갱신 시점이면 먼저 로그인 API 를 호출한다.

요청:

```json
{ "common_name": "{현재 인증서의 CN}" }
```

`ttl` 은 보내지 않는다. 인증서 TTL 은 PKI role 값을 따른다. 랩 role 은 `ttl=31536000` 이다.

응답 `200` 에서 WSM 이 읽는 필드:

| 필드 | 설명 |
|---|---|
| `data.certificate` | `BEGIN CERTIFICATE` 가 있는 PEM |
| `data.private_key` | `PRIVATE KEY` 가 있는 PEM |

둘 중 하나라도 형식이 아니면 파일을 바꾸지 않는다. CN 이 현재 인증서와 같고 인증서와 개인키가 쌍일 때만 활성 파일을 교체하고 TLS 를 다시 읽는다.

## KV CRUD 규격

WSM은 KV 경로를 코드에서 제한하지 않는다. 어떤 경로를 읽거나 쓸 수 있는지는 Vault 로그인 role 정책이 정한다. `schedule.vault_kv` 는 metadata LIST로 Vault가 허용하는 경로를 확인한 뒤, 각 경로를 GET으로 읽어 메모리에 반영한다. 재기동 시에도 이 동기화로 메모리가 재구성된다.

동기화 규칙:

- LIST 성공 후 항목을 GET으로 읽어 성공한 것만 메모리에 upsert 한다.
- LIST 결과에서 사라진 경로는 메모리의 오래된 항목으로 보고 제거한다.
- LIST 실패 시 메모리는 건드리지 않는다.
- 개별 GET 실패 시 그 경로의 기존 메모리는 유지한다.
- `GET /api/v1/secrets/kv` 는 Vault metadata LIST를 호출해 Vault에 있는 전체 경로를 반환한다. 읽지 못하면 메모리 목록으로 대신하지 않고 Vault `403` 은 클라이언트에 `403`, 그 외 실패는 `503` 으로 전한다. 실패는 로그로 남긴다. 목록 조회는 메모리를 바꾸지 않는다.
- `GET /api/v1/secrets/kv/{kv_path}` 는 이 목록을 호출하지 않고, 저장된 `kv_path`만 반환한다.

### LIST /v1/secret/metadata/

`schedule.vault_kv` 가 동기화와 재기동 복구를 위해 호출한다. 읽기는 active 와 performance standby 노드를 사용할 수 있다.

요청 헤더: `X-Vault-Token` 은 그 노드의 세션 토큰이다.

응답 `200` 에서 WSM이 읽는 필드:

| 필드 | 설명 |
|---|---|
| `data.keys` | `secret/data/` 아래 항목 이름 목록 |

항목이 없으면 Vault가 `404` 를 줄 수 있다. WSM은 빈 목록으로 본다. 이 동기화 지점에 이미 들어 있던 항목은 LIST에 없어 제거 대상이 된다.

KV v2는 `secret/data/` 에 LIST를 지원하지 않는다. `secret/data/{kv_path}` 에 저장된 항목의 이름 목록은 `secret/metadata/` 의 LIST가 돌려준다. 그래서 이 호출이 곧 `secret/data/` 아래 목록이다. 폴더(`이름/`)는 한 구간 규칙에 맞지 않아 제외한다.

필요한 role 정책:

```hcl
path "secret/metadata/*" { capabilities = ["list"] }
path "secret/data/*"     { capabilities = ["create", "read", "update", "delete"] }
```

권한이 없으면 Vault는 `403` 을 주고, WSM은 클라이언트에 `403` 을 전한다.

### GET /v1/secret/data/{kv_path}

KV v2 조회이다. 마운트는 `secret` 이다. `{kv_path}` 는 클라이언트 API 가 선택한 한 구간이고, Java 샘플의 `kv_path` 와 같다. 예: `mariadb-db`, `cmss-db`.

요청 헤더: `X-Vault-Token` 은 그 노드의 세션 토큰이다.

응답 `200` 에서 WSM 이 읽는 필드:

| 필드 | 설명 |
|---|---|
| `data.data` | 항목의 필드 맵 전체 |

필드 이름과 값은 자유롭게 구성할 수 있다. 문자열, 숫자, 논리값, `null`, 객체와 배열도 문자열로 바꾸지 않고 그대로 다룬다. DB 접속정보는 그 맵에 `id`와 `pw`가 있는 항목이다. `data.data`는 메모리 스냅샷에 둔다. `GET /api/v1/secrets/kv/{kv_path}` 는 그 스냅샷의 `data` 를 반환한다. 목록과 등록, 생성, 교체, 삭제 응답에는 값을 넣지 않는다.

### POST /v1/secret/data/{kv_path}

신규 생성과 전체 교체에 공통으로 쓰는 KV v2 쓰기이다. 쓰기는 active 노드만 사용한다.

신규 생성을 구별하려면 요청 본문에 `options.cas` 를 0 으로 넣는다.

```json
{
  "options": { "cas": 0 },
  "data": { "id": "db-user", "pw": "db-pass" }
}
```

전체 교체는 `options` 를 넣지 않고 `data` 전체를 보낸다.

```json
{ "data": { "id": "db-user", "pw": "db-pass" } }
```

WSM은 Vault `200` 또는 `204`를 성공으로 본다. Create의 CAS 충돌은 WSM으로 409, role 정책 거부는 403, 경로 없음은 404, 그 외 Vault 장애는 503으로 번역한다. Vault 성공 후에만 해당 JSON 객체를 메모리에 upsert 한다. 클라이언트 요청 본문은 JSON 객체인지 여부만 확인하고, 내용은 그대로 `data`로 보낸다.

### POST /v1/{ssh}/sign/{role}

SSH 사용자 인증서 서명이다. `{ssh}` 와 `{role}` 은 `vault.ssh`에서 `target`(`계정@호스트`)이 들어 있는 항목이다. 랩 예는 `ems@121.124.125.219`가 `ssh/sign/ems-ssh`이다. 클라이언트 `POST /api/v1/ssh-certificates` 가 호출할 때만 나간다. 스케줄러는 호출하지 않는다. 설정에 없는 대상은 Vault를 호출하지 않는다.

쓰기는 active 노드만 사용한다. 토큰은 `schedule.vault_login_check` 가 넣어 둔 캐시만 읽는다. 이 호출은 로그인하지 않는다.

요청 헤더: `X-Vault-Token` 은 그 노드의 세션 토큰이다.

```json
{ "public_key": "ssh-ed25519 AAAA...", "valid_principals": "ems" }
```

`public_key`는 클라이언트가 보내지 않는다. WSM이 `vault.sshKeyType`(`ed25519`, `rsa`, `ecdsa-p256`)으로 그 요청 안에서 만든 공개키다. `valid_principals`는 `target`의 계정이다.

`ttl` 은 보내지 않는다. 응답 `200` 에서 WSM 이 읽는 필드는 `data.signed_key` 하나다. 이 값은 클라이언트 응답으로만 나가고 메모리에 남기지 않는다. 로그에도 넣지 않는다.

Vault `400` 과 `403` 은 클라이언트 `403` 이다. 그 외 실패와 캐시에 토큰이 없는 경우는 `503` 이다.

### DELETE /v1/secret/data/{kv_path}

KV v2 소프트 삭제이다. 쓰기는 active 노드만 사용한다. WSM은 Vault `200`, `204`, `404`를 성공으로 보고, 메모리의 해당 항목도 제거한다. role으로 막힌 경우만 403으로 번역한다.

## KV 동기화 스케줄러

## 이 규격에 없는 Vault API

- Secret Zero 재발급 외의 PKI
- Database Secrets Engine, Transit
- 토큰 폐기, 인증서 폐기
