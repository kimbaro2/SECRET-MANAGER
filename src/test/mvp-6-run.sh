#!/bin/sh
# WSL에서 실행한다. JWT를 받은 뒤 대상마다 서명하고, 접속되면 hello-world.sh 를 실행한 뒤 세션을 닫는다.
# 개인키와 인증서는 로그에 남기지 않는다.
set -eu

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
LOG="$SCRIPT_DIR/mvp-6-run.log"
BUFFER=$(mktemp)
finish() {
  cat "$BUFFER" > "$LOG"
  rm -f "$BUFFER"
}
trap finish EXIT

log() {
  printf '%s\n' "$1" | tee -a "$BUFFER"
}

reachable() {
  code=$(curl -sS -o /dev/null -w '%{http_code}' --connect-timeout 2 "$1/" || true)
  [ -n "$code" ] && [ "$code" != "000" ]
}

windows_ips() {
  if [ -x /mnt/c/Windows/System32/ipconfig.exe ]; then
    /mnt/c/Windows/System32/ipconfig.exe | awk '
      /IPv4/ {
        gsub("\r", "", $NF)
        ip=$NF
        if (ip !~ /^127\./ && ip !~ /^169\.254\./ && ip != "10.255.255.254") print ip
      }'
  fi
}

pick_host() {
  if [ -n "${HOST:-}" ]; then
    return
  fi
  set -- http://127.0.0.1:8080
  gw=$(ip route 2>/dev/null | awk '/default/ {print $3; exit}')
  [ -n "$gw" ] && [ "$gw" != "10.255.255.254" ] && set -- "$@" "http://${gw}:8080"
  for ip in $(windows_ips); do
    set -- "$@" "http://${ip}:8080"
  done
  for candidate in "$@"; do
    if reachable "$candidate"; then
      HOST="$candidate"
      return
    fi
  done
  HOST="http://127.0.0.1:8080"
}

pick_host

issue_token() {
  body="$1"
  log "WSM $HOST"
  code=$(curl -sS -o "$body" -w '%{http_code}' \
    -X POST "$HOST/api/v1/auth/token" \
    -H 'Content-Type: application/json' \
    -H 'X-Request-Id: 00000000-0000-0000-0000-000000000006' \
    -d '{"client_id":"witcom"}')
  if [ "$code" != "200" ]; then
    log "1. JWT 토큰 발급 [FAILED] http=$code"
    exit 1
  fi
  log "1. JWT 토큰 발급 [OK]"
}

connect_target() {
  step="$1"
  name="$2"
  target="$3"
  token="$4"
  work=$(mktemp -d)
  body="$work/body.json"
  code=$(curl -sS -o "$body" -w '%{http_code}' \
    -X POST "$HOST/api/v1/ssh-certificates" \
    -H "Authorization: Bearer $token" \
    -H 'Content-Type: application/json' \
    -H 'X-Request-Id: 00000000-0000-0000-0000-000000000006' \
    -d "{\"target\":\"$target\"}") || code="000"
  if [ "$code" != "200" ]; then
    log "$step. $name connect [FAILED] http=$code"
    rm -rf "$work"
    return
  fi
  if ! python3 - "$body" "$work" <<'PY'
import json, os, sys
from pathlib import Path
body = json.load(open(sys.argv[1], encoding="utf-8"))
work = Path(sys.argv[2])
key = work / "cmss-test"
cert = work / "cmss-test-cert.pub"
key.write_text(body["private_key"])
cert.write_text(body["signed_key"].strip() + "\n")
os.chmod(key, 0o600)
os.chmod(cert, 0o644)
PY
  then
    log "$step. $name connect [FAILED] 응답을 읽지 못했습니다"
    rm -rf "$work"
    return
  fi
  out="$work/ls.out"
  err="$work/ssh.err"
  if ssh \
    -i "$work/cmss-test" \
    -i "$work/cmss-test-cert.pub" \
    -o IdentitiesOnly=yes \
    -o BatchMode=yes \
    -o ConnectTimeout=8 \
    -o StrictHostKeyChecking=accept-new \
    "$target" 'sh ./hello-world.sh' >"$out" 2>"$err"
  then
    log "$step. $name connect [OK]"
    tee -a "$BUFFER" <"$out"
  else
    log "$step. $name connect [FAILED]"
    if [ -s "$err" ]; then
      tee -a "$BUFFER" <"$err"
    fi
  fi
  rm -rf "$work"
}

token_body=$(mktemp)
issue_token "$token_body"
token=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1], encoding="utf-8"))["token"])' "$token_body")
rm -f "$token_body"

connect_target 2 ems-ssh ems@121.124.125.219 "$token"
connect_target 3 vvis-ssh vvis@121.124.125.219 "$token"
connect_target 4 sms-ssh-211 sms@121.124.125.211 "$token"
connect_target 5 sms-ssh-212 sms@121.124.125.212 "$token"
unset token
