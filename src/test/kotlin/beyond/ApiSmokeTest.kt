package beyond

import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.testcontainers.postgresql.PostgreSQLContainer

/** The one end-to-end check: JSON API → LearningService → Postgres (profiles, goals, gaps), with a "restart" in the middle. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApiSmokeTest {
    private val postgres = PostgreSQLContainer("postgres:17").apply { start() }
    private val config = DbConfig(postgres.jdbcUrl, postgres.username, postgres.password)

    @AfterAll
    fun stop() = postgres.stop()

    private fun ApplicationTestBuilder.app(): HttpClient {
        val service = SkillGraph.load().let { graph ->
            LearningService(PostgresProfileRepository(Db.connect(config)), graph, GoalCatalog.load(graph))
        }
        application { module(service) }
        return createClient { install(ContentNegotiation) { json() } }
    }

    @Test
    fun `profile and goal operations go through the JSON API and survive a restart`() {
        var id = 0L
        testApplication {
            val client = app()

            val created = client.post("/api/profiles") {
                contentType(ContentType.Application.Json); setBody(mapOf("name" to "Smoke dev"))
            }
            created.status shouldBe HttpStatusCode.Created
            id = created.body<Profile>().id

            client.put("/api/profiles/$id/total-years") {
                contentType(ContentType.Application.Json); setBody(mapOf("totalYears" to 6))
            }.status shouldBe HttpStatusCode.OK
            client.put("/api/profiles/$id/skills/92") {
                contentType(ContentType.Application.Json); setBody(mapOf("level" to 3, "years" to 4))
            }.status shouldBe HttpStatusCode.OK
            client.put("/api/profiles/$id/skills/14") {
                contentType(ContentType.Application.Json); setBody(mapOf("level" to 1, "years" to 1))
            }.status shouldBe HttpStatusCode.OK
            client.delete("/api/profiles/$id/skills/14").status shouldBe HttpStatusCode.OK

            client.get("/api/profiles/$id/gaps").status shouldBe HttpStatusCode.NotFound
            client.get("/api/goals").body<List<Goal>>().map { it.id } shouldContain "python-data"
            client.put("/api/profiles/$id/goal") {
                contentType(ContentType.Application.Json); setBody(mapOf("goalId" to "python-data"))
            }.status shouldBe HttpStatusCode.OK
            client.put("/api/profiles/$id/goal") {
                contentType(ContentType.Application.Json); setBody(mapOf("goalId" to "astronaut"))
            }.status shouldBe HttpStatusCode.BadRequest

            // No API key in tests: the interpretation falls back to the nearest catalog goal, with the reason.
            val interpretation = client.post("/api/goals/interpret") {
                contentType(ContentType.Application.Json); setBody(mapOf("text" to "Python data stack"))
            }.body<GoalInterpretation>()
            interpretation.source shouldBe InterpretationSource.FALLBACK
            interpretation.goal.id shouldBe "python-data"
            interpretation.notice shouldNotBe null

            // A free-text goal replaces the catalog goal and survives the restart; then the catalog goal comes back.
            client.put("/api/profiles/$id/free-text-goal") {
                contentType(ContentType.Application.Json)
                setBody(FreeTextGoalRequest("Go microservices", listOf(Requirement(52, 3), Requirement(92, 2))))
            }.status shouldBe HttpStatusCode.OK
            client.put("/api/profiles/$id/free-text-goal") {
                contentType(ContentType.Application.Json)
                setBody(FreeTextGoalRequest("Ghost", listOf(Requirement(999_999, 3))))
            }.status shouldBe HttpStatusCode.BadRequest

            client.put("/api/profiles/$id/skills/92") {
                contentType(ContentType.Application.Json); setBody(mapOf("level" to 5, "years" to 4))
            }.status shouldBe HttpStatusCode.BadRequest
            client.put("/api/profiles/$id/skills/999999") {
                contentType(ContentType.Application.Json); setBody(mapOf("level" to 2, "years" to 1))
            }.status shouldBe HttpStatusCode.BadRequest
            client.get("/api/profiles/424242").status shouldBe HttpStatusCode.NotFound
        }

        testApplication {
            val client = app()

            val profile = client.get("/api/profiles/$id").body<Profile>()
            profile.name shouldBe "Smoke dev"
            profile.totalYears shouldBe 6
            profile.skills shouldContainExactly listOf(ProfileSkill(skillId = 92, level = 3, years = 4))
            profile.goalId shouldBe null
            profile.freeTextGoal shouldBe freeTextGoal("Go microservices", listOf(Requirement(52, 3), Requirement(92, 2)))
            client.get("/api/profiles/$id/gaps").body<GapAnalysis>().gaps shouldContainExactly
                listOf(RequiredSkill(skillId = 52, currentLevel = 0, targetLevel = 3))

            client.put("/api/profiles/$id/goal") {
                contentType(ContentType.Application.Json); setBody(mapOf("goalId" to "python-data"))
            }.status shouldBe HttpStatusCode.OK
            client.get("/api/profiles/$id").body<Profile>().freeTextGoal shouldBe null
            val analysis = client.get("/api/profiles/$id/gaps").body<GapAnalysis>()
            analysis.goal.id shouldBe "python-data"
            analysis.met shouldContainExactly listOf(RequiredSkill(skillId = 92, currentLevel = 3, targetLevel = 3))
            analysis.gaps.map { it.skillId } shouldContainExactly listOf(75, 173, 167, 315)
            client.get("/api/profiles").body<List<Profile>>().map { it.id } shouldContainExactly listOf(id)
        }
    }
}
