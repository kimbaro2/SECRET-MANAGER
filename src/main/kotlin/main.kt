package kr.co

import java.time.Instant
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kr.co.KvBoardAttribute
import kr.co.SshBoardAttribute
import kr.co.SshCatalogAttribute
import kr.co.domains.adapter.Adapter
import kr.co.domains.adapter.SshAdapter
import kr.co.domains.wsm.SshCatalog
import kr.co.domains.wsm.SshRole
import kr.co.route.configureRouting
import kr.co.schedule.RuntimeReport
import kr.co.schedule.RuntimeWatch
import kr.co.schedule.SchedulerHealth
import kr.co.schedule.Schedules
import kr.co.domains.vault.CertificateFiles
import kr.co.domains.vault.CertificateLifetime
import kr.co.domains.vault.ClientTls
import kr.co.domains.vault.SecretZero
import kr.co.domains.vault.VaultClient
import kr.co.domains.vault.VaultCluster
import kr.co.domains.vault.VaultSettings
import kr.co.route.configureSwagger

fun main() {
    val settings = VaultSettings.load()
    val swagger = SwaggerSettings.load()
    // 활성 pem 이 없으면 보관본으로 되돌린다. 되돌린 쌍은 첫 스케줄에서 재발급한다.
    val recovered = CertificateFiles.recoverMissing(settings)
    val tls = ClientTls.load(settings.caPath, settings.certPath, settings.keyPath)
    val client = VaultClient(settings, tls)
    val cluster = VaultCluster(settings, client, RuntimeReport.ioParallelism())
    val sshCatalog = SshCatalog(settings.sshRoles.map { SshRole(it.role, it.mount, it.hosts) })
    val sshAdapter = SshAdapter(
        catalog = sshCatalog,
        keyType = settings.sshKeyType,
        signKey = { call, publicKey, principal, mount, role ->
            cluster.sign(call, publicKey, principal, mount, role)
        },
    )
    val adapter = Adapter(
        readKv = { call, path -> cluster.read(call, path) },
        listKv = { call -> cluster.list(call) },
        createKv = { call, path, data -> cluster.create(call, path, data) },
        updateKv = { call, path, data -> cluster.update(call, path, data) },
        deleteKv = { call, path -> cluster.delete(call, path) },
    )
    CertificateFiles.seedCustody(settings)
    val secretZero = SecretZero(
        settings,
        issue = { commonName, call -> cluster.issue(call, commonName) },
        reload = client::reload,
        rotateOnStart = recovered,
    )
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    Runtime.getRuntime().addShutdownHook(Thread {
        scope.cancel()
        client.close()
    })
    val health = SchedulerHealth()
    val watch = RuntimeWatch(
        health,
        certLifetimeDays = {
            CertificateLifetime.remainingDays(ClientTls.expiresAt(settings.certPath), Instant.now())
        },
        vaultWatch = { cluster.watch() },
        sshCache = sshAdapter::cacheSize,
    )
    Schedules(
        issueCertificate = { call -> secretZero.issueCertificate(call = call) },
        interval = settings.checkInterval,
        probeHealth = cluster::probe,
        afterProbe = watch::publish,
        maintainLogin = cluster::loginDue,
        refreshKv = adapter::store,
        refreshSsh = sshAdapter::store,
        sshInterval = settings.sshRefreshInterval,
    ).start(scope, health)
    watch.start(scope)
    if (swagger.enabled) {
        SwaggerStartedLog.enabled = true
    }
    embeddedServer(CIO, port = 8080) {
        attributes.put(KvBoardAttribute, adapter)
        attributes.put(SshCatalogAttribute, sshCatalog)
        attributes.put(SshBoardAttribute, sshAdapter)
        configureSerialization()
        configureSecurity()
        configureRouting()
        if (swagger.enabled) {
            configureSwagger()
        }
    }.start(wait = true)
}
