package beyond

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Free-text goals through LearningService, with a scripted fake LLM standing in for Claude. */
class GoalInterpreterTest {
    private val graph = SkillGraph.load()
    private val catalog = GoalCatalog.load(graph)

    /** Answers every prompt with [reply], or runs [reply] to throw or stall. */
    private fun service(timeout: kotlin.time.Duration = 5.seconds, reply: suspend (LlmPrompt) -> String) =
        LearningService(InMemoryProfileRepository(), graph, catalog, GuardedLlm(LlmAdvisor { reply(it) }, timeout))

    private fun interpret(service: LearningService, text: String) = runBlocking { service.interpretGoal(text) }

    @Test
    fun `a free-text goal becomes a proposal of graph skills with target levels`() {
        val service = service {
            """{"name": "Go microservices", "requirements": [{"skillId": 52, "targetLevel": 3}, {"skillId": 13, "targetLevel": 2}]}"""
        }

        val interpretation = interpret(service, "I want to write microservices in Go")

        interpretation.source shouldBe InterpretationSource.LLM
        interpretation.notice shouldBe null
        interpretation.goal.name shouldBe "Go microservices"
        interpretation.goal.kind shouldBe GoalKind.FREE_TEXT
        interpretation.goal.requirements shouldContainExactly listOf(Requirement(52, 3), Requirement(13, 2))
    }

    @Test
    fun `skill ids absent from the skill graph are rejected and the nearest catalog goal is used`() {
        val service = service { """{"name": "Go", "requirements": [{"skillId": 52, "targetLevel": 3}, {"skillId": 999999, "targetLevel": 2}]}""" }

        val interpretation = interpret(service, "Go for backend services")

        interpretation.source shouldBe InterpretationSource.FALLBACK
        interpretation.goal.id shouldBe "go-backend"
        interpretation.notice!! shouldContain "999999"
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 5])
    fun `target levels outside 1 to 4 are rejected and trigger the fallback`(level: Int) {
        val service = service { """{"name": "Go", "requirements": [{"skillId": 52, "targetLevel": $level}]}""" }

        val interpretation = interpret(service, "Go for backend services")

        interpretation.source shouldBe InterpretationSource.FALLBACK
        interpretation.notice!! shouldContain "levels outside 1–4"
    }

    @Test
    fun `malformed JSON falls back with the reason`() {
        val service = service { "Sure! Here are the skills for Go: Golang, Docker." }

        val interpretation = interpret(service, "Go for backend services")

        interpretation.source shouldBe InterpretationSource.FALLBACK
        interpretation.goal.id shouldBe "go-backend"
        interpretation.notice!! shouldContain "not in the expected JSON shape"
    }

    @Test
    fun `an answer missing a field of the fixed shape falls back`() {
        val service = service { """{"name": "Go"}""" }

        interpret(service, "Go for backend services").source shouldBe InterpretationSource.FALLBACK
    }

    @Test
    fun `an API error falls back with the reason`() {
        val service = service { throw LlmCallException("Claude API returned 529 (overloaded)") }

        val interpretation = interpret(service, "Go for backend services")

        interpretation.source shouldBe InterpretationSource.FALLBACK
        interpretation.notice!! shouldContain "529"
    }

    @Test
    fun `a call slower than the timeout falls back`() {
        val service = service(timeout = 50.milliseconds) { delay(5_000); """{"name": "Go", "requirements": []}""" }

        val interpretation = interpret(service, "Go for backend services")

        interpretation.source shouldBe InterpretationSource.FALLBACK
        interpretation.notice!! shouldContain "did not answer within"
    }

    @Test
    fun `without an API key, or with FAKE_LLM_FAIL=1, every goal falls back`() {
        val service = LearningService(InMemoryProfileRepository(), graph, catalog,
            GuardedLlm(FailingLlmAdvisor("No ANTHROPIC_API_KEY is set"), 5.seconds))

        val interpretation = interpret(service, "I want to become a DevOps engineer on AWS")

        interpretation.source shouldBe InterpretationSource.FALLBACK
        interpretation.goal.id shouldBe "devops-engineer"
        interpretation.notice!! shouldContain "No ANTHROPIC_API_KEY is set"
    }

    @Test
    fun `blank goal text is rejected without calling the LLM`() {
        var calls = 0
        val service = service { calls++; "{}" }

        shouldThrow<ValidationException> { interpret(service, "   ") }
        calls shouldBe 0
    }

    @Test
    fun `applying a proposal makes it the profile's goal, and gaps follow from it`() {
        val service = service { "unused" }
        val profile = service.createProfile("Backend dev")
        service.setSkill(profile.id, skillId = 13, level = 2, years = 3)

        service.applyFreeTextGoal(profile.id, "Go microservices", listOf(Requirement(52, 3), Requirement(13, 2)))

        val analysis = service.gapAnalysis(profile.id)!!
        analysis.goal.name shouldBe "Go microservices"
        analysis.goal.kind shouldBe GoalKind.FREE_TEXT
        analysis.gaps shouldContainExactly listOf(RequiredSkill(skillId = 52, currentLevel = 0, targetLevel = 3))
        analysis.met shouldContainExactly listOf(RequiredSkill(skillId = 13, currentLevel = 2, targetLevel = 2))
    }

    @Test
    fun `a free-text goal and a catalog goal replace each other`() {
        val service = service { "unused" }
        val profile = service.createProfile("Backend dev")

        service.chooseGoal(profile.id, "go-backend")
        service.applyFreeTextGoal(profile.id, "Go microservices", listOf(Requirement(52, 3)))
        service.getProfile(profile.id).goalId shouldBe null
        service.gapAnalysis(profile.id)!!.goal.name shouldBe "Go microservices"

        service.chooseGoal(profile.id, "devops-engineer")
        service.getProfile(profile.id).freeTextGoal shouldBe null
        service.gapAnalysis(profile.id)!!.goal.id shouldBe "devops-engineer"
    }

    @Test
    fun `an applied goal is checked against the skill graph again`() {
        val service = service { "unused" }
        val profile = service.createProfile("Backend dev")

        shouldThrow<ValidationException> { service.applyFreeTextGoal(profile.id, "Ghost", listOf(Requirement(999_999, 2))) }
        shouldThrow<ValidationException> { service.applyFreeTextGoal(profile.id, "Odd", listOf(Requirement(52, 0))) }
        shouldThrow<ValidationException> { service.applyFreeTextGoal(profile.id, "Empty", emptyList()) }
        shouldThrow<ValidationException> { service.applyFreeTextGoal(profile.id, " ", listOf(Requirement(52, 2))) }
        service.gapAnalysis(profile.id) shouldBe null
    }
}
