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
    configureConnectionRoutes(InMemorySessionStore())
}

fun Application.configureConnectionRoutes(
    store: SessionStore,
    limiter: ConnectionRateLimiter = ConnectionRateLimiter(),
    authenticationTimeoutMillis: Long = 5_000,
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
            call.respond(HttpStatusCode.PayloadTooLarge, ErrorResponse("request_too_large", "Request exceeds 8 KiB"))
        }
    }

    val cleanup = launch {
        while (isActive) {
            delay(1_000)
            store.sweep()
            limiter.sweep()
        }
    }
    monitor.subscribe(ApplicationStopping) { cleanup.cancel(); store.close() }

    routing {
        get("/") { call.respondText("Presenter Pal Backend is Running!") }
        // Scope HTTP body limits away from the WebSocket upgrade transport.
        route("/v1/sessions") {
            install(RequestBodyLimit) { bodyLimit { 8_192 } }
            post {
                call.noStore()
                call.limit(limiter, "create", 10)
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
            install(RequestBodyLimit) { bodyLimit { 8_192 } }
            post {
                call.noStore()
                call.limit(limiter, "pair", 20)
                val request = call.receive<PairingRequest>()
                if (request.code.matches(Regex("[0-9]{4}"))) {
                    if (!limiter.allow("code:${request.code}", 5)) call.rateLimited()
                }
                call.respond(HttpStatusCode.Accepted, store.requestPairing(request))
            }
        }
        webSocket("/v1/ws") {
            if (!limiter.allow("socket:${call.request.local.remoteHost}", 30)) {
                rejectConnection("rate_limited", "Please try again later")
                return@webSocket
            }
            establishConnection(store, authenticationTimeoutMillis)
        }
    }
}

private fun ApplicationCall.noStore() = response.header(HttpHeaders.CacheControl, "no-store")

private fun ApplicationCall.limit(limiter: ConnectionRateLimiter, operation: String, maximum: Int) {
    if (!limiter.allow("$operation:${request.local.remoteHost}", maximum)) rateLimited()
}

private fun ApplicationCall.rateLimited(): Nothing {
    response.header(HttpHeaders.RetryAfter, "60")
    throw ConnectionFailure(429, "rate_limited", "Please try again in 60 seconds")
}

private fun ApplicationCall.bearerToken(): String {
    val header = request.headers[HttpHeaders.Authorization]
    if (header == null || !header.startsWith("Bearer ", ignoreCase = true)) {
        throw ConnectionFailure(401, "invalid_token", "A Bearer credential is required")
    }
    return header.substring(7).trim().takeIf { it.isNotEmpty() && it.length <= 128 }
        ?: throw ConnectionFailure(401, "invalid_token", "A Bearer credential is required")
}
