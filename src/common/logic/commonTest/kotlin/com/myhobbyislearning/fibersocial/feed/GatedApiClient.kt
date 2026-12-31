package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json

/**
 * Lets a test stop a request half way and choose whether the next ones fail, so it can look at
 * a view model's state while a refresh is in flight.
 */
class RequestGate {
    /** While set, every request waits for it before it answers. */
    var hold: CompletableDeferred<Unit>? = null

    /** While `true`, every request fails with a network error. */
    var failing: Boolean = false
}

/** Client that answers every GET with [body] for its path, subject to [gate]. */
fun gatedApiClient(
    gate: RequestGate,
    contentType: ContentType,
    body: (path: String) -> String,
): RavelryApiClient {
    val engine = inlineMockEngine { request ->
        gate.hold?.await()
        if (gate.failing) error("Simulated network error")
        respond(
            content = body(request.url.encodedPath),
            status = HttpStatusCode.OK,
            headers = headersOf("Content-Type", contentType.toString()),
        )
    }
    val client = HttpClient(engine) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }
    return RavelryApiClient(client, FakeFeedTokenStorage())
}
