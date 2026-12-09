package kr.co.domains.vault;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.node.ObjectNode;

public final class VaultSettings {
    private final String address;
    private final String mount;
    private final String role;
    private final String caPath;
    private final String certPath;
    private final String keyPath;
    private final String pkiMount;
    private final int renewPercent;
    private final boolean replaceMissingPem;
    private final String custodyCertPath;
    private final String custodyKeyPath;
    private final Duration checkInterval;
    private final Duration tokenRenewBefore;
    private final Duration sshRefreshInterval;
    private final List<VaultSshRole> sshRoles;
    private final String sshKeyType;
    private final List<String> addresses;

    public VaultSettings(
            String address,
            String mount,
            String role,
            String caPath,
            String certPath,
            String keyPath,
            String pkiMount,
            int renewPercent,
            boolean replaceMissingPem,
            String custodyCertPath,
            String custodyKeyPath,
            Duration checkInterval,
            Duration tokenRenewBefore
    ) {
        this(
                address,
                mount,
                role,
                caPath,
                certPath,
                keyPath,
                pkiMount,
                renewPercent,
                replaceMissingPem,
                custodyCertPath,
                custodyKeyPath,
                checkInterval,
                tokenRenewBefore,
                checkInterval,
                List.of(),
                "ed25519"
        );
    }

    public VaultSettings(
            String address,
            String mount,
            String role,
            String caPath,
            String certPath,
            String keyPath,
            String pkiMount,
            int renewPercent,
            boolean replaceMissingPem,
            String custodyCertPath,
            String custodyKeyPath,
            Duration checkInterval,
            Duration tokenRenewBefore,
            Duration sshRefreshInterval,
            List<VaultSshRole> sshRoles,
            String sshKeyType
    ) {
        this.address = address;
        this.mount = mount;
        this.role = role;
        this.caPath = caPath;
        this.certPath = certPath;
        this.keyPath = keyPath;
        this.pkiMount = pkiMount;
        this.renewPercent = renewPercent;
        this.replaceMissingPem = replaceMissingPem;
        this.custodyCertPath = custodyCertPath;
        this.custodyKeyPath = custodyKeyPath;
        this.checkInterval = checkInterval;
        this.tokenRenewBefore = tokenRenewBefore;
        this.sshRefreshInterval = sshRefreshInterval;
        this.sshRoles = List.copyOf(sshRoles);
        this.sshKeyType = sshKeyType;
        this.addresses = parseAddresses(address);
    }

    public String address() {
        return address;
    }

    public String mount() {
        return mount;
    }

    public String role() {
        return role;
    }

    public String caPath() {
        return caPath;
    }

    public String certPath() {
        return certPath;
    }

    public String keyPath() {
        return keyPath;
    }

    public String pkiMount() {
        return pkiMount;
    }

    public int renewPercent() {
        return renewPercent;
    }

    public boolean replaceMissingPem() {
        return replaceMissingPem;
    }

    public String custodyCertPath() {
        return custodyCertPath;
    }

    public String custodyKeyPath() {
        return custodyKeyPath;
    }

    public Duration checkInterval() {
        return checkInterval;
    }

    public Duration tokenRenewBefore() {
        return tokenRenewBefore;
    }

    public Duration sshRefreshInterval() {
        return sshRefreshInterval;
    }

    public List<VaultSshRole> sshRoles() {
        return sshRoles;
    }

    public String sshKeyType() {
        return sshKeyType;
    }

    public List<String> addresses() {
        return addresses;
    }

    public URI loginUri() {
        return loginUri(addresses.getFirst());
    }

    public URI loginUri(String address) {
        return nodeUri(address, "auth/" + encode(mount) + "/login");
    }

    public String loginBody() {
        ObjectNode body = Jsons.object();
        body.put("name", role);
        return Jsons.write(body);
    }

    public URI issueUri() {
        return issueUri(addresses.getFirst());
    }

    public URI issueUri(String address) {
        return nodeUri(address, encode(pkiMount) + "/issue/" + encode(role));
    }

    public String issueBody(String commonName) {
        ObjectNode body = Jsons.object();
        body.put("common_name", commonName);
        return Jsons.write(body);
    }

    public URI healthUri(String address) {
        return nodeUri(address, "sys/health");
    }

    public URI kvUri(String address, String kvPath) {
        return nodeUri(address, "secret/data/" + encode(kvPath));
    }

    public URI kvListUri() {
        return kvListUri(addresses.getFirst());
    }

    public URI kvListUri(String address) {
        return nodeUri(address, "secret/metadata/");
    }

    public URI signUri(String mount, String role) {
        return signUri(addresses.getFirst(), mount, role);
    }

    public URI signUri(String address, String mount, String role) {
        return nodeUri(address, encode(mount) + "/sign/" + encode(role));
    }

    public String signBody(String publicKey, String principal) {
        ObjectNode body = Jsons.object();
        body.put("public_key", publicKey);
        body.put("valid_principals", principal);
        return Jsons.write(body);
    }

    private URI nodeUri(String address, String path) {
        if (!addresses.contains(address)) {
            throw new VaultLoginException("vault.address 는 호스트:포트 형식이어야 합니다");
        }
        return URI.create("https://" + address + "/v1/" + path);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    public static VaultSettings load() {
        return load("application.yaml");
    }

    public static VaultSettings load(String resource) {
        try (var input = VaultSettings.class.getClassLoader().getResourceAsStream(resource)) {
            if (input == null) {
                throw new VaultLoginException(resource + " 이 없습니다");
            }
            return fromYaml(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        } catch (VaultLoginException e) {
            throw e;
        } catch (Exception e) {
            throw new VaultLoginException(resource + " 이 없습니다", e);
        }
    }

    public static VaultSettings fromYaml(String text) {
        Object loaded = new Yaml().load(text);
        if (!(loaded instanceof Map<?, ?> root)) {
            throw new VaultLoginException("vault 설정이 없습니다");
        }
        Object vaultRaw = root.get("vault");
        if (!(vaultRaw instanceof Map<?, ?> vault)) {
            throw new VaultLoginException("vault 설정이 없습니다");
        }
        String address = required(vault, "address");
        parseAddresses(address);
        String certPath = required(vault, "certPath");
        String keyPath = required(vault, "keyPath");
        boolean replaceMissingPem = flag(vault, "replaceMissingPem");
        String custodyCertPath = replaceMissingPem ? required(vault, "custodyCertPath") : optional(vault, "custodyCertPath");
        String custodyKeyPath = replaceMissingPem ? required(vault, "custodyKeyPath") : optional(vault, "custodyKeyPath");
        if (replaceMissingPem && (custodyCertPath.equals(certPath) || custodyKeyPath.equals(keyPath))) {
            throw new VaultLoginException("vault 보관 경로는 사용 중인 pem 과 달라야 합니다");
        }
        Duration checkInterval = Duration.ofSeconds(seconds(vault, "checkIntervalSeconds"));
        Duration sshRefresh = vault.get("sshRefreshIntervalSeconds") == null
                ? checkInterval
                : Duration.ofSeconds(seconds(vault, "sshRefreshIntervalSeconds"));
        return new VaultSettings(
                address,
                required(vault, "mount"),
                required(vault, "role"),
                required(vault, "caPath"),
                certPath,
                keyPath,
                required(vault, "pkiMount"),
                percent(vault, "renewPercent"),
                replaceMissingPem,
                custodyCertPath,
                custodyKeyPath,
                checkInterval,
                Duration.ofSeconds(seconds(vault, "tokenRenewBeforeSeconds")),
                sshRefresh,
                sshRoles(vault),
                sshKeyType(vault)
        );
    }

    public static List<String> parseAddresses(String raw) {
        List<String> parts = new ArrayList<>();
        for (String item : raw.split(",")) {
            String part = item.trim();
            if (!part.isEmpty()) {
                parts.add(part);
            }
        }
        if (parts.isEmpty()) {
            throw new VaultLoginException("vault.address 는 호스트:포트 형식이어야 합니다");
        }
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (String part : parts) {
            int colon = part.indexOf(':');
            String host = colon < 0 ? part : part.substring(0, colon);
            String portText = colon < 0 ? "" : part.substring(colon + 1);
            Integer port = portText.matches("\\d+") ? Integer.valueOf(portText) : null;
            boolean oneColon = part.chars().filter(ch -> ch == ':').count() == 1;
            if (!oneColon
                    || host.isEmpty()
                    || part.contains("/")
                    || part.contains("://")
                    || port == null
                    || port < 1
                    || port > 65535
                    || !portText.equals(Integer.toString(port))) {
                throw new VaultLoginException("vault.address 는 호스트:포트 형식이어야 합니다");
            }
            seen.add(part);
        }
        return List.copyOf(seen);
    }

    private static boolean flag(Map<?, ?> vault, String name) {
        Object raw = vault.get(name);
        if (raw == null) {
            throw new VaultLoginException("vault." + name + " 값이 없습니다");
        }
        if (raw instanceof Boolean value) {
            return value;
        }
        return switch (raw.toString().trim().toLowerCase()) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new VaultLoginException("vault." + name + " 은 true 또는 false 여야 합니다");
        };
    }

    private static String optional(Map<?, ?> vault, String name) {
        Object raw = vault.get(name);
        return raw == null ? "" : raw.toString().trim();
    }

    private static long seconds(Map<?, ?> vault, String name) {
        Object raw = vault.get(name);
        if (raw == null) {
            throw new VaultLoginException("vault." + name + " 값이 없습니다");
        }
        Long value = raw instanceof Number number ? number.longValue() : longOrNull(raw.toString().trim());
        if (value == null) {
            throw new VaultLoginException("vault." + name + " 값이 없습니다");
        }
        if (value <= 0L) {
            throw new VaultLoginException("vault." + name + " 은 1초 이상이어야 합니다");
        }
        return value;
    }

    private static int percent(Map<?, ?> vault, String name) {
        Object raw = vault.get(name);
        if (raw == null) {
            throw new VaultLoginException("vault." + name + " 값이 없습니다");
        }
        Integer value = raw instanceof Number number ? number.intValue() : intOrNull(raw.toString().trim());
        if (value == null) {
            throw new VaultLoginException("vault." + name + " 값이 없습니다");
        }
        if (value < 1 || value > 99) {
            throw new VaultLoginException("vault." + name + " 은 1 부터 99 사이여야 합니다");
        }
        return value;
    }

    private static String sshKeyType(Map<?, ?> vault) {
        String value = optional(vault, "sshKeyType");
        if (value.isEmpty()) {
            value = "ed25519";
        }
        if (!Set.of("ed25519", "rsa", "ecdsa-p256").contains(value)) {
            throw new VaultLoginException("vault.sshKeyType 은 ed25519, rsa, ecdsa-p256 중 하나여야 합니다");
        }
        return value;
    }

    private static List<VaultSshRole> sshRoles(Map<?, ?> vault) {
        Object raw = vault.get("ssh");
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> items)) {
            throw new VaultLoginException("vault.ssh 는 역할 목록이어야 합니다");
        }
        Set<String> seen = new LinkedHashSet<>();
        List<VaultSshRole> roles = new ArrayList<>();
        for (Object item : items) {
            if (!(item instanceof Map<?, ?> role)) {
                throw new VaultLoginException("vault.ssh 는 역할 목록이어야 합니다");
            }
            String name = required(role, "role");
            String mount = required(role, "mount");
            Object hostsRaw = role.get("hosts");
            if (!(hostsRaw instanceof List<?> hosts)) {
                throw new VaultLoginException("vault.ssh." + name + ".hosts 가 없습니다");
            }
            List<String> targets = new ArrayList<>();
            for (Object host : hosts) {
                String target = host == null ? "" : host.toString().trim();
                if (!target.isEmpty()) {
                    targets.add(target);
                }
            }
            if (targets.isEmpty()) {
                throw new VaultLoginException("vault.ssh." + name + ".hosts 가 없습니다");
            }
            for (String target : targets) {
                if (!target.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}@[A-Za-z0-9][A-Za-z0-9.:_-]{0,253}") || !seen.add(target)) {
                    throw new VaultLoginException("vault.ssh." + name + ".hosts 의 " + target + " 을 쓸 수 없습니다");
                }
            }
            roles.add(new VaultSshRole(name, mount, List.copyOf(targets)));
        }
        return List.copyOf(roles);
    }

    private static String required(Map<?, ?> vault, String name) {
        Object raw = vault.get(name);
        if (raw == null) {
            throw new VaultLoginException("vault." + name + " 값이 없습니다");
        }
        String value = raw.toString().trim();
        if (value.isEmpty()) {
            throw new VaultLoginException("vault." + name + " 값이 없습니다");
        }
        return value;
    }

    private static Long longOrNull(String text) {
        try {
            return Long.valueOf(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer intOrNull(String text) {
        try {
            return Integer.valueOf(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
