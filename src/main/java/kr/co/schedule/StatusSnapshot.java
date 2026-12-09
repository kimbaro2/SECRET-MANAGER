package kr.co.schedule;

import java.util.ArrayList;
import java.util.List;
import kr.co.domains.vault.TokenLifetime;
import kr.co.domains.vault.VaultNodeReport;

/**
 * 기동 시와, 노드 역할·스케줄러 생존·힙·인증서 남은 일수·토큰 남은 시간이 바뀔 때 남기는 상태 블록.
 * CPU 와 Vault 풀의 사용 중 연결 수만 바뀐 경우에는 다시 남기지 않는다.
 */
public final class StatusSnapshot {
    private static final long TOKEN_STEP_SECONDS = 60L;

    private final int ioLive;
    private final int ioSize;
    private final long heapUsedMb;
    private final long heapMaxMb;
    private final Integer cpuPercent;
    private final List<SchedulerHealth.State> schedules;
    private final Long certDays;
    private final Long tokenRemainingSeconds;
    private final int vaultLive;
    private final int vaultSize;
    private final List<VaultNodeReport> nodes;
    private final List<TokenLifetime> tokenLifetimes;
    private final String vaultHealth;
    private final int sshCached;
    private final int sshTargets;

    public StatusSnapshot(
            int ioLive,
            int ioSize,
            long heapUsedMb,
            long heapMaxMb,
            Integer cpuPercent,
            List<SchedulerHealth.State> schedules,
            Long certDays
    ) {
        this(ioLive, ioSize, heapUsedMb, heapMaxMb, cpuPercent, schedules, certDays, null, ioLive, ioSize, List.of(), List.of(), null, 0, 0);
    }

    public StatusSnapshot(
            int ioLive,
            int ioSize,
            long heapUsedMb,
            long heapMaxMb,
            Integer cpuPercent,
            List<SchedulerHealth.State> schedules,
            Long certDays,
            Long tokenRemainingSeconds
    ) {
        this(ioLive, ioSize, heapUsedMb, heapMaxMb, cpuPercent, schedules, certDays, tokenRemainingSeconds, ioLive, ioSize, List.of(), List.of(), null, 0, 0);
    }

    public StatusSnapshot(
            int ioLive,
            int ioSize,
            long heapUsedMb,
            long heapMaxMb,
            Integer cpuPercent,
            List<SchedulerHealth.State> schedules,
            Long certDays,
            Long tokenRemainingSeconds,
            int vaultLive,
            int vaultSize,
            List<VaultNodeReport> nodes,
            List<TokenLifetime> tokenLifetimes,
            String vaultHealth,
            int sshCached,
            int sshTargets
    ) {
        this.ioLive = ioLive;
        this.ioSize = ioSize;
        this.heapUsedMb = heapUsedMb;
        this.heapMaxMb = heapMaxMb;
        this.cpuPercent = cpuPercent;
        this.schedules = List.copyOf(schedules);
        this.certDays = certDays;
        this.tokenRemainingSeconds = tokenRemainingSeconds;
        this.vaultLive = vaultLive;
        this.vaultSize = vaultSize;
        this.nodes = List.copyOf(nodes);
        this.tokenLifetimes = List.copyOf(tokenLifetimes);
        this.vaultHealth = vaultHealth;
        this.sshCached = sshCached;
        this.sshTargets = sshTargets;
    }

    public boolean changedFrom(StatusSnapshot previous) {
        RuntimeReport runtime = new RuntimeReport(ioLive, ioSize, heapUsedMb, heapMaxMb);
        RuntimeReport before = new RuntimeReport(previous.ioLive, previous.ioSize, previous.heapUsedMb, previous.heapMaxMb);
        return runtime.changedFrom(before)
                || !schedules.equals(previous.schedules)
                || !java.util.Objects.equals(certDays, previous.certDays)
                || tokenRemainingChanged(previous.tokenRemainingSeconds, tokenRemainingSeconds)
                || tokensChanged(previous.tokenLifetimes, tokenLifetimes)
                || nodesChanged(previous.nodes, nodes)
                || !java.util.Objects.equals(vaultHealth, previous.vaultHealth)
                || sshCached != previous.sshCached
                || sshTargets != previous.sshTargets;
    }

    public String text() {
        StringBuilder builder = new StringBuilder();
        line(builder, "WITCOM SECRET MANAGER");
        line(builder, "- HTTP INBOUND POOL [" + ioLive + "/" + ioSize + "]");
        line(builder, "- VAULT SERVICE POOL [" + vaultLive + "/" + vaultSize + "]");
        if (!nodes.isEmpty()) {
            StringBuilder nodesLine = new StringBuilder("- VAULT NODES");
            for (VaultNodeReport node : nodes) {
                nodesLine.append(" [").append(node.address()).append(' ').append(node.role()).append(' ')
                        .append(node.used()).append('/').append(node.max()).append(']');
            }
            line(builder, nodesLine.toString());
        }
        line(builder, "- HMEM [" + heapUsedMb + "MB/" + heapMaxMb + "MB]");
        line(builder, "- USED CPU [" + (cpuPercent == null ? "-" : cpuPercent + "%") + "]");
        for (SchedulerHealth.State schedule : schedules) {
            line(builder, "- " + schedule.name() + " [" + scheduleState(schedule) + "]");
        }
        String lifetime = certDays == null ? "[-]" : "[" + certDays + "] DAYS";
        if (sshTargets > 0) {
            line(builder, "- SECRET ZERO CERT LIFETIME " + lifetime);
            line(builder, "- VAULT TOKEN LIFETIME " + tokenText());
            builder.append("- SSH CACHE [").append(sshCached).append('/').append(sshTargets).append(']');
        } else {
            line(builder, "- SECRET ZERO CERT LIFETIME " + lifetime);
            builder.append("- VAULT TOKEN LIFETIME ").append(tokenText());
        }
        return builder.toString();
    }

    private String scheduleState(SchedulerHealth.State schedule) {
        if (!schedule.alive()) {
            return "FAILED";
        }
        if (Schedules.HEALTH.equals(schedule.name()) && vaultHealth != null) {
            return vaultHealth;
        }
        return "OK";
    }

    private String tokenText() {
        if (tokenLifetimes.isEmpty()) {
            return tokenRemainingSeconds == null ? "[-]" : "[" + tokenRemainingSeconds + "] SECONDS";
        }
        if (tokenLifetimes.size() == 1) {
            Long seconds = tokenLifetimes.getFirst().seconds();
            return seconds == null ? "[-]" : "[" + seconds + "] SECONDS";
        }
        StringBuilder builder = new StringBuilder();
        for (TokenLifetime lifetime : tokenLifetimes) {
            if (!builder.isEmpty()) {
                builder.append(' ');
            }
            if (lifetime.seconds() == null) {
                builder.append('[').append(lifetime.address()).append(" -]");
            } else {
                builder.append('[').append(lifetime.address()).append(' ').append(lifetime.seconds()).append("s]");
            }
        }
        return builder.toString();
    }

    private static boolean tokensChanged(List<TokenLifetime> before, List<TokenLifetime> after) {
        if (before.size() != after.size()) {
            return !before.isEmpty() || !after.isEmpty();
        }
        for (int index = 0; index < before.size(); index++) {
            TokenLifetime left = before.get(index);
            TokenLifetime right = after.get(index);
            if (!left.address().equals(right.address()) || tokenRemainingChanged(left.seconds(), right.seconds())) {
                return true;
            }
        }
        return false;
    }

    private static boolean nodesChanged(List<VaultNodeReport> before, List<VaultNodeReport> after) {
        if (before.size() != after.size()) {
            return true;
        }
        for (int index = 0; index < before.size(); index++) {
            VaultNodeReport left = before.get(index);
            VaultNodeReport right = after.get(index);
            if (!left.address().equals(right.address()) || !left.role().equals(right.role()) || left.max() != right.max()) {
                return true;
            }
        }
        return false;
    }

    private static boolean tokenRemainingChanged(Long before, Long after) {
        if (before == null || after == null) {
            return !java.util.Objects.equals(before, after);
        }
        return Math.abs(before - after) >= TOKEN_STEP_SECONDS;
    }

    private static void line(StringBuilder builder, String text) {
        builder.append(text).append('\n');
    }

    public StatusSnapshot withVaultLive(int vaultLive, List<VaultNodeReport> nodes) {
        return new StatusSnapshot(ioLive, ioSize, heapUsedMb, heapMaxMb, cpuPercent, schedules, certDays, tokenRemainingSeconds, vaultLive, vaultSize, nodes, tokenLifetimes, vaultHealth, sshCached, sshTargets);
    }

    public StatusSnapshot withVaultHealth(String vaultHealth) {
        return new StatusSnapshot(ioLive, ioSize, heapUsedMb, heapMaxMb, cpuPercent, schedules, certDays, tokenRemainingSeconds, vaultLive, vaultSize, nodes, tokenLifetimes, vaultHealth, sshCached, sshTargets);
    }

    public StatusSnapshot withNodes(List<VaultNodeReport> nodes) {
        return new StatusSnapshot(ioLive, ioSize, heapUsedMb, heapMaxMb, cpuPercent, schedules, certDays, tokenRemainingSeconds, vaultLive, vaultSize, nodes, tokenLifetimes, vaultHealth, sshCached, sshTargets);
    }

    public StatusSnapshot withCpu(Integer cpuPercent) {
        return new StatusSnapshot(ioLive, ioSize, heapUsedMb, heapMaxMb, cpuPercent, schedules, certDays, tokenRemainingSeconds, vaultLive, vaultSize, nodes, tokenLifetimes, vaultHealth, sshCached, sshTargets);
    }

    public StatusSnapshot withSchedules(List<SchedulerHealth.State> schedules) {
        return new StatusSnapshot(ioLive, ioSize, heapUsedMb, heapMaxMb, cpuPercent, schedules, certDays, tokenRemainingSeconds, vaultLive, vaultSize, nodes, tokenLifetimes, vaultHealth, sshCached, sshTargets);
    }

    public StatusSnapshot withCertDays(Long certDays) {
        return new StatusSnapshot(ioLive, ioSize, heapUsedMb, heapMaxMb, cpuPercent, schedules, certDays, tokenRemainingSeconds, vaultLive, vaultSize, nodes, tokenLifetimes, vaultHealth, sshCached, sshTargets);
    }

    public StatusSnapshot withTokenRemaining(Long tokenRemainingSeconds) {
        return new StatusSnapshot(ioLive, ioSize, heapUsedMb, heapMaxMb, cpuPercent, schedules, certDays, tokenRemainingSeconds, vaultLive, vaultSize, nodes, tokenLifetimes, vaultHealth, sshCached, sshTargets);
    }

    public List<VaultNodeReport> nodes() {
        return nodes;
    }
}
