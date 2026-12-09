#!/bin/sh
# WSL에서 실행한다. mvp-6.http 응답을 붙여 넣고, 서명 후 30초 안에 접속한다.
# 세 번째 입력은 응답 필드 signed_key 이다. 서명되지 않은 공개키가 아니다.
set -eu

TARGET=ems@121.124.125.219

read_secret_line() {
  printf '%s' "$1" >&2
  stty -echo
  IFS= read -r value
  stty echo
  printf '\n' >&2
  printf '%s' "$value"
}

read_block() {
  printf '%s\n' "$1" >&2
  printf '%s\n' "붙여 넣은 뒤 한 줄에 . 만 입력하면 끝납니다." >&2
  block=
  while IFS= read -r line; do
    [ "$line" = "." ] && break
    block="${block}${line}
"
  done
  printf '%s' "$block"
}

token=$(read_secret_line "토큰을 입력하세요: ")
if [ -z "$token" ]; then
  printf '%s\n' "토큰이 없습니다." >&2
  exit 1
fi

unescape() {
  printf '%s' "$1" | sed 's/\\n/\n/g'
}

private_key=$(unescape "$(read_block "private_key를 붙여 넣으세요.")")
public_key=$(unescape "$(read_block "public_key를 붙여 넣으세요. 응답의 signed_key 입니다.")")

case "$private_key" in
  *BEGIN\ OPENSSH\ PRIVATE\ KEY*) ;;
  *)
    printf '%s\n' "private_key 형식이 아닙니다." >&2
    exit 1
    ;;
esac
case "$public_key" in
  *ssh-*-cert-v01@openssh.com*) ;;
  *)
    printf '%s\n' "signed_key 형식이 아닙니다." >&2
    exit 1
    ;;
esac

mkdir -p "$HOME/.ssh"
chmod 700 "$HOME/.ssh"
printf '%s' "$private_key" > "$HOME/.ssh/cmss-test"
printf '%s' "$public_key" > "$HOME/.ssh/cmss-test-cert.pub"
chmod 600 "$HOME/.ssh/cmss-test"
chmod 644 "$HOME/.ssh/cmss-test-cert.pub"
unset token private_key public_key

ssh -i "$HOME/.ssh/cmss-test" -i "$HOME/.ssh/cmss-test-cert.pub" -o IdentitiesOnly=yes "$TARGET"
