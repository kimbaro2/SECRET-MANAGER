package kr.co;

import java.time.Instant;
import kr.co.domains.adapter.Adapter;
import kr.co.domains.adapter.SshAdapter;
import kr.co.domains.vault.CertificateFiles;
import kr.co.domains.vault.CertificateLifetime;
import kr.co.domains.vault.ClientTls;
import kr.co.domains.vault.SecretZero;
import kr.co.domains.vault.StartupRecovery;
import kr.co.domains.vault.VaultClient;
import kr.co.domains.vault.VaultCluster;
import kr.co.domains.vault.VaultSettings;
import kr.co.domains.wsm.ClientDirectory;
import kr.co.domains.wsm.JwtTokens;
import kr.co.domains.wsm.SigningKey;
import kr.co.domains.wsm.SshCatalog;
import kr.co.domains.wsm.SshRole;
import kr.co.domains.wsm.Wsm;
import kr.co.schedule.RuntimeReport;
import kr.co.schedule.RuntimeWatch;
import kr.co.schedule.ScheduleLifecycle;
import kr.co.schedule.Schedules;
import kr.co.schedule.SchedulerHealth;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class Main {
    public static void main(String[] args) {
        SpringApplication.run(Main.class, args);
    }

    @Bean
    VaultSettings vaultSettings() {
        return VaultSettings.load();
    }

    @Bean
    SwaggerSettings swaggerSettings() {
        SwaggerSettings settings = SwaggerSettings.load();
        SwaggerStartedLog.setEnabled(settings.enabled());
        return settings;
    }

    @Bean
    StartupRecovery startupRecovery(VaultSettings settings) {
        return new StartupRecovery(CertificateFiles.recoverMissing(settings));
    }

    @Bean(destroyMethod = "close")
    VaultClient vaultClient(VaultSettings settings, StartupRecovery recovery) {
        ClientTls tls = ClientTls.load(settings.caPath(), settings.certPath(), settings.keyPath());
        CertificateFiles.seedCustody(settings);
        return new VaultClient(settings, tls);
    }

    @Bean
    VaultCluster vaultCluster(VaultSettings settings, VaultClient client) {
        return new VaultCluster(settings, client, RuntimeReport.ioParallelism());
    }

    @Bean
    SshCatalog sshCatalog(VaultSettings settings) {
        return new SshCatalog(settings.sshRoles().stream()
                .map(role -> new SshRole(role.role(), role.mount(), role.hosts()))
                .toList());
    }

    @Bean
    SshAdapter sshAdapter(SshCatalog catalog, VaultSettings settings, VaultCluster cluster) {
        return new SshAdapter(catalog, settings.sshKeyType(), (call, publicKey, principal, mount, role) ->
                cluster.sign(call, publicKey, principal, mount, role));
    }

    @Bean
    Adapter adapter(VaultCluster cluster) {
        return new Adapter(cluster::read, cluster::list, cluster::create, cluster::update, cluster::delete);
    }

    @Bean
    SecretZero secretZero(VaultSettings settings, VaultCluster cluster, VaultClient client, StartupRecovery recovery) {
        return new SecretZero(
                settings,
                (commonName, call) -> cluster.issue(call, commonName),
                client::reload,
                recovery.recovered()
        );
    }

    @Bean
    SigningKey signingKey() {
        return new SigningKey();
    }

    @Bean
    JwtTokens jwtTokens(SigningKey signingKey) {
        return new JwtTokens(signingKey);
    }

    @Bean
    Wsm wsm(JwtTokens tokens, Adapter adapter, SshAdapter sshAdapter, SshCatalog catalog) {
        return new Wsm(new ClientDirectory(), tokens, adapter, sshAdapter, catalog);
    }

    @Bean
    SchedulerHealth schedulerHealth() {
        return new SchedulerHealth();
    }

    @Bean
    Schedules schedules(
            SecretZero secretZero,
            VaultSettings settings,
            VaultCluster cluster,
            Adapter adapter,
            SshAdapter sshAdapter,
            RuntimeWatch watch
    ) {
        return new Schedules(
                call -> secretZero.issueCertificate(call),
                settings.checkInterval(),
                cluster::probe,
                watch::publish,
                cluster::loginDue,
                adapter::store,
                call -> sshAdapter.store(call),
                settings.sshRefreshInterval()
        );
    }

    @Bean
    RuntimeWatch runtimeWatch(SchedulerHealth health, VaultSettings settings, VaultCluster cluster, SshAdapter sshAdapter) {
        return new RuntimeWatch(
                health,
                () -> CertificateLifetime.remainingDays(ClientTls.expiresAt(settings.certPath()), Instant.now()),
                cluster::watch,
                sshAdapter::cacheSize
        );
    }

    @Bean
    ScheduleLifecycle scheduleLifecycle(Schedules schedules, RuntimeWatch watch, SchedulerHealth health) {
        return new ScheduleLifecycle(schedules, watch, health);
    }
}
