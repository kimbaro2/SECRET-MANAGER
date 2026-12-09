package kr.co.domains.wsm;

import java.util.List;

public record SshRole(String role, String mount, List<String> hosts) {
    public SshRole {
        hosts = List.copyOf(hosts);
    }
}
