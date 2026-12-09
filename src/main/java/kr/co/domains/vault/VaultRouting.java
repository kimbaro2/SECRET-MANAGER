package kr.co.domains.vault;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class VaultRouting {
    private VaultRouting() {
    }

    /** 풀 최대를 주소 수로 나눈다. 앞 주소가 나머지를 가진다. */
    public static List<Integer> shares(int poolMax, int count) {
        if (count <= 0 || poolMax <= 0) {
            return new ArrayList<>(java.util.Collections.nCopies(Math.max(count, 0), 0));
        }
        int base = poolMax / count;
        int extra = poolMax % count;
        List<Integer> shares = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            shares.add(base + (index < extra ? 1 : 0));
        }
        return shares;
    }

    /**
     * 쓰기는 active, 읽기는 active 와 performance standby.
     * 후보가 둘 다 active 이면 헬스 응답이 짧은 쪽을 앞에 둔다. 같으면 주소 순서를 유지한다.
     * 그 외에는 커서부터 한 바퀴 돌리고, 몫을 다 쓴 노드는 빠진다.
     */
    public static List<VaultEndpoint> candidates(List<VaultEndpoint> nodes, int cursor, boolean write) {
        List<VaultEndpoint> usable = new ArrayList<>();
        for (VaultEndpoint node : nodes) {
            boolean allowed = write
                    ? node.role().acceptsWrite()
                    : node.role().acceptsWrite() || node.role() == VaultNodeRole.PERF;
            if (allowed && node.inFlight() < node.max()) {
                usable.add(node);
            }
        }
        if (usable.isEmpty()) {
            return List.of();
        }
        boolean allActive = usable.size() >= 2;
        for (VaultEndpoint node : usable) {
            if (node.role() != VaultNodeRole.ACTIVE) {
                allActive = false;
                break;
            }
        }
        if (allActive) {
            return usable.stream()
                    .sorted(Comparator.comparingLong(VaultEndpoint::healthMs).thenComparing(VaultEndpoint::address))
                    .toList();
        }
        int start = Math.floorMod(cursor, usable.size());
        List<VaultEndpoint> ordered = new ArrayList<>(usable.size());
        for (int offset = 0; offset < usable.size(); offset++) {
            ordered.add(usable.get((start + offset) % usable.size()));
        }
        return ordered;
    }
}
