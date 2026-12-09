package kr.co.domains.vault;

import java.util.List;

public record VaultWatch(
        int live,
        int size,
        List<VaultNodeReport> nodes,
        List<TokenLifetime> tokens,
        String health
) {
}
