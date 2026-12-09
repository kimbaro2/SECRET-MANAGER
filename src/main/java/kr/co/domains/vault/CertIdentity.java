package kr.co.domains.vault;

import java.time.Instant;

public final class CertIdentity {
    private final String commonName;
    private final Instant notBefore;
    private final Instant notAfter;
    private final boolean keyMatches;

    public CertIdentity(String commonName, Instant notBefore, Instant notAfter, boolean keyMatches) {
        this.commonName = commonName;
        this.notBefore = notBefore;
        this.notAfter = notAfter;
        this.keyMatches = keyMatches;
    }

    public String commonName() {
        return commonName;
    }

    public Instant notBefore() {
        return notBefore;
    }

    public Instant notAfter() {
        return notAfter;
    }

    public boolean keyMatches() {
        return keyMatches;
    }

    @Override
    public String toString() {
        return "CertIdentity";
    }
}
