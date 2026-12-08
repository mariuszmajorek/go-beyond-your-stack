package beyond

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

/** The one end-to-end check: JSON API → LearningService → Postgres, with a "restart" in the middle. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApiSmokeTest {
    private val postgres = PostgreSQLContainer("postgres:17").apply { start() }
    private val config = DbConfig(postgres.jdbcUrl, postgres.username, postgres.password)

    @AfterAll
    fun stop() = postgres.stop()

    private fun ApplicationTestBuilder.app(): HttpClient {
        val service = LearningService(PostgresProfileRepository(Db.connect(config)), SkillGraph.load())
        application { module(service) }
        return createClient { install(ContentNegotiation) { json() } }
    }

    @Test
    fun `profile operations go through the JSON API and survive a restart`() {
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
            client.get("/api/profiles").body<List<Profile>>().map { it.id } shouldContainExactly listOf(id)
        }
    }
}
