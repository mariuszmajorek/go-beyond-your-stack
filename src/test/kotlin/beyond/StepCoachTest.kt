package beyond

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class StepCoachTest {
    private val graph = SkillGraph(listOf(Skill(1, "Python"), Skill(2, "Pandas", parentId = 1)))
    private val goal = Goal("data-analysis", "Data analysis", GoalKind.PROJECT, listOf(Requirement(2, 3)))
    private val catalog = GoalCatalog(listOf(goal), graph)

    @Test
    fun `a step gets a study plan tailored to its skill parent and level change`() {
        val coaching = coach { prompt ->
            prompt.user shouldContain "Skill: Pandas"
            prompt.user shouldContain "Parent skill: Python"
            prompt.user shouldContain "Level change: 1 → 3"
            """
            {
                "review": "Review how Pandas handles missing data.",
                "practice": "Build a Pandas pipeline that cleans and joins two Python datasets.",
                "check": "Test the pipeline with missing data and explain your join choices."
            }
            """.trimIndent()
        }

        coaching.source shouldBe CoachingSource.LLM
        coaching.notice shouldBe null
        coaching.plan shouldBe StudyPlan(
            review = "Review how Pandas handles missing data.",
            practice = "Build a Pandas pipeline that cleans and joins two Python datasets.",
            check = "Test the pipeline with missing data and explain your join choices.",
        )
    }

    @Test
    fun `an API error gives a template for the skill and its parent with a notice`() {
        val coaching = coach { throw LlmCallException("Claude API returned 529") }

        coaching.source shouldBe CoachingSource.FALLBACK
        coaching.plan.review shouldContain "Pandas"
        coaching.plan.review shouldContain "Python"
        coaching.plan.practice shouldContain "Pandas"
        coaching.plan.check shouldContain "3"
        coaching.notice!! shouldContain "529"
    }

    @ParameterizedTest
    @ValueSource(strings = ["{}", "Here's a plan", """{"review":"Read a guide","practice":true,"check":"Redo the task"}"""])
    fun `a response with the wrong shape gives a template and a notice`(reply: String) {
        val coaching = coach { reply }

        coaching.source shouldBe CoachingSource.FALLBACK
        coaching.notice!! shouldContain "expected JSON shape"
    }

    @Test
    fun `blank and overly long instructions give a template and a notice`() {
        val coaching = coach {
            """{"review":"   ","practice":"${"x".repeat(481)}","check":"Redo the task"}"""
        }

        coaching.source shouldBe CoachingSource.FALLBACK
        coaching.notice!! shouldContain "review"
        coaching.notice shouldContain "practice"
    }

    @Test
    fun `a review above the writing target keeps the Claude study plan`() {
        val review = "Review Python iterators and Pandas grouping. " +
            "Compare how group keys, missing values, and index alignment affect aggregation. " +
            "Use a small dataset to predict the result of each operation, then compare your prediction with Pandas output. " +
            "Explain any differences using the documented defaults."
        val coaching = coach {
            """{"review":"$review","practice":"Group and aggregate a dataset.","check":"Compare the output with hand calculations."}"""
        }

        coaching.source shouldBe CoachingSource.LLM
        coaching.notice shouldBe null
        coaching.plan.review shouldBe review
    }

    @Test
    fun `a timed out call gives a template and a notice`() {
        val coaching = coach(timeout = 30.milliseconds) {
            delay(5_000)
            error("The timeout should end the call")
        }

        coaching.source shouldBe CoachingSource.FALLBACK
        coaching.notice!! shouldContain "did not answer within"
    }

    @Test
    fun `a skill outside the learning path cannot be coached`() {
        shouldThrow<NotFoundException> {
            coach(skillId = 1) { error("Claude should only be called for a step") }
        }
    }

    private fun coach(
        skillId: Int = 2,
        timeout: Duration = 5.seconds,
        reply: suspend (LlmPrompt) -> String,
    ): StepCoaching = runBlocking {
        val service = LearningService(InMemoryProfileRepository(), graph, catalog, GuardedLlm(LlmAdvisor(reply), timeout))
        val profile = service.createProfile("Dev")
        service.setSkill(profile.id, skillId = 2, level = 1, years = 1)
        service.chooseGoal(profile.id, goal.id)
        service.coachStep(profile.id, skillId)
    }
}
