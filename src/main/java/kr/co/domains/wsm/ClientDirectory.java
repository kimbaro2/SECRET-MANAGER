package kr.co.domains.wsm;

import java.util.Set;

public final class ClientDirectory {
    private final Set<String> ids;

    public ClientDirectory() {
        this(Set.of("witcom"));
    }

    public ClientDirectory(Set<String> ids) {
        this.ids = Set.copyOf(ids);
    }

    public boolean isRegistered(String clientId) {
        return ids.contains(clientId);
    }
}
