package beyond

import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.DefaultJson
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

@Serializable data class CreateProfileRequest(val name: String)
@Serializable data class TotalYearsRequest(val totalYears: Int?)
@Serializable data class SkillRequest(val level: Int, val years: Int)
@Serializable data class GoalRequest(val goalId: String)
@Serializable data class InterpretGoalRequest(val text: String)
@Serializable data class FreeTextGoalRequest(val name: String, val requirements: List<Requirement>)
@Serializable data class AddedGapRequest(val targetLevel: Int)
@Serializable data class LevelRequest(val level: Int)
@Serializable data class EvidenceRequest(val text: String)
@Serializable data class ConfirmEvidenceRequest(val accepted: Boolean? = null, val selfReportedLevel: Int? = null)

/** JSON API: the same profile operations as the HTML pages. */
fun Route.apiRoutes(service: LearningService) = route("/api") {
    get("/skills") { call.respond(service.graph.skills) }
    get("/goals") { call.respond(service.catalog.goals) }
    post("/goals/interpret") {
        val request = call.receive<InterpretGoalRequest>()
        call.respond(service.interpretGoal(request.text))
    }

    route("/profiles") {
        get { call.respond(service.listProfiles()) }
        post {
            val request = call.receive<CreateProfileRequest>()
            call.respond(HttpStatusCode.Created, service.createProfile(request.name))
        }
        route("/{id}") {
            get { call.respond(service.getProfile(call.profileId())) }
            put("/total-years") {
                val request = call.receive<TotalYearsRequest>()
                call.respond(service.setTotalYears(call.profileId(), request.totalYears))
            }
            put("/skills/{skillId}") {
                val request = call.receive<SkillRequest>()
                call.respond(service.setSkill(call.profileId(), call.skillId(), request.level, request.years))
            }
            delete("/skills/{skillId}") {
                call.respond(service.removeSkill(call.profileId(), call.skillId()))
            }
            put("/goal") {
                val request = call.receive<GoalRequest>()
                call.respondPathChange(service.chooseGoal(call.profileId(), request.goalId))
            }
            put("/free-text-goal") {
                val request = call.receive<FreeTextGoalRequest>()
                call.respondPathChange(service.applyFreeTextGoal(call.profileId(), request.name, request.requirements))
            }
            put("/added-gaps/{skillId}") {
                val request = call.receive<AddedGapRequest>()
                call.respondPathChange(service.addGap(call.profileId(), call.skillId(), request.targetLevel))
            }
            put("/removed-gaps/{skillId}") {
                call.respondPathChange(service.removeGap(call.profileId(), call.skillId()))
            }
            delete("/gap-overrides/{skillId}") {
                call.respondPathChange(service.undoGapOverride(call.profileId(), call.skillId()))
            }
            get("/gaps") {
                val id = call.profileId()
                call.respond(service.gapAnalysis(id) ?: throw NotFoundException("Profile $id has no goal yet"))
            }
            get("/path") {
                val id = call.profileId()
                call.respond(service.learningPath(id) ?: throw NotFoundException("Profile $id has no goal yet"))
            }
            get("/path/steps/{skillId}/coach") {
                call.respond(service.coachStep(call.profileId(), call.skillId()))
            }
            post("/path/re-rank") {
                call.respond(service.reRankPath(call.profileId()))
            }
            put("/path/steps/{skillId}/level") {
                val request = call.receive<LevelRequest>()
                call.respond(service.recordLevel(call.profileId(), call.skillId(), request.level))
            }
            post("/path/capstone/evidence") {
                val request = call.receive<EvidenceRequest>()
                call.respond(HttpStatusCode.Created, service.submitCapstoneEvidence(call.profileId(), request.text))
            }
            route("/path/steps/{skillId}/evidence") {
                post {
                    val request = call.receive<EvidenceRequest>()
                    call.respond(HttpStatusCode.Created, service.submitEvidence(call.profileId(), call.skillId(), request.text))
                }
                post("/{evidenceId}/confirm") {
                    val request = call.receive<ConfirmEvidenceRequest>()
                    call.respond(service.confirmEvidence(
                        call.profileId(), call.skillId(), call.evidenceId(), request.accepted, request.selfReportedLevel,
                    ))
                }
            }
        }
    }
}

/** Keeps the profile fields at the top level and adds the diff for this mutation. */
private suspend fun RoutingCall.respondPathChange(change: PathChange) {
    val profile = DefaultJson.encodeToJsonElement(change.profile).jsonObject
    respond(JsonObject(profile + ("diff" to DefaultJson.encodeToJsonElement(change.diff))))
}
