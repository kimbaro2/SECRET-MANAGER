package kr.co.domains.vault;

public record VaultEndpoint(
        String address,
        VaultNodeRole role,
        int inFlight,
        int max,
        long healthMs
) {
    public VaultEndpoint(String address, VaultNodeRole role, int inFlight, int max) {
        this(address, role, inFlight, max, Long.MAX_VALUE);
    }
}
