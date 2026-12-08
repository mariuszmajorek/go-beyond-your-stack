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
