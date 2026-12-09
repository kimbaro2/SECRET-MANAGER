package kr.co.domains.vault;

import java.util.List;

public record VaultSshRole(String role, String mount, List<String> hosts) {
    public VaultSshRole {
        hosts = List.copyOf(hosts);
    }
}
