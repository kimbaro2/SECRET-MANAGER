package kr.co.route

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kr.co.WsmAttribute
import kr.co.domains.wsm.KvListResult
import kr.co.domains.wsm.KvLookup
import kr.co.domains.wsm.KvMutation
import kr.co.domains.wsm.KvRegistration
import kr.co.domains.wsm.SshSign
import kr.co.domains.wsm.TokenIssue
import kr.co.domains.wsm.Wsm
import kr.co.http.AccessLogPlugin
import kr.co.http.CallContextKey
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

fun Application.configureRouting() {
    install(AccessLogPlugin)
    val wsm = attributes[WsmAttribute]
    routing {
        get("/") {
            call.respondText("Hello, World!")
        }
        get("/json/kotlinx-serialization") {
            call.respond(mapOf("hello" to "world"))
        }
        inboundApi(wsm)
    }
}

private fun Route.inboundApi(wsm: Wsm) {
    route("/api/v1") {
        post("/auth/token") {
            when (val issued = wsm.issueToken(call.receive<TokenRequest>().client_id)) {
                is TokenIssue.Issued -> call.respond(TokenResponse(issued.token))
                TokenIssue.Blank -> call.respond(HttpStatusCode.BadRequest)
                TokenIssue.Unregistered -> call.respond(HttpStatusCode.Unauthorized)
            }
        }
        authenticate {
            get("/auth/client") {
                val clientId = wsm.client(call.principal<JWTPrincipal>()?.payload?.subject)
                if (clientId == null) {
                    call.respond(HttpStatusCode.Unauthorized)
                    return@get
                }
                call.respond(ClientResponse(clientId))
            }
            get("/secrets/kv") {
                when (val listed = wsm.allKvPaths(call.attributes[CallContextKey])) {
                    is KvListResult.Listed -> call.respond(KvPathListResponse(listed.paths))
                    KvListResult.Forbidden -> call.respond(HttpStatusCode.Forbidden)
                    KvListResult.Failed -> call.respond(HttpStatusCode.ServiceUnavailable)
                }
            }
            post("/secrets/kv") {
                val registered = wsm.register(call.attributes[CallContextKey], call.receive<KvReadRequest>().kv_path)
                when (registered) {
                    is KvRegistration.Stored -> call.respond(KvReadResponse(registered.path))
                    KvRegistration.Invalid -> call.respond(HttpStatusCode.BadRequest)
                    KvRegistration.Missing -> call.respond(HttpStatusCode.NotFound)
                    KvRegistration.Failed -> call.respond(HttpStatusCode.ServiceUnavailable)
                }
            }
            get("/secrets/kv/{kv_path}") {
                when (val found = wsm.lookup(call.parameters["kv_path"])) {
                    is KvLookup.Found -> call.respond(KvSnapshotResponse(found.path, found.data))
                    KvLookup.Invalid -> call.respond(HttpStatusCode.BadRequest)
                    KvLookup.Missing -> call.respond(HttpStatusCode.NotFound)
                }
            }

            post("/secrets/kv/{kv_path}") {
                val dataObject = try {
                    Json.parseToJsonElement(call.receiveText()) as? JsonObject
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (dataObject == null) {
                    call.respond(HttpStatusCode.BadRequest)
                    return@post
                }
                val changed = wsm.create(
                    call.attributes[CallContextKey],
                    call.parameters["kv_path"],
                    dataObject,
                )
                if (changed is KvMutation.Changed) {
                    call.respond(HttpStatusCode.Created, KvReadResponse(changed.path))
                } else {
                    call.respond(mutationStatus(changed))
                }
            }

            put("/secrets/kv/{kv_path}") {
                val dataObject = try {
                    Json.parseToJsonElement(call.receiveText()) as? JsonObject
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (dataObject == null) {
                    call.respond(HttpStatusCode.BadRequest)
                    return@put
                }
                val changed = wsm.update(
                    call.attributes[CallContextKey],
                    call.parameters["kv_path"],
                    dataObject,
                )
                if (changed is KvMutation.Changed) {
                    call.respond(KvReadResponse(changed.path))
                } else {
                    call.respond(mutationStatus(changed))
                }
            }

            post("/ssh-certificates") {
                val request = try {
                    call.receive<SshCertificateRequest>()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    call.respond(HttpStatusCode.BadRequest)
                    return@post
                }
                when (val signed = wsm.signSsh(request.target)) {
                    is SshSign.Signed -> call.respond(SshCertificateResponse(signed.privateKey, signed.signedKey))
                    SshSign.Invalid -> call.respond(HttpStatusCode.BadRequest)
                    SshSign.Forbidden -> call.respond(HttpStatusCode.Forbidden)
                    SshSign.Failed -> call.respond(HttpStatusCode.ServiceUnavailable)
                }
            }
            delete("/secrets/kv/{kv_path}") {
                val changed = wsm.delete(call.attributes[CallContextKey], call.parameters["kv_path"])
                if (changed is KvMutation.Changed) {
                    call.respond(KvReadResponse(changed.path))
                } else {
                    call.respond(mutationStatus(changed))
                }
            }
        }
    }
}

private fun mutationStatus(mutation: KvMutation): HttpStatusCode = when (mutation) {
    is KvMutation.Changed -> HttpStatusCode.Created
    KvMutation.Invalid -> HttpStatusCode.BadRequest
    KvMutation.Missing -> HttpStatusCode.NotFound
    KvMutation.Forbidden -> HttpStatusCode.Forbidden
    KvMutation.Conflict -> HttpStatusCode.Conflict
    KvMutation.Failed -> HttpStatusCode.ServiceUnavailable
}
