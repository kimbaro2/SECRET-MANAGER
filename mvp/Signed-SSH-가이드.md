# [Signed SSH Certificate] 가이드

Vault가 서명한 사용자 인증서로 다른 서버에 SSH 로그인하는 절차입니다. WSM은 대상 서버에 접속하지 않고, 인증서만 발급합니다.

이 예시의 대상은 네 개입니다.

| 접속 | 계정 | Vault role |
|---|---|---|
| 121.124.125.219 | ems | ems-ssh |
| 121.124.125.219 | vvis | vvis-ssh |
| 121.124.125.212 | sms | sms-ssh |
| 121.124.125.211 | sms | sms-ssh |

성수(`127.0.0.1:8200`)와 둔산(`127.0.0.1:8210`)은 저장소가 따로입니다. SSH CA 공개키도 서로 다릅니다. role과 CA는 두 노드 모두에 있어야 합니다.

## 누가 하는 일인지

| 단계 | 수행 |
|---|---|
| 1. Vault role 생성 | Vault 관리자. 최초 한 번 |
| 2. 대상 서버에 CA 등록 | 서버 관리자. 최초 한 번 |
| 3. WSM에 서명 요청 후 접속 | 클라이언트. 접속마다 |

`application.yaml`의 `vault.ssh`는 WSM이 `ems@121.124.125.219`를 `ems-ssh`로 고르는 표입니다. 이 표를 적어도 Vault의 `ssh/roles/ems-ssh`가 만들어지지는 않습니다. role이 없으면 Vault는 `400`, 오류 문장은 `unknown role: ems-ssh`입니다. WSM은 이 내용을 로그에 남기고 클라이언트에는 `403`을 줍니다.

## 1. Vault role 생성[관리자]

성수와 둔산에 같은 role 세 개를 만듭니다. 허용 계정은 role마다 하나입니다. TTL은 30초입니다.

```powershell
$tok = (Get-Content C:\work\vault-lab\secrets\init-seongsu.json | ConvertFrom-Json).root_token
docker exec -e VAULT_TOKEN=$tok vault-seongsu vault write ssh/roles/ems-ssh key_type=ca allow_user_certificates=true allow_host_certificates=false allowed_users=ems ttl=30s max_ttl=30s
docker exec -e VAULT_TOKEN=$tok vault-seongsu vault write ssh/roles/vvis-ssh key_type=ca allow_user_certificates=true allow_host_certificates=false allowed_users=vvis ttl=30s max_ttl=30s
docker exec -e VAULT_TOKEN=$tok vault-seongsu vault write ssh/roles/sms-ssh key_type=ca allow_user_certificates=true allow_host_certificates=false allowed_users=sms ttl=30s max_ttl=30s
```

둔산은 `init-dunsan.json`과 `vault-dunsan`으로 같은 세 명령을 반복합니다. 확인할 때는 `vault read ssh/roles/ems-ssh`를 두 노드에서 실행합니다.

## 2. 대상 서버에 CA 등록[관리자]

`211`, `212`, `219`에 로그인 계정이 있어야 합니다. `ems`와 `vvis`는 `219`, `sms`는 `211`과 `212`입니다.

성수와 둔산의 CA 공개키를 각각 꺼냅니다.

```powershell
$tok = (Get-Content C:\work\vault-lab\secrets\init-seongsu.json | ConvertFrom-Json).root_token
docker exec -e VAULT_TOKEN=$tok vault-seongsu vault read -field=public_key ssh/config/ca

$tok = (Get-Content C:\work\vault-lab\secrets\init-dunsan.json | ConvertFrom-Json).root_token
docker exec -e VAULT_TOKEN=$tok vault-dunsan vault read -field=public_key ssh/config/ca
```

꺼낸 두 줄을 각 서버의 `/etc/ssh/witcom-vault-test-ca.pub`에 넣습니다. 첫 줄이 성수, 둘째 줄이 둔산입니다.

```text
ssh-rsa AAAAB3NzaC1yc2EAAAADAQABAAACAQCuHKrgNdvSqzP9DY5htxAM038tEsk1yiKVBUGv31vI0cTaCLk2Mzmod+EWTHbzIMPtSPJnPevz3/gLKnXZviclSDsCosbiv4kcxnF5xh9Cggs4/RoNLKQYKNuw3n/S7IdPIdZnNeUZDvwSvbZ6jGeSeySi+KlerlFhrf4vKcY0KrFF6AmQksQczV53gmnShl68vyPnD2HAlTOwuagbr3vikvJVHSga6NCrjhnTI+bAbzw4eVtyYDowa6kqHmfQ4+KxRRZ5IKbjNBQOmvzLrJEafl/TOh//eWGouhqtzm91fLY62BJ1ECOcXUYUDNAu1C2gLatfssYAZ3tUgkXs8e2C0vpsNm+v7oB7Y/GGcrwkV7OuPy8hlOcDCmXWzY+Lq1txw4kFBAU+Y6LHbV87a5e+Mmb7W3ox76VYtf2UNMlDvar9jntVYpp8LzQ/5i4CHG1rec+YDDLzyJr2P1YW8kXcLBdh9uDpQ05hOCDZIWYQTfvAgnqF57MhdPmqQT0zb4t63PQmaTPPxRgAFsP4MrdQxOvzftI7PXmuAdGWF8QKit9E+Qk0peT76QNItaO/N1/+Cq95vhBiGFRM360fG5dPQcW0wM72i1ecPijGGnfMMgtoAZDhXXi0NCitOPEt7WMxPFoSIgHcwu3/CBIl1vUI4vKsXGbhBYR72u6ju7/xIQ==
ssh-rsa AAAAB3NzaC1yc2EAAAADAQABAAACAQDLs1HZfbrq8tv5aDs/PL8Mk3jrm9KSxHhxlYYzhG4h7X54+zqLh2TGBU2pUDoVAZbuJ9dYvcsJlnUJhN+o9xxJcgThpkkAIjyJ2eBRwBDA92UCX+pTzmfd79JRYEta4kksZrOiF+73+I3Lt5/cXy00oqNQ3zFcRxTvGMl1YSd6ZA2CrYxdpP57eJXSfDoNgFYcUevy5mh7mX/dFlaCRx+8MAzD3gcJ+deR5YDslGdJIOwa+NQ8kxUDwp7uloCUNbLJJlpwG7dN0CuRDrKN9OfV99r33NEsg/Pbggh90XlIqhR8tCC+Fee2Hs3P3/JACyHWoJG1hlsSEl9sgpiBOk/KK18/YqTPT9ODtjfRe/0n7AZpC4h6AmWb3Wu6VIXErBImwFRXiw7txpX1MZrlEc7QJwtlppswVVOys3IaNudzn1/bnMIfK/ZQIVCfKDqs975qE+iIJ6pBubKJcOVGgzD/pnubkZKh4vJWiBQCNBgh9DNDYx04oDflwHe6qm+8kL4jxjhEdvV6Jwi70ecy7b7KN8B3gjhVeuDB3QBLOBuW86U0yNdzinfXeNw+tD6iwTL5ePDpuCU0bUd1oDajR5TICY5R3slw/HQQopkeuEKjSDLuvrvhB7rEcwST5xA8fIdzCbGRSmPTPGOcVPnXVwiXTRG92NsdePjWPMhHkxR4YQ==
```

`211`, `212`, `219`의 `sshd`에 다음을 넣은 뒤 설정을 다시 읽습니다.

```text
PubkeyAuthentication yes
TrustedUserCAKeys /etc/ssh/witcom-vault-test-ca.pub
```

## 3. WSM으로 서명받고 접속

클라이언트는 키를 미리 만들지 않습니다. WSM이 Ed25519 키 쌍을 만들어 공개키만 Vault에 서명하고, `private_key`와 `signed_key`를 반환합니다. 개인키는 로그에 남지 않습니다.

`src/test/mvp-6.http`에서 JWT 요청을 먼저 실행합니다. 응답의 `token`이 `{{jwt}}`에 들어갑니다. WSM을 재시작했다면 토큰을 다시 받습니다. 토큰 없이 서명 요청을 보내면 Vault 호출 없이 `401`입니다.

```http
POST /api/v1/ssh-certificates
Authorization: Bearer {JWT}

{ "target": "ems@121.124.125.219" }
```

`target`은 `계정@호스트`입니다. 나머지 대상은 `vvis@121.124.125.219`, `sms@121.124.125.212`, `sms@121.124.125.211`입니다.

응답의 `private_key`를 `cmss-test`에, `signed_key`를 `cmss-test-cert.pub`에 저장한 뒤 30초 안에 접속합니다.

```powershell
ssh -i $env:USERPROFILE\.ssh\cmss-test -i $env:USERPROFILE\.ssh\cmss-test-cert.pub ems@121.124.125.219
```

인증서가 만료되면 새 접속만 실패합니다. 이미 열린 세션은 끊기지 않습니다. 다시 접속하려면 서명을 다시 받습니다.

## 실패를 나누는 기준

| 응답 또는 로그 | 의미 |
|---|---|
| 클라이언트 `401` | JWT가 없거나, 재시작 전의 토큰 |
| Vault `400`, 로그 `unknown role: ems-ssh` | 그 노드에 role이 없음. 성수와 둔산을 각각 확인 |
| Vault `400`, role은 있음 | `allowed_users`에 해당 계정이 없거나 공개키 형식이 아님 |
| 클라이언트 `403` | WSM이 Vault `400`을 변환한 결과. Vault 정책 `403`과 다름 |
| 서버가 인증서를 거부 | 그 서버의 CA 파일에 서명한 노드의 공개키가 없음 |
