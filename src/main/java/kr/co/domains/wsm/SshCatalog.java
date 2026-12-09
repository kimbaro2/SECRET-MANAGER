package kr.co.domains.wsm;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SshCatalog {
    private final Map<String, SshRoute> routes;

    public SshCatalog(List<SshRole> roles) {
        Map<String, SshRoute> built = new LinkedHashMap<>();
        for (SshRole role : roles) {
            for (String host : role.hosts()) {
                built.put(host, new SshRoute(role.role(), role.mount(), host.substring(0, host.indexOf('@'))));
            }
        }
        this.routes = Map.copyOf(built);
    }

    public SshRoute find(String target) {
        return routes.get(target);
    }

    public List<String> targets() {
        return new ArrayList<>(routes.keySet());
    }
}
