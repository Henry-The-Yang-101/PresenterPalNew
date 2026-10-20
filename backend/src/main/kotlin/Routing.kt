package com.presenterpal

import com.presenterpal.connection.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.plugins.*
import io.ktor.server.plugins.bodylimit.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

fun Application.configureRouting() {
    val config = ConnectionConfig.from(environment.config)
    configureConnectionRoutes(InMemorySessionStore(config.session), config)
}

fun Application.configureConnectionRoutes(
    store: SessionStore,
    config: ConnectionConfig,
    limiter: ConnectionRateLimiter = ConnectionRateLimiter(config.rateLimits),
) {
    install(ContentNegotiation) { json(protocolJson) }
    install(StatusPages) {
        exception<ConnectionFailure> { call, cause ->
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respond(HttpStatusCode.fromValue(cause.status), ErrorResponse(cause.error, cause.message))
        }
        exception<BadRequestException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("invalid_request", "Expected a valid JSON request"))
        }
        exception<io.ktor.server.plugins.ContentTransformationException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("invalid_request", "Expected a valid JSON request"))
        }
        exception<PayloadTooLargeException> { call, _ ->
            call.respond(HttpStatusCode.PayloadTooLarge, ErrorResponse("request_too_large", "Request exceeds ${config.httpMaxBodyBytes} bytes"))
        }
    }

    val cleanup = launch {
        while (isActive) {
            delay(config.cleanupIntervalMillis)
            store.sweep()
            limiter.sweep()
        }
    }
    monitor.subscribe(ApplicationStopping) { cleanup.cancel(); store.close() }

    routing {
        get("/") { call.respondText("Presenter Pal Backend is Running!") }
        // Scope HTTP body limits away from the WebSocket upgrade transport.
        route("/v1/sessions") {
            install(RequestBodyLimit) { bodyLimit { config.httpMaxBodyBytes } }
            post {
                call.noStore()
                call.limit(limiter, "create", config.rateLimits.sessionCreationsPerIp, config.rateLimits)
                call.respond(HttpStatusCode.Created, store.create())
            }
            post("/{id}/pairing-requests/{requestId}/decision") {
                call.noStore()
                val token = call.bearerToken()
                val decision = call.receive<PairingDecision>()
                store.decide(token, call.parameters["id"]!!, call.parameters["requestId"]!!, decision.approved)
                call.respond(HttpStatusCode.NoContent)
            }
            delete("/{id}") {
                call.noStore()
                store.end(call.bearerToken(), call.parameters["id"]!!)
                call.respond(HttpStatusCode.NoContent)
            }
        }
        route("/v1/pairing-requests") {
            install(RequestBodyLimit) { bodyLimit { config.httpMaxBodyBytes } }
            post {
                call.noStore()
                call.limit(limiter, "pair", config.rateLimits.pairingAttemptsPerIp, config.rateLimits)
                val request = call.receive<PairingRequest>()
                if (request.code.matches(Regex("[0-9]{4}"))) {
                    if (!limiter.allow("code:${request.code}", config.rateLimits.pairingAttemptsPerCode)) {
                        call.rateLimited(config.rateLimits.retryAfterSeconds)
                    }
                }
                call.respond(HttpStatusCode.Accepted, store.requestPairing(request))
            }
        }
        route("/v1/previews") {
            install(RequestBodyLimit) { bodyLimit { MAX_PREVIEW_BYTES.toLong() } }
            post("/{id}/{instanceId}/{slideId}") {
                call.noStore()
                val token = call.bearerToken()
                call.limit(limiter, "preview", 120, config.rateLimits)
                if (call.request.contentType().withoutParameters() != ContentType.Image.PNG) {
                    throw ConnectionFailure(415, "invalid_preview", "Expected image/png")
                }
                val bytes = call.receive<ByteArray>()
                call.respond(HttpStatusCode.Created, store.uploadPreview(token, call.parameters["id"]!!,
                    call.parameters["instanceId"]!!, call.parameters["slideId"]!!, bytes))
            }
            get("/{id}/{previewId}") {
                call.noStore()
                val preview = store.downloadPreview(call.bearerToken(), call.parameters["id"]!!, call.parameters["previewId"]!!)
                call.response.header("X-Content-Type-Options", "nosniff")
                call.respondBytes(preview.bytes, ContentType.Image.PNG)
            }
        }
        webSocket("/v1/ws") {
            if (!limiter.allow("socket:${call.clientIp(config.rateLimits)}", config.rateLimits.websocketConnectionsPerIp)) {
                rejectConnection("rate_limited", "Please try again later")
                return@webSocket
            }
            establishConnection(store, config.authenticationTimeoutMillis)
        }
    }
}

private fun ApplicationCall.noStore() = response.header(HttpHeaders.CacheControl, "no-store")

private fun ApplicationCall.clientIp(policy: RateLimitPolicy): String = rateLimitClientIp(
    // remoteHost may reverse-resolve 127.0.0.1 to "localhost" in Netty.
    request.local.remoteAddress, request.headers["X-Real-IP"], policy.trustLoopbackProxy,
)

private fun ApplicationCall.limit(limiter: ConnectionRateLimiter, operation: String, maximum: Int, policy: RateLimitPolicy) {
    if (!limiter.allow("$operation:${clientIp(policy)}", maximum)) rateLimited(policy.retryAfterSeconds)
}

private fun ApplicationCall.rateLimited(retryAfterSeconds: Long): Nothing {
    response.header(HttpHeaders.RetryAfter, retryAfterSeconds.toString())
    throw ConnectionFailure(429, "rate_limited", "Please try again in $retryAfterSeconds seconds")
}

private fun ApplicationCall.bearerToken(): String {
    val header = request.headers[HttpHeaders.Authorization]
    if (header == null || !header.startsWith("Bearer ", ignoreCase = true)) {
        throw ConnectionFailure(401, "invalid_token", "A Bearer credential is required")
    }
    return header.substring(7).trim().takeIf { it.isNotEmpty() && it.length <= 128 }
        ?: throw ConnectionFailure(401, "invalid_token", "A Bearer credential is required")
}
