package beyond

import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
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

/** The one end-to-end check: JSON API → LearningService → Postgres (profiles, goal, gaps, gap overrides, learning path), with a "restart" in the middle. */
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
            client.get("/api/profiles/$id/path").status shouldBe HttpStatusCode.NotFound
            client.get("/api/goals").body<List<Goal>>().map { it.id } shouldContain "python-data"
            client.put("/api/profiles/$id/goal") {
                contentType(ContentType.Application.Json); setBody(mapOf("goalId" to "python-data"))
            }.status shouldBe HttpStatusCode.OK
            client.put("/api/profiles/$id/goal") {
                contentType(ContentType.Application.Json); setBody(mapOf("goalId" to "astronaut"))
            }.status shouldBe HttpStatusCode.BadRequest

            client.put("/api/profiles/$id/added-gaps/13") {
                contentType(ContentType.Application.Json); setBody(mapOf("targetLevel" to 2))
            }.status shouldBe HttpStatusCode.OK
            client.put("/api/profiles/$id/added-gaps/14") {
                contentType(ContentType.Application.Json); setBody(mapOf("targetLevel" to 3))
            }.status shouldBe HttpStatusCode.OK
            client.put("/api/profiles/$id/removed-gaps/75").status shouldBe HttpStatusCode.OK
            client.delete("/api/profiles/$id/gap-overrides/14").status shouldBe HttpStatusCode.OK
            client.put("/api/profiles/$id/added-gaps/13") {
                contentType(ContentType.Application.Json); setBody(mapOf("targetLevel" to 9))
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
            profile.goalId shouldBe "python-data"
            profile.gapOverrides shouldContainExactly listOf(GapOverride.Added(13, 2), GapOverride.Removed(75))

            val analysis = client.get("/api/profiles/$id/gaps").body<GapAnalysis>()
            analysis.goal.id shouldBe "python-data"
            analysis.met shouldContainExactly listOf(RequiredSkill(skillId = 92, currentLevel = 3, targetLevel = 3))
            analysis.gaps.map { it.skillId } shouldContainExactly listOf(173, 167, 315, 13)
            analysis.removed.map { it.skillId } shouldContainExactly listOf(75)

            // The path was stored when the goal was chosen, before the overrides; rebuilding it on an override is #7.
            val path = client.get("/api/profiles/$id/path").body<LearningPath>()
            // Data Analytics (gap 2) and Python (gap 3) are free; NumPy (gap 2) and Pandas (gap 3) wait for Python.
            path.steps.map { it.skillId } shouldContainExactly listOf(315, 75, 167, 173)
            path.nextStep shouldBe Step(skillId = 315, fromLevel = 0, targetLevel = 2)

            client.put("/api/profiles/$id/goal") {
                contentType(ContentType.Application.Json); setBody(mapOf("goalId" to "devops-engineer"))
            }.status shouldBe HttpStatusCode.OK
            val afterGoalChange = client.get("/api/profiles/$id/gaps").body<GapAnalysis>()
            (afterGoalChange.gaps + afterGoalChange.met).single { it.skillId == 13 }.targetLevel shouldBe 2
            client.get("/api/profiles").body<List<Profile>>().map { it.id } shouldContainExactly listOf(id)
        }
    }
}
