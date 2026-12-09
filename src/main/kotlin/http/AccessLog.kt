package kr.co.http

import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.hooks.ResponseSent
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.util.AttributeKey

val CallContextKey = AttributeKey<CallContext>("wsm.call")

private val startedKey = AttributeKey<Long>("wsm.started")

val AccessLogPlugin = createApplicationPlugin(name = "WsmAccessLog") {
    onCall { call ->
        val context = CallContext.fromHeader(
            call.request.headers[CallContext.HEADER],
            call.request.local.remoteAddress,
        )
        val method = call.request.httpMethod.value
        val path = call.request.path()
        context.onVault = {
            HttpTrace.info(
                HttpTrace.ACCESS_LOGGER,
                context,
                HttpTrace.clientReceivedLine(method, path, context.clientIp),
            )
        }
        call.attributes.put(CallContextKey, context)
        call.attributes.put(startedKey, System.nanoTime())
        call.response.header(CallContext.HEADER, context.requestId)
    }
    on(ResponseSent) { call ->
        val context = call.attributes.getOrNull(CallContextKey) ?: return@on
        val started = call.attributes.getOrNull(startedKey) ?: return@on
        val elapsed = (System.nanoTime() - started) / 1_000_000
        val status = call.response.status()?.value?.toString() ?: "-"
        HttpTrace.info(
            HttpTrace.ACCESS_LOGGER,
            context,
            HttpTrace.clientLine(
                call.request.httpMethod.value,
                call.request.path(),
                context.clientIp,
                status,
                elapsed,
            ),
        )
    }
}
