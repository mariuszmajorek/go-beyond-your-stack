package beyond

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** The progress check (D7), through LearningService: a step is done when the profile's level reaches its target. */
class ProgressCheckTest {
    private val graph = SkillGraph(listOf(Skill(4, "Docker"), Skill(5, "Kubernetes"), Skill(6, "Ansible")))
    private val goal = Goal(
        id = "goal",
        name = "The goal",
        kind = GoalKind.ROLE,
        requirements = listOf(
            Requirement(skillId = 6, targetLevel = 2), // Ansible, gap 2: first
            Requirement(skillId = 4, targetLevel = 3), // Docker, gap 3: second
        ),
    )
    private val service = LearningService(InMemoryProfileRepository(), graph, GoalCatalog(listOf(goal), graph))
    private val profile = service.createProfile("Dev").also { service.chooseGoal(it.id, "goal") }

    @Test
    fun `a step is done once the level recorded for its skill reaches the target level`() {
        val path = service.recordLevel(profile.id, skillId = 6, level = 2)

        path.steps.map { it.state } shouldContainExactly listOf(StepState.DONE, StepState.OPEN)
    }

    @Test
    fun `the next step moves to the first step that is not done, and progress counts done steps`() {
        service.recordLevel(profile.id, skillId = 6, level = 2)

        val path = service.learningPath(profile.id)!!

        path.nextStep?.skillId shouldBe 4
        path.progress shouldBe Progress(done = 1, total = 2)
        path.goalReached shouldBe false
    }

    @Test
    fun `the goal is reached when every step is done, a level above the target included`() {
        service.recordLevel(profile.id, skillId = 6, level = 2)

        val path = service.recordLevel(profile.id, skillId = 4, level = 4)

        path.nextStep shouldBe null
        path.progress shouldBe Progress(done = 2, total = 2)
        path.goalReached shouldBe true
    }

    @Test
    fun `a done step opens again when its level falls below the target`() {
        service.recordLevel(profile.id, skillId = 6, level = 2)

        val path = service.recordLevel(profile.id, skillId = 6, level = 1)

        path.nextStep?.skillId shouldBe 6
        path.progress shouldBe Progress(done = 0, total = 2)
    }

    @Test
    fun `dropped steps count towards neither done nor total`() {
        val repository = InMemoryProfileRepository()
        val service = LearningService(repository, graph, GoalCatalog(listOf(goal), graph))
        val dev = service.chooseGoal(service.createProfile("Dev").id, "goal")
        // A path change (#7) drops steps; until then, drop one by hand.
        repository.save(dev.copy(path = dev.path.map { if (it.skillId == 4) it.copy(state = StepState.DROPPED) else it }))

        val path = service.recordLevel(dev.id, skillId = 6, level = 2)

        path.steps.map { it.state } shouldContainExactly listOf(StepState.DONE, StepState.DROPPED)
        path.progress shouldBe Progress(done = 1, total = 1)
        path.goalReached shouldBe true
    }

    @Test
    fun `recording a level keeps the years the profile already has for the skill`() {
        service.setSkill(profile.id, skillId = 4, level = 1, years = 3)

        service.recordLevel(profile.id, skillId = 4, level = 2)

        service.getProfile(profile.id).skills shouldContainExactly listOf(ProfileSkill(skillId = 4, level = 2, years = 3))
    }

    @Test
    fun `a level can only be recorded for the skill of a step that is not dropped`() {
        shouldThrow<ValidationException> { service.recordLevel(profile.id, skillId = 5, level = 2) }
        service.getProfile(profile.id).skills shouldContainExactly emptyList()
    }

    @Test
    fun `editing a skill on the profile page marks its step done too`() {
        service.setSkill(profile.id, skillId = 6, level = 3, years = 1)

        service.learningPath(profile.id)!!.steps.first().state shouldBe StepState.DONE
    }

    @Test
    fun `removing a skill from the profile opens its step again`() {
        service.recordLevel(profile.id, skillId = 6, level = 2)

        service.removeSkill(profile.id, skillId = 6)

        service.learningPath(profile.id)!!.steps.first().state shouldBe StepState.OPEN
    }

    @Test
    fun `a path stored before levels marked steps done gets its states on read`() {
        val repository = InMemoryProfileRepository()
        val service = LearningService(repository, graph, GoalCatalog(listOf(goal), graph))
        val dev = service.chooseGoal(service.createProfile("Dev").id, "goal")
        repository.save(dev.copy(skills = listOf(ProfileSkill(skillId = 6, level = 2, years = 1)))) // level raised, step still open

        service.learningPath(dev.id)!!.progress shouldBe Progress(done = 1, total = 2)
        service.getProfile(dev.id).path.first().state shouldBe StepState.DONE
    }
}
