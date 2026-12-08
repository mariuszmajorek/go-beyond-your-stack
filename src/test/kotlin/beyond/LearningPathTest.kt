package beyond

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** Path order (D6), through LearningService: parent before child, then smaller level gap, then skill name. */
class LearningPathTest {
    // A small skill graph of its own, so each ordering rule can be shown on its own.
    private val graph = SkillGraph(
        listOf(
            Skill(1, "Databases"),
            Skill(2, "SQL", parentId = 1),
            Skill(3, "PostgreSQL", parentId = 2),
            Skill(4, "Docker"),
            Skill(5, "Kubernetes"),
            Skill(6, "Ansible"),
        ),
    )

    private fun serviceWithGoal(vararg requirements: Requirement): LearningService {
        val goal = Goal(id = "goal", name = "The goal", kind = GoalKind.ROLE, requirements = requirements.toList())
        return LearningService(InMemoryProfileRepository(), graph, GoalCatalog(listOf(goal), graph))
    }

    @Test
    fun `each gap becomes one step from the current level to the target level, and the first step is next`() {
        val service = serviceWithGoal(Requirement(skillId = 4, targetLevel = 3))
        val profile = service.createProfile("Backend dev")
        service.setSkill(profile.id, skillId = 4, level = 1, years = 1)
        service.chooseGoal(profile.id, "goal")

        val path = service.learningPath(profile.id)!!

        path.steps shouldContainExactly listOf(Step(skillId = 4, fromLevel = 1, targetLevel = 3))
        path.nextStep shouldBe Step(skillId = 4, fromLevel = 1, targetLevel = 3)
    }

    private fun LearningService.pathFor(vararg skills: ProfileSkill): List<Step> {
        val profile = createProfile("Dev")
        skills.forEach { setSkill(profile.id, it.skillId, it.level, it.years) }
        chooseGoal(profile.id, "goal")
        return learningPath(profile.id)!!.steps
    }

    @Test
    fun `a parent skill comes before its child, even when the child's gap is smaller`() {
        val service = serviceWithGoal(
            Requirement(skillId = 3, targetLevel = 2), // PostgreSQL, gap 2
            Requirement(skillId = 2, targetLevel = 4), // SQL, gap 4
        )

        service.pathFor().map { it.skillId } shouldContainExactly listOf(2, 3)
    }

    @Test
    fun `a grandparent comes before its grandchild, even when the skill between them is not a gap`() {
        val service = serviceWithGoal(
            Requirement(skillId = 3, targetLevel = 2), // PostgreSQL
            Requirement(skillId = 2, targetLevel = 2), // SQL, already met
            Requirement(skillId = 1, targetLevel = 4), // Databases
        )

        service.pathFor(ProfileSkill(skillId = 2, level = 3, years = 2)).map { it.skillId } shouldContainExactly listOf(1, 3)
    }

    @Test
    fun `among steps free of parent order, the smaller level gap comes first`() {
        val service = serviceWithGoal(
            Requirement(skillId = 4, targetLevel = 4), // Docker, gap 4
            Requirement(skillId = 5, targetLevel = 3), // Kubernetes, gap 2 (from 1)
            Requirement(skillId = 6, targetLevel = 3), // Ansible, gap 3
        )

        service.pathFor(ProfileSkill(skillId = 5, level = 1, years = 1)).map { it.skillId } shouldContainExactly listOf(5, 6, 4)
    }

    @Test
    fun `steps with the same level gap are ordered by skill name`() {
        val service = serviceWithGoal(
            Requirement(skillId = 5, targetLevel = 2), // Kubernetes
            Requirement(skillId = 4, targetLevel = 2), // Docker
            Requirement(skillId = 6, targetLevel = 2), // Ansible
        )

        service.pathFor().map { it.skillId } shouldContainExactly listOf(6, 4, 5)
    }

    @Test
    fun `a goal chosen before paths were stored gets its path built on first read`() {
        val repository = InMemoryProfileRepository()
        val goal = Goal(id = "goal", name = "The goal", kind = GoalKind.ROLE, requirements = listOf(Requirement(4, targetLevel = 2)))
        val service = LearningService(repository, graph, GoalCatalog(listOf(goal), graph))
        val profile = repository.create("Dev").copy(goalId = "goal").also(repository::save) // as migrated: goal, no steps

        service.learningPath(profile.id)!!.nextStep shouldBe Step(skillId = 4, fromLevel = 0, targetLevel = 2)
        service.getProfile(profile.id).path shouldContainExactly listOf(Step(skillId = 4, fromLevel = 0, targetLevel = 2))
    }
}
