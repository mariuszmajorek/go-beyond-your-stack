package beyond

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

class EvidenceAssessorTest {
    private val graph = SkillGraph(listOf(Skill(4, "Docker")))
    private val goal = Goal("containers", "Containers", GoalKind.PROJECT, listOf(Requirement(4, 2)))

    private fun service(timeout: Duration = DEFAULT_LLM_TIMEOUT, advisor: LlmAdvisor) =
        LearningService(InMemoryProfileRepository(), graph, GoalCatalog(listOf(goal), graph), GuardedLlm(advisor, timeout))

    private fun LearningService.startPath(): Long =
        createProfile("Dev").also { chooseGoal(it.id, goal.id) }.id

    @Test
    fun `one capstone project produces independently reviewable skill levels`() = runBlocking<Unit> {
        val graph = SkillGraph.load()
        val service = LearningService(InMemoryProfileRepository(), graph, GoalCatalog.load(graph), GuardedLlm(
            LlmAdvisor {
                """[
                    {"skillId":52,"assessment":{"level":3,"reason":"Tested a Go worker."}},
                    {"skillId":377,"assessment":{"level":2,"reason":"Documented the REST API."}},
                    {"skillId":92,"assessment":{"level":2,"reason":"Wrote SQL queries."}},
                    {"skillId":14,"assessment":{"level":2,"reason":"Applied PostgreSQL migrations."}},
                    {"skillId":13,"assessment":{"level":2,"reason":"Built Docker images."}},
                    {"skillId":71,"assessment":{"level":2,"reason":"Deployed a separate worker."}}
                ]"""
            }, DEFAULT_LLM_TIMEOUT,
        ))
        val id = service.createProfile("Dev").id
        service.chooseGoal(id, "go-backend")
        val project = "I built and tested a Go job service with a separate worker."

        val assessments = service.submitCapstoneEvidence(id, project)

        assessments.map { it.skillId } shouldBe listOf(52, 377, 92, 14, 13, 71)
        assessments.map { it.text }.distinct() shouldBe listOf(project)
        val go = assessments.first { it.skillId == 52 }
        val rest = assessments.first { it.skillId == 377 }
        go.reason shouldBe "Tested a Go worker."
        rest.reason shouldBe "Documented the REST API."
        service.getProfile(id).levelOf(52) shouldBe 0

        service.confirmEvidence(id, go.skillId, go.id, accepted = true)
        service.confirmEvidence(id, rest.skillId, rest.id, accepted = false)

        service.getProfile(id).levelOf(52) shouldBe 3
        service.getProfile(id).levelOf(377) shouldBe 0
        service.learningPath(id)?.progress?.done shouldBe 1
        service.getProfile(id).evidence.count { it.awaitingReview } shouldBe 4
    }

    @Test
    fun `a capstone link without a description offers manual review for every rubric skill`() = runBlocking<Unit> {
        val graph = SkillGraph.load()
        val service = LearningService(InMemoryProfileRepository(), graph, GoalCatalog.load(graph), GuardedLlm(
            LlmAdvisor { error("Claude cannot inspect the link") }, DEFAULT_LLM_TIMEOUT,
        ))
        val id = service.createProfile("Dev").id
        service.chooseGoal(id, "go-backend")
        val project = "https://example.test/jobs"

        val assessments = service.submitCapstoneEvidence(id, project)

        assessments.size shouldBe 6
        assessments.all { it.text == project && it.awaitingReview && it.proposedLevel == null } shouldBe true
        assessments.first().notice.orEmpty() shouldContain "Add a project description"
        val go = assessments.first { it.skillId == 52 }
        service.confirmEvidence(id, go.skillId, go.id, selfReportedLevel = 3)
        service.getProfile(id).levelOf(52) shouldBe 3
    }

    @Test
    fun `evidence produces a stored proposal without changing the level`() = runBlocking<Unit> {
        val service = service { """{"level":2,"reason":"Built and tested a multi-stage image."}""" }
        val id = service.startPath()

        val evidence = service.submitEvidence(id, 4, "I built and tested a multi-stage image.")

        evidence.text shouldBe "I built and tested a multi-stage image."
        evidence.proposedLevel shouldBe 2
        evidence.reason shouldBe "Built and tested a multi-stage image."
        evidence.accepted shouldBe null
        service.getProfile(id).evidence shouldBe listOf(evidence)
        service.getProfile(id).levelOf(4) shouldBe 0
    }

    @Test
    fun `accepting a proposal above target preserves years and marks the step done`() = runBlocking<Unit> {
        val service = service { """{"level":3,"reason":"Troubleshot a complex multi-stage build."}""" }
        val id = service.startPath()
        service.setSkill(id, 4, level = 1, years = 3)
        val evidence = service.submitEvidence(id, 4, "I debugged a multi-stage build.")

        service.confirmEvidence(id, 4, evidence.id, accepted = true)

        val profile = service.getProfile(id)
        profile.skills shouldBe listOf(ProfileSkill(4, 3, 3))
        profile.evidence.single().accepted shouldBe true
        service.learningPath(id)?.goalReached shouldBe true
    }

    @Test
    fun `rejecting a proposal stores the decision and leaves the step open`() = runBlocking<Unit> {
        val service = service { """{"level":2,"reason":"Built a multi-stage image."}""" }
        val id = service.startPath()
        val evidence = service.submitEvidence(id, 4, "I built a multi-stage image.")

        service.confirmEvidence(id, 4, evidence.id, accepted = false)

        service.getProfile(id).evidence.single().accepted shouldBe false
        service.getProfile(id).levelOf(4) shouldBe 0
        service.learningPath(id)?.nextStep?.skillId shouldBe 4
        shouldThrow<ValidationException> { service.confirmEvidence(id, 4, evidence.id, accepted = true) }
    }

    @Test
    fun `when Claude fails the developer can self-report a level and the evidence is kept`() = runBlocking<Unit> {
        val service = service(advisor = FailingLlmAdvisor("Claude unavailable"))
        val id = service.startPath()
        val evidence = service.submitEvidence(id, 4, "I built a multi-stage image.")
        evidence.notice shouldNotBe null
        evidence.proposedLevel shouldBe null
        service.getProfile(id).levelOf(4) shouldBe 0
        shouldThrow<ValidationException> { service.confirmEvidence(id, 4, evidence.id, accepted = true) }

        service.confirmEvidence(id, 4, evidence.id, selfReportedLevel = 2)

        val profile = service.getProfile(id)
        profile.evidence.single() shouldBe evidence.copy(selfReportedLevel = 2)
        profile.levelOf(4) shouldBe 2
        service.learningPath(id)?.goalReached shouldBe true
    }

    @Test
    fun `invalid levels blank reasons and malformed answers offer the self-report fallback`() = runBlocking<Unit> {
        val invalidAnswers = listOf(
            """{"level":5,"reason":"Expert"}""",
            """{"level":2,"reason":" "}""",
            """{"level":"2","reason":"Built an image."}""",
            """{"level":02,"reason":"Built an image."}""",
            """{"level":2,"reason":123}""",
            "No JSON",
        )
        for (answer in invalidAnswers) {
            val service = service { answer }
            val id = service.startPath()
            val evidence = service.submitEvidence(id, 4, "I built a multi-stage image.")
            evidence.notice shouldNotBe null
            evidence.proposedLevel shouldBe null
            service.getProfile(id).evidence shouldBe listOf(evidence)
        }
    }

    @Test
    fun `a Claude API error explains the self-report fallback`() = runBlocking<Unit> {
        val service = service { throw LlmCallException("Claude API returned 503") }

        val evidence = service.submitEvidence(service.startPath(), 4, "I built a multi-stage image.")

        evidence.notice.orEmpty() shouldContain "Claude API returned 503"
        evidence.proposedLevel shouldBe null
    }

    @Test
    fun `a Claude timeout explains the self-report fallback`() = runBlocking<Unit> {
        val service = service(timeout = 25.milliseconds) { awaitCancellation() }

        val evidence = service.submitEvidence(service.startPath(), 4, "I built a multi-stage image.")

        evidence.notice.orEmpty() shouldContain "Claude did not answer within"
        evidence.proposedLevel shouldBe null
    }
}
