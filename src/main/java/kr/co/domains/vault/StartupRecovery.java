package kr.co.domains.vault;

/** 기동 때 활성 pem 을 보관본으로 되돌렸는지. 되돌린 쌍은 첫 인증서 주기에서 재발급한다. */
public record StartupRecovery(boolean recovered) {
}
