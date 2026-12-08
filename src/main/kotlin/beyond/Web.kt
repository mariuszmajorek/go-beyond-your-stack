package beyond

import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.routing
import kotlinx.serialization.Serializable

@Serializable
data class ErrorBody(val error: String)

/** Wires the HTML pages and the JSON API onto one LearningService. */
fun Application.module(service: LearningService) {
    install(ContentNegotiation) { json() }
    install(StatusPages) {
        exception<ValidationException> { call, e -> call.respondError(HttpStatusCode.BadRequest, e) }
        exception<NotFoundException> { call, e -> call.respondError(HttpStatusCode.NotFound, e) }
        exception<BadRequestException> { call, e -> call.respondError(HttpStatusCode.BadRequest, e) }
    }
    routing {
        apiRoutes(service)
        pageRoutes(service)
    }
}

/** JSON for the API, plain text for pages (form validation errors on pages are redirected, see Pages.kt). */
private suspend fun ApplicationCall.respondError(status: HttpStatusCode, e: Exception) {
    val message = e.message.orEmpty()
    if (request.path().startsWith("/api")) respond(status, ErrorBody(message))
    else respondText(message, status = status)
}

internal fun RoutingCall.profileId(): Long =
    parameters["id"]?.toLongOrNull() ?: throw NotFoundException("Profile ${parameters["id"]} not found")

internal fun RoutingCall.skillId(): Int =
    parameters["skillId"]?.toIntOrNull() ?: throw ValidationException("Skill id must be a number, got ${parameters["skillId"]}")

internal fun RoutingCall.evidenceId(): String =
    parameters["evidenceId"] ?: throw NotFoundException("Evidence not found")
