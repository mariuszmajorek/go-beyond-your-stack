package beyond

import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.delete
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.parameters
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.testcontainers.postgresql.PostgreSQLContainer

/** End-to-end checks for the JSON API, HTML forms, and persistence across a restart. */
class ApiSmokeTest {
    private val postgres = PostgreSQLContainer("postgres:17").apply { start() }
    private val config = DbConfig(postgres.jdbcUrl, postgres.username, postgres.password)

    @AfterEach
    fun stop() = postgres.stop()

    /** What the scripted Claude answers to a re-rank; every other call goes to the test's advisor. */
    private var reRankAnswer = ""

    private fun ApplicationTestBuilder.app(advisor: LlmAdvisor = FailingLlmAdvisor("Claude is not configured")): HttpClient {
        val llm = GuardedLlm(
            LlmAdvisor { prompt -> if ("Open steps" in prompt.user) reRankAnswer else advisor.ask(prompt) },
            DEFAULT_LLM_TIMEOUT,
        )
        val service = SkillGraph.load().let { graph ->
            LearningService(PostgresProfileRepository(Db.connect(config)), graph, GoalCatalog.load(graph), llm)
        }
        application { module(service) }
        return createClient { install(ContentNegotiation) { json() } }
    }

    @Test
    fun `capstone fallback keeps the project available after a restart`() {
        var id = 0L
        val project = "I built a job queue API and tested the worker."
        testApplication {
            val client = app()
            id = client.post("/api/profiles") {
                contentType(ContentType.Application.Json)
                setBody(CreateProfileRequest("Capstone dev"))
            }.body<Profile>().id
            client.put("/api/profiles/$id/skills/52") {
                contentType(ContentType.Application.Json)
                setBody(SkillRequest(level = 3, years = 2))
            }.status shouldBe HttpStatusCode.OK
            client.put("/api/profiles/$id/goal") {
                contentType(ContentType.Application.Json)
                setBody(GoalRequest("go-backend"))
            }.status shouldBe HttpStatusCode.OK
            val pathUrl = "/profiles/$id/path"
            val path = client.get(pathUrl).bodyAsText()
            path shouldContain "Build a job queue API and worker"
            path shouldContain "Show Go handlers and a worker with cancellation"
            val review = client.submitForm("$pathUrl/capstone/evidence", parameters { append("text", project) })
            review.status shouldBe HttpStatusCode.Found
            review.headers[HttpHeaders.Location].orEmpty() shouldContain "$pathUrl#capstone-"
        }

        testApplication {
            val client = app()
            val pathUrl = "/profiles/$id/path"
            val review = client.get(pathUrl).bodyAsText()
            review shouldContain project
            review shouldContain "Claude could not assess the evidence"
            val profile = client.get("/api/profiles/$id").body<Profile>()
            profile.evidence.count { it.awaitingReview && it.proposedLevel == null } shouldBe 6
            val go = profile.evidence.single { it.skillId == 52 }
            val action = "$pathUrl/steps/52/evidence/${go.id}/confirm"
            review shouldContain action
            val recorded = client.submitForm(action, parameters { append("selfReportedLevel", "2") })
            recorded.status shouldBe HttpStatusCode.Found
            client.get(pathUrl).bodyAsText() shouldContain "Recorded 2 – Intermediate"
            client.get("/api/profiles/$id").body<Profile>().skills shouldBe listOf(ProfileSkill(52, 2, 2))
            val path = client.get("/api/profiles/$id/path").body<LearningPath>()
            path.openSteps.single { it.skillId == 52 }.targetLevel shouldBe 3
        }
    }

    @Test
    fun `profile and goal operations go through the JSON API and survive a restart`() {
        var id = 0L
        var ownWordsId = 0L
        lateinit var fallback: Evidence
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
            val removed = client.put("/api/profiles/$id/removed-gaps/75").body<JsonObject>()
            removed - "diff" shouldBe client.get("/api/profiles/$id").body<JsonObject>()
            val diff = Json.decodeFromJsonElement(PathDiff.serializer(), removed.getValue("diff"))
            diff.dropped shouldContainExactly listOf(Step(75, 0, 3, StepState.DROPPED))
            diff.nextStep shouldBe Step(315, 0, 2)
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

            // No API key in tests: the interpretation falls back to the nearest catalog goal, with the reason.
            val interpretation = client.post("/api/goals/interpret") {
                contentType(ContentType.Application.Json); setBody(mapOf("text" to "Python data stack"))
            }.body<GoalInterpretation>()
            interpretation.source shouldBe InterpretationSource.FALLBACK
            interpretation.goal.id shouldBe "python-data"
            interpretation.notice shouldNotBe null

            // A free-text goal, on a second profile so the overrides above play no part.
            ownWordsId = client.post("/api/profiles") {
                contentType(ContentType.Application.Json); setBody(mapOf("name" to "Own words dev"))
            }.body<Profile>().id
            client.put("/api/profiles/$ownWordsId/skills/92") {
                contentType(ContentType.Application.Json); setBody(mapOf("level" to 2, "years" to 2))
            }.status shouldBe HttpStatusCode.OK
            client.put("/api/profiles/$ownWordsId/goal") {
                contentType(ContentType.Application.Json); setBody(mapOf("goalId" to "go-backend"))
            }.status shouldBe HttpStatusCode.OK
            client.put("/api/profiles/$ownWordsId/free-text-goal") {
                contentType(ContentType.Application.Json)
                setBody(FreeTextGoalRequest("Go microservices", listOf(Requirement(52, 3), Requirement(92, 2))))
            }.status shouldBe HttpStatusCode.OK
            client.put("/api/profiles/$ownWordsId/free-text-goal") {
                contentType(ContentType.Application.Json)
                setBody(FreeTextGoalRequest("Ghost", listOf(Requirement(999_999, 3))))
            }.status shouldBe HttpStatusCode.BadRequest

            val evidence = client.post("/api/profiles/$ownWordsId/path/steps/52/evidence") {
                contentType(ContentType.Application.Json)
                setBody(EvidenceRequest("I built a small Go service."))
            }
            evidence.status shouldBe HttpStatusCode.Created
            fallback = evidence.body<Evidence>()
            fallback.proposedLevel shouldBe null
            fallback.notice shouldNotBe null

            // The theme form sets a cookie, and the cookie changes the rendered theme.
            val browser = createClient { followRedirects = false; install(HttpCookies) }
            browser.get("/profiles/$id").bodyAsText() shouldContain "<html lang=\"en\">"
            browser.submitForm("/theme", parameters { append("theme", "dark"); append("back", "/profiles/$id") })
                .headers[HttpHeaders.Location] shouldBe "/profiles/$id"
            browser.get("/profiles/$id").bodyAsText() shouldContain "<html data-theme=\"dark\""
            browser.submitForm("/theme", parameters { append("theme", "system"); append("back", "/") })
            browser.get("/profiles/$id").bodyAsText() shouldContain "<html lang=\"en\">"
        }

        testApplication {
            val client = app { """{"level":3,"reason":"Diagnosed production failures and added tracing."}""" }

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

            // Overrides update the stored path and keep dropped steps in history across a restart.
            val path = client.get("/api/profiles/$id/path").body<LearningPath>()
            path.steps.filter { it.state != StepState.DROPPED }.map { it.skillId } shouldContainExactly listOf(315, 13, 167, 173)
            path.steps.filter { it.state == StepState.DROPPED }.map { it.skillId }.toSet() shouldBe setOf(75, 14)
            path.nextStep shouldBe Step(skillId = 315, fromLevel = 0, targetLevel = 2)
            path.progress shouldBe Progress(done = 0, total = 4)

            val coachPath = "/profiles/$id/path/steps/315/coach"
            val coaching = client.get("/api$coachPath").body<StepCoaching>()
            coaching.step shouldBe path.nextStep
            coaching.source shouldBe CoachingSource.FALLBACK
            coaching.plan.practice shouldContain "Data Analytics"
            coaching.notice!! shouldContain "The template study plan"
            client.get("/api/profiles/$id/path/steps/14/coach").status shouldBe HttpStatusCode.NotFound
            client.get("/profiles/$id/path").bodyAsText() shouldContain coachPath
            val planPage = client.get(coachPath).bodyAsText()
            planPage shouldContain "The template study plan"
            planPage shouldContain coaching.plan.practice

            // Raising Data Analytics to its target marks its step done; the next step moves on.
            val recorded = client.put("/api/profiles/$id/path/steps/315/level") {
                contentType(ContentType.Application.Json); setBody(mapOf("level" to 2))
            }.body<LearningPath>()
            recorded.nextStep?.skillId shouldBe 13
            val progressed = client.get("/api/profiles/$id/path").body<LearningPath>()
            progressed.steps.first() shouldBe Step(skillId = 315, fromLevel = 0, targetLevel = 2, state = StepState.DONE)
            progressed.progress shouldBe Progress(done = 1, total = 4)
            progressed.goalReached shouldBe false

            // Re-rank: an order missing an open step is rejected and the order kept; a valid order moves only the
            // open steps and is stored.
            fun LearningPath.activeIds() = steps.filter { it.state != StepState.DROPPED }.map { it.skillId }
            reRankAnswer = """{"order": [13, 167]}"""
            val keptOrder = client.post("/api/profiles/$id/path/re-rank").body<PathReRanking>()
            keptOrder.source shouldBe ReRankSource.FALLBACK
            keptOrder.notice shouldNotBe null
            keptOrder.path.activeIds() shouldContainExactly listOf(315, 13, 167, 173)
            reRankAnswer = """{"order": [173, 167, 13]}"""
            client.post("/api/profiles/$id/path/re-rank").body<PathReRanking>().source shouldBe ReRankSource.LLM
            client.get("/api/profiles/$id/path").body<LearningPath>().activeIds() shouldContainExactly listOf(315, 173, 167, 13)

            client.put("/api/profiles/$id/path/steps/14/level") {
                contentType(ContentType.Application.Json); setBody(mapOf("level" to 2))
            }.status shouldBe HttpStatusCode.BadRequest

            client.put("/api/profiles/$id/goal") {
                contentType(ContentType.Application.Json); setBody(mapOf("goalId" to "devops-engineer"))
            }.status shouldBe HttpStatusCode.OK
            val afterGoalChange = client.get("/api/profiles/$id/gaps").body<GapAnalysis>()
            (afterGoalChange.gaps + afterGoalChange.met).single { it.skillId == 13 }.targetLevel shouldBe 2
            client.get("/api/profiles").body<List<Profile>>().map { it.id } shouldContainExactly listOf(id, ownWordsId)

            // The free-text goal survived the restart, replacing the catalog goal, with its gaps and path.
            val ownWords = client.get("/api/profiles/$ownWordsId").body<Profile>()
            ownWords.goalId shouldBe null
            ownWords.freeTextGoal shouldBe freeTextGoal("Go microservices", listOf(Requirement(52, 3), Requirement(92, 2)))
            client.get("/api/profiles/$ownWordsId/gaps").body<GapAnalysis>().gaps.map { it.skillId } shouldContainExactly listOf(52)
            client.get("/api/profiles/$ownWordsId/path").body<LearningPath>().nextStep shouldBe Step(skillId = 52, fromLevel = 0, targetLevel = 3)

            ownWords.evidence shouldBe listOf(fallback)
            val evidencePath = "/api/profiles/$ownWordsId/path/steps/52/evidence"
            val pathPage = "/profiles/$ownWordsId/path"
            val fallbackPage = client.get(pathPage).bodyAsText()
            fallbackPage shouldContain "Submit evidence"
            fallbackPage shouldContain "Claude could not assess the evidence"
            fallbackPage shouldContain "Record your level"
            val selfReported = client.post("$evidencePath/${fallback.id}/confirm") {
                contentType(ContentType.Application.Json)
                setBody(ConfirmEvidenceRequest(selfReportedLevel = 1))
            }.body<Evidence>()
            selfReported.selfReportedLevel shouldBe 1

            val proposal = client.post(evidencePath) {
                contentType(ContentType.Application.Json)
                setBody(EvidenceRequest("I traced failures in a production Go service."))
            }.body<Evidence>()
            val anotherProposal = client.post(evidencePath) {
                contentType(ContentType.Application.Json)
                setBody(EvidenceRequest("I added OpenTelemetry spans to the service."))
            }.body<Evidence>()
            val reviewPage = client.get(pathPage).bodyAsText()
            reviewPage shouldContain "Claude proposes 3"
            reviewPage shouldContain "Diagnosed production failures and added tracing."
            val accepted = client.post("$evidencePath/${proposal.id}/confirm") {
                contentType(ContentType.Application.Json)
                setBody(ConfirmEvidenceRequest(accepted = true))
            }.body<Evidence>()
            accepted.accepted shouldBe true
            client.get(pathPage).bodyAsText() shouldContain "${anotherProposal.id}/confirm"
            val rejected = client.post("$evidencePath/${anotherProposal.id}/confirm") {
                contentType(ContentType.Application.Json)
                setBody(ConfirmEvidenceRequest(accepted = false))
            }.body<Evidence>()
            rejected.accepted shouldBe false
            client.get("/api/profiles/$ownWordsId").body<Profile>().evidence shouldBe listOf(selfReported, accepted, rejected)
            client.get("/api/profiles/$ownWordsId/path").body<LearningPath>().goalReached shouldBe true
        }
    }
}
