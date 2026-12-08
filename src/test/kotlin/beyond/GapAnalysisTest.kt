package beyond

import io.kotest.matchers.collections.shouldContainExactly
import org.junit.jupiter.api.Test

/** The gap rule, through LearningService: a required skill below its target level is a gap. */
class GapAnalysisTest {
    private val graph = SkillGraph.load()
    private val goal = Goal(
        id = "go-backend", name = "Go for backend services", kind = GoalKind.NEW_STACK,
        requirements = listOf(
            Requirement(skillId = 52, targetLevel = 3), // Golang
            Requirement(skillId = 14, targetLevel = 3), // PostgreSQL
            Requirement(skillId = 13, targetLevel = 3), // Docker
        ),
    )
    private val service = LearningService(InMemoryProfileRepository(), graph, GoalCatalog(listOf(goal), graph))

    @Test
    fun `a required skill below its target level is a gap`() {
        val profile = service.createProfile("Backend dev")
        service.setSkill(profile.id, skillId = 13, level = 2, years = 3)
        service.chooseGoal(profile.id, "go-backend")

        service.gapAnalysis(profile.id)!!.gaps shouldContainExactly listOf(
            RequiredSkill(skillId = 52, currentLevel = 0, targetLevel = 3),
            RequiredSkill(skillId = 14, currentLevel = 0, targetLevel = 3),
            RequiredSkill(skillId = 13, currentLevel = 2, targetLevel = 3),
        )
    }

    @Test
    fun `a required skill at or above its target level is met, not a gap`() {
        val profile = service.createProfile("Backend dev")
        service.setSkill(profile.id, skillId = 14, level = 3, years = 4)
        service.setSkill(profile.id, skillId = 13, level = 4, years = 6)
        service.chooseGoal(profile.id, "go-backend")

        val analysis = service.gapAnalysis(profile.id)!!

        analysis.gaps shouldContainExactly listOf(RequiredSkill(skillId = 52, currentLevel = 0, targetLevel = 3))
        analysis.met shouldContainExactly listOf(
            RequiredSkill(skillId = 14, currentLevel = 3, targetLevel = 3),
            RequiredSkill(skillId = 13, currentLevel = 4, targetLevel = 3),
        )
    }

    @Test
    fun `skills on the profile that the goal doesn't require play no part`() {
        val profile = service.createProfile("Backend dev")
        service.setSkill(profile.id, skillId = 56, level = 4, years = 7) // Java
        service.chooseGoal(profile.id, "go-backend")

        val analysis = service.gapAnalysis(profile.id)!!

        (analysis.gaps + analysis.met).map { it.skillId } shouldContainExactly listOf(52, 14, 13)
    }
}
