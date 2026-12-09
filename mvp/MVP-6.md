# MVP 6. Signed SSH

- 기준: `docs/vault_security_management_v0.2.md`
- 대상: `witcom-secret-manager`
- 선행: MVP 3의 토큰, MVP 4의 권한

목표: 공개키만 받아 Vault로 서명하고 인증서를 반환한다.

작업:

- 클라이언트는 `target`만 `POST /api/v1/ssh-certificates`로 보낸다. 요청에 JWT가 있다.
- `schedule.vault_ssh`가 `sshRefreshIntervalSeconds`마다 대상마다 키를 만들고 Vault `POST /v1/{mount}/sign/{role}`로 서명한 뒤 서빙 맵에 둔다. 키는 `계정@호스트`다. 값은 `private_key`와 `signed_key`다. 갱신은 next 맵을 채운 뒤 serving 과 교체한다. 실패한 대상은 이전 serving 값을 유지한다. 상태 블록에 `schedule.vault_ssh`와 `SSH CACHE [채워진 수/대상 수]`를 남기고 키 값은 남기지 않는다.
- API는 서빙 맵만 읽는다. 로그인·서명 API는 호출하지 않는다. 맵에 없으면 503, 목록에 없는 target 은 403이다.
- Vault 본문의 `public_key`는 스케줄러가 만든 공개키이고, `valid_principals`는 `@` 앞의 계정이다. `ttl`은 보내지 않는다. Vault SSH ttl 은 스케줄 주기보다 길어야 순단을 가린다.
- 개인키와 인증서는 힙에만 두고 파일, 로그에 넣지 않는다. 대상 서버 접속은 클라이언트가 한다.

완료:

- [ ] 허용된 계정·서버만 서명된다.
- [ ] 인증서 만료 후 신규 SSH 접속이 실패한다.

SSH 인증서 TTL은 Vault role 값을 따른다. 서버별 role과 `계정@호스트`는 `application.yaml`의 `vault.ssh`에 둔다.
