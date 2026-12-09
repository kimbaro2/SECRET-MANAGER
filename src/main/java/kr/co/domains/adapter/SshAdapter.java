package kr.co.domains.adapter;

import java.util.LinkedHashMap;
import java.util.Map;
import kr.co.domains.vault.VaultLoginException;
import kr.co.domains.wsm.SshBoard;
import kr.co.domains.wsm.SshCatalog;
import kr.co.domains.wsm.SshKeyMaterial;
import kr.co.domains.wsm.SshKeys;
import kr.co.domains.wsm.SshRoute;
import kr.co.domains.wsm.SshSign;
import kr.co.http.CallContext;
import kr.co.http.HttpTrace;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 스케줄러가 Vault 에 서명한 결과를 serving 맵에 둔다.
 * 클라이언트 API 는 그 맵만 읽는다.
 */
public final class SshAdapter implements SshBoard {
    @FunctionalInterface
    public interface SignKey {
        String sign(CallContext call, String publicKey, String principal, String mount, String role);
    }

    public record CacheSize(int cached, int targets) {
    }

    private static final Logger log = LoggerFactory.getLogger(SshAdapter.class);
    private final SshCatalog catalog;
    private final String keyType;
    private final SshMaps maps;
    private final SignKey signKey;

    public SshAdapter() {
        this(new SshCatalog(java.util.List.of()), "ed25519", (call, publicKey, principal, mount, role) -> {
            throw new VaultLoginException("SSH 서명이 구성되지 않았습니다");
        });
    }

    public SshAdapter(SshCatalog catalog, String keyType, SignKey signKey) {
        this(catalog, keyType, new SshMaps(), signKey);
    }

    public SshAdapter(SshCatalog catalog, String keyType, SshMaps maps, SignKey signKey) {
        this.catalog = catalog;
        this.keyType = keyType;
        this.maps = maps;
        this.signKey = signKey;
    }

    @Override
    public SshSign cached(String target) {
        SshCached cached = maps.get(target);
        if (cached == null) {
            return new SshSign.Failed();
        }
        return new SshSign.Signed(cached.privateKey(), cached.signedKey());
    }

    public void store(CallContext call) {
        Map<String, SshCached> previous = maps.snapshot();
        Map<String, SshCached> next = new LinkedHashMap<>();
        for (String target : catalog.targets()) {
            SshCached signed = signOne(call, target);
            if (signed != null) {
                next.put(target, signed);
            } else {
                SshCached kept = previous.get(target);
                if (kept != null) {
                    next.put(target, kept);
                }
            }
        }
        maps.publish(next);
    }

    public CacheSize cacheSize() {
        return new CacheSize(maps.snapshot().size(), catalog.targets().size());
    }

    private SshCached signOne(CallContext call, String target) {
        SshRoute route = catalog.find(target);
        if (route == null) {
            return null;
        }
        SshKeyMaterial material;
        try {
            material = SshKeys.generate(keyType);
        } catch (RuntimeException e) {
            HttpTrace.within(call, () -> log.warn("SSH 키를 만들지 못했습니다. target={}", target));
            return null;
        }
        try {
            String signedKey = signKey.sign(call, material.publicKey(), route.principal(), route.mount(), route.role());
            return new SshCached(material.privateKey(), signedKey);
        } catch (VaultLoginException e) {
            if (Thread.currentThread().isInterrupted()) {
                throw e;
            }
            HttpTrace.within(call, () -> log.warn("SSH 서명에 실패했습니다. role={} {}", route.role(), e.outcome()));
            return null;
        } catch (RuntimeException e) {
            if (Thread.currentThread().isInterrupted()) {
                throw e;
            }
            HttpTrace.within(call, () -> log.warn("SSH 서명에 실패했습니다. role={}", route.role()));
            return null;
        }
    }
}
