package beyond

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.time.Duration.Companion.seconds

/** Re-ranking the learning path through LearningService, with a scripted fake LLM standing in for Claude. */
class PathReRankerTest {
    private val graph = SkillGraph(
        listOf(Skill(4, "Docker"), Skill(5, "Kubernetes", parentId = 4), Skill(6, "Ansible"), Skill(7, "Terraform")),
    )
    private val goal = Goal(
        id = "goal",
        name = "Platform engineer",
        kind = GoalKind.ROLE,
        requirements = listOf(
            Requirement(skillId = 4, targetLevel = 3), // Docker, gap 3
            Requirement(skillId = 5, targetLevel = 2), // Kubernetes, gap 2, under Docker
            Requirement(skillId = 6, targetLevel = 2), // Ansible, gap 2
            Requirement(skillId = 7, targetLevel = 1), // Terraform, gap 1
        ),
    )

    /** The default order (D6): Terraform, Ansible, Docker, then Kubernetes after its parent. */
    private val defaultOrder = listOf(7, 6, 4, 5)

    private val prompts = mutableListOf<LlmPrompt>()
    private var reply: suspend (LlmPrompt) -> String = { error("no reply scripted") }
    private val service = LearningService(
        InMemoryProfileRepository(), graph, GoalCatalog(listOf(goal), graph),
        GuardedLlm(LlmAdvisor { prompts += it; reply(it) }, 5.seconds),
    )
    private val profile = service.createProfile("Dev").also { service.chooseGoal(it.id, "goal") }

    private fun reRank(answer: String): PathReRanking {
        reply = { answer }
        return runBlocking { service.reRankPath(profile.id) }
    }

    private fun storedOrder() = service.learningPath(profile.id)!!.steps.map { it.skillId }

    @Test
    fun `a valid order from Claude re-ranks the learning path and is stored`() {
        val reRanking = reRank("""{"order": [4, 5, 6, 7]}""")

        reRanking.source shouldBe ReRankSource.LLM
        reRanking.notice shouldBe null
        reRanking.path.steps.map { it.skillId } shouldContainExactly listOf(4, 5, 6, 7)
        reRanking.path.nextStep?.skillId shouldBe 4
        storedOrder() shouldContainExactly listOf(4, 5, 6, 7)
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        textBlock = """
        a step is lost         | [4, 5, 6]          | steps missing: 7
        a step is added        | [4, 5, 6, 7, 99]   | steps not open on the path: 99
        a step is repeated     | [4, 5, 6, 7, 6]    | steps listed more than once: 6
        a child before parent  | [5, 4, 6, 7]       | Kubernetes (5) before its parent Docker (4)""",
    )
    fun `an invalid order is rejected with a notice and the default order is kept`(case: String, order: String, problem: String) {
        val reRanking = reRank("""{"order": $order}""")

        reRanking.source shouldBe ReRankSource.FALLBACK
        reRanking.notice shouldContain problem
        reRanking.notice!! shouldContain "keeps its order"
        reRanking.path.steps.map { it.skillId } shouldContainExactly defaultOrder
        storedOrder() shouldContainExactly defaultOrder
    }

    @Test
    fun `when the call to Claude fails, the default order is kept with a notice saying why`() {
        reply = { throw LlmCallException("Claude API returned 529") }

        val reRanking = runBlocking { service.reRankPath(profile.id) }

        reRanking.source shouldBe ReRankSource.FALLBACK
        reRanking.notice shouldBe "Claude API returned 529. The path keeps its order."
        reRanking.path.steps.map { it.skillId } shouldContainExactly defaultOrder
        storedOrder() shouldContainExactly defaultOrder
    }

    @Test
    fun `an answer that is not the expected JSON keeps the default order`() {
        val reRanking = reRank("Start with Docker, then Kubernetes.")

        reRanking.source shouldBe ReRankSource.FALLBACK
        reRanking.notice!! shouldContain "not in the expected JSON shape"
        storedOrder() shouldContainExactly defaultOrder
    }

    @Test
    fun `only open steps are re-ranked, after the done steps`() {
        service.recordLevel(profile.id, skillId = 6, level = 2) // Ansible, second, is done

        val reRanking = reRank("""{"order": [4, 5, 7]}""")

        reRanking.source shouldBe ReRankSource.LLM
        reRanking.path.steps.map { it.skillId } shouldContainExactly listOf(6, 4, 5, 7)
        reRanking.path.steps.first().state shouldBe StepState.DONE
        storedOrder() shouldContainExactly listOf(6, 4, 5, 7)
    }

    @Test
    fun `an open child never lands before its done parent`() {
        service.recordLevel(profile.id, skillId = 4, level = 3) // Docker, third, is done; Kubernetes is its child

        val reRanking = reRank("""{"order": [5, 6, 7]}""")

        reRanking.source shouldBe ReRankSource.LLM
        reRanking.path.steps.map { it.skillId } shouldContainExactly listOf(4, 5, 6, 7)
    }

    @Test
    fun `a done step is neither offered to Claude nor accepted back`() {
        service.recordLevel(profile.id, skillId = 6, level = 2)

        val reRanking = reRank("""{"order": [4, 5, 6, 7]}""")

        reRanking.source shouldBe ReRankSource.FALLBACK
        reRanking.notice!! shouldContain "steps not open on the path: 6"
    }

    @Test
    fun `Claude is told the person's background and the goal`() {
        service.setTotalYears(profile.id, 8)
        service.setSkill(profile.id, skillId = 6, level = 1, years = 2)

        reRank("""{"order": [4, 5, 6, 7]}""")

        prompts.single().user shouldContain "Platform engineer"
        prompts.single().user shouldContain "Total years of experience: 8"
        prompts.single().user shouldContain "Ansible: level 1, 2 years"
        prompts.single().user shouldContain "5: Kubernetes, level 0 → 2 (must come after 4)"
    }

    @Test
    fun `a path with fewer than two open steps can't be re-ranked`() {
        listOf(4 to 3, 5 to 2, 6 to 2).forEach { (skillId, level) -> service.recordLevel(profile.id, skillId, level) }

        shouldThrow<ValidationException> { runBlocking { service.reRankPath(profile.id) } }
        prompts shouldBe emptyList()
    }

    @Test
    fun `a profile without a goal can't be re-ranked`() {
        val noGoal = service.createProfile("No goal")

        shouldThrow<ValidationException> { runBlocking { service.reRankPath(noGoal.id) } }
    }

    @Test
    fun `a path that changed while Claude was answering keeps its order and the change`() {
        reply = {
            service.recordLevel(profile.id, skillId = 7, level = 1) // Terraform done meanwhile
            """{"order": [4, 5, 6, 7]}"""
        }

        val reRanking = runBlocking { service.reRankPath(profile.id) }

        reRanking.source shouldBe ReRankSource.FALLBACK
        reRanking.notice!! shouldContain "changed"
        reRanking.path.steps.first() shouldBe Step(7, fromLevel = 0, targetLevel = 1, state = StepState.DONE)
        storedOrder() shouldContainExactly defaultOrder
        service.getProfile(profile.id).levelOf(7) shouldBe 1
    }
}
