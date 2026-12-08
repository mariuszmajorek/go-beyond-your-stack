package beyond

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

/** Gap overrides, through LearningService: a person's manual additions to and removals from their gaps. */
class GapOverridesTest {
    private val graph = SkillGraph.load()
    private val goBackend = Goal(
        id = "go-backend", name = "Go for backend services", kind = GoalKind.NEW_STACK,
        requirements = listOf(
            Requirement(skillId = 52, targetLevel = 3), // Golang
            Requirement(skillId = 14, targetLevel = 3), // PostgreSQL
        ),
    )
    private val devops = Goal(
        id = "devops", name = "DevOps engineer", kind = GoalKind.ROLE,
        requirements = listOf(
            Requirement(skillId = 13, targetLevel = 3), // Docker
            Requirement(skillId = 14, targetLevel = 2), // PostgreSQL
        ),
    )
    private val service =
        LearningService(InMemoryProfileRepository(), graph, GoalCatalog(listOf(goBackend, devops), graph))

    @Test
    fun `any skill from the skill graph can be added as a gap with a target level`() {
        val profile = service.createProfile("Backend dev")
        service.chooseGoal(profile.id, "go-backend")

        service.addGap(profile.id, skillId = 13, targetLevel = 2) // Docker

        service.gapAnalysis(profile.id)!!.gaps shouldContainExactly listOf(
            RequiredSkill(skillId = 52, currentLevel = 0, targetLevel = 3),
            RequiredSkill(skillId = 14, currentLevel = 0, targetLevel = 3),
            RequiredSkill(skillId = 13, currentLevel = 0, targetLevel = 2),
        )
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 5])
    fun `an added gap needs a target level from 1 to 4`(targetLevel: Int) {
        val profile = service.createProfile("Backend dev")

        shouldThrow<ValidationException> { service.addGap(profile.id, skillId = 13, targetLevel = targetLevel) }
        service.getProfile(profile.id).gapOverrides shouldBe emptyList()
    }

    @Test
    fun `gap overrides only name skills from the skill graph`() {
        val profile = service.createProfile("Backend dev")

        shouldThrow<ValidationException> { service.addGap(profile.id, skillId = 999_999, targetLevel = 2) }
    }

    @Test
    fun `a removed gap no longer appears in the gap list`() {
        val profile = service.createProfile("Backend dev")
        service.chooseGoal(profile.id, "go-backend")

        service.removeGap(profile.id, skillId = 14)

        val analysis = service.gapAnalysis(profile.id)!!
        analysis.gaps shouldContainExactly listOf(RequiredSkill(skillId = 52, currentLevel = 0, targetLevel = 3))
        analysis.met shouldBe emptyList()
        analysis.removed shouldContainExactly listOf(RequiredSkill(skillId = 14, currentLevel = 0, targetLevel = 3))
    }

    @Test
    fun `undoing an override returns the skill to the goal's default`() {
        val profile = service.createProfile("Backend dev")
        service.chooseGoal(profile.id, "go-backend")
        service.removeGap(profile.id, skillId = 52)
        service.addGap(profile.id, skillId = 14, targetLevel = 1)
        service.addGap(profile.id, skillId = 13, targetLevel = 2)

        service.undoGapOverride(profile.id, skillId = 52)
        service.undoGapOverride(profile.id, skillId = 14)
        service.undoGapOverride(profile.id, skillId = 13)

        val analysis = service.gapAnalysis(profile.id)!!
        analysis.gaps shouldContainExactly listOf(
            RequiredSkill(skillId = 52, currentLevel = 0, targetLevel = 3),
            RequiredSkill(skillId = 14, currentLevel = 0, targetLevel = 3),
        )
        analysis.removed shouldBe emptyList()
        service.getProfile(profile.id).gapOverrides shouldBe emptyList()
    }

    @Test
    fun `adding a skill the goal already requires replaces its target level`() {
        val profile = service.createProfile("Backend dev")
        service.setSkill(profile.id, skillId = 14, level = 2, years = 2)
        service.chooseGoal(profile.id, "go-backend")

        service.addGap(profile.id, skillId = 14, targetLevel = 2)

        val analysis = service.gapAnalysis(profile.id)!!
        analysis.gaps shouldContainExactly listOf(RequiredSkill(skillId = 52, currentLevel = 0, targetLevel = 3))
        analysis.met shouldContainExactly listOf(RequiredSkill(skillId = 14, currentLevel = 2, targetLevel = 2))
    }

    @Test
    fun `overrides persist and still apply after changing goal`() {
        val profile = service.createProfile("Backend dev")
        service.chooseGoal(profile.id, "go-backend")
        service.addGap(profile.id, skillId = 88, targetLevel = 2) // Kubernetes, required by neither goal
        service.removeGap(profile.id, skillId = 13) // Docker, required only by the next goal

        service.chooseGoal(profile.id, "devops")

        val analysis = service.gapAnalysis(profile.id)!!
        analysis.gaps shouldContainExactly listOf(
            RequiredSkill(skillId = 14, currentLevel = 0, targetLevel = 2),
            RequiredSkill(skillId = 88, currentLevel = 0, targetLevel = 2),
        )
        analysis.removed shouldContainExactly listOf(RequiredSkill(skillId = 13, currentLevel = 0, targetLevel = 3))
    }

    @Test
    fun `overrides still apply when a level change recalculates the gaps`() {
        val profile = service.createProfile("Backend dev")
        service.chooseGoal(profile.id, "go-backend")
        service.addGap(profile.id, skillId = 13, targetLevel = 2)
        service.removeGap(profile.id, skillId = 14)

        service.setSkill(profile.id, skillId = 13, level = 2, years = 1)

        val analysis = service.gapAnalysis(profile.id)!!
        analysis.gaps shouldContainExactly listOf(RequiredSkill(skillId = 52, currentLevel = 0, targetLevel = 3))
        analysis.met shouldContainExactly listOf(RequiredSkill(skillId = 13, currentLevel = 2, targetLevel = 2))
        analysis.removed shouldContainExactly listOf(RequiredSkill(skillId = 14, currentLevel = 0, targetLevel = 3))
    }
}
