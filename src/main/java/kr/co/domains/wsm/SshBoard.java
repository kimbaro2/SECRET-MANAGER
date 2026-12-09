package kr.co.domains.wsm;

@FunctionalInterface
public interface SshBoard {
    SshSign cached(String target);
}
