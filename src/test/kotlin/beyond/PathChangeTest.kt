package beyond

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** Recalculating a learning path (D8), through LearningService. */
class PathChangeTest {
    private val graph = SkillGraph(listOf(Skill(1, "Docker"), Skill(2, "Go"), Skill(3, "SQL")))
    private val backend = Goal("backend", "Backend", GoalKind.ROLE, listOf(Requirement(1, 2), Requirement(2, 3)))
    private val data = Goal("data", "Data", GoalKind.ROLE, listOf(Requirement(1, 2), Requirement(3, 1)))
    private val service = LearningService(InMemoryProfileRepository(), graph, GoalCatalog(listOf(backend, data), graph))
    private val id = service.createProfile("Dev").id

    @Test
    fun `changing goal keeps done steps that still apply and drops steps that no longer apply`() {
        service.chooseGoal(id, "backend")
        service.recordLevel(id, skillId = 1, level = 2)

        val change = service.chooseGoal(id, "data")

        val path = service.learningPath(id)!!
        change.diff shouldBe PathDiff(
            kept = listOf(Step(1, 0, 2, StepState.DONE)),
            added = listOf(Step(3, 0, 1)),
            dropped = listOf(Step(2, 0, 3, StepState.DROPPED)),
            reAdded = emptyList(),
            nextStep = Step(3, 0, 1),
        )
        path.steps shouldContainExactly listOf(
            Step(1, 0, 2, StepState.DONE),
            Step(3, 0, 1),
            Step(2, 0, 3, StepState.DROPPED),
        )
        path.nextStep shouldBe Step(3, 0, 1)
        path.progress shouldBe Progress(done = 1, total = 2)
    }

    @Test
    fun `adding and undoing a gap override adds and drops the step and adding it again reactivates it`() {
        service.chooseGoal(id, "backend")

        service.addGap(id, skillId = 3, targetLevel = 1).diff!!.added shouldContainExactly listOf(Step(3, 0, 1))
        service.undoGapOverride(id, skillId = 3).diff!!.dropped shouldContainExactly listOf(
            Step(3, 0, 1, StepState.DROPPED),
        )

        val restored = service.addGap(id, skillId = 3, targetLevel = 1).diff!!

        restored.reAdded shouldContainExactly listOf(Step(3, 0, 1))
        restored.added shouldBe emptyList()
        restored.nextStep shouldBe Step(3, 0, 1)
        service.learningPath(id)!!.steps.count { it.skillId == 3 } shouldBe 1
    }

    @Test
    fun `undoing an override keeps an already met skill in history without reactivating a gap`() {
        service.chooseGoal(id, "backend")
        service.recordLevel(id, skillId = 1, level = 2)

        service.removeGap(id, skillId = 1).diff!!.dropped shouldContainExactly listOf(Step(1, 0, 2, StepState.DROPPED))
        service.undoGapOverride(id, skillId = 1).diff!!.reAdded shouldBe emptyList()
        service.learningPath(id)!!.progress shouldBe Progress(done = 0, total = 1)
    }

    @Test
    fun `when a new goal raises the target above the profile level the kept step opens again`() {
        service.chooseGoal(id, "backend")
        service.recordLevel(id, skillId = 1, level = 2)

        val diff = service.applyFreeTextGoal(id, "Deeper Docker", listOf(Requirement(1, 3))).diff!!

        diff.kept shouldContainExactly listOf(Step(1, 0, 3))
        diff.nextStep shouldBe Step(1, 0, 3)
    }

    @Test
    fun `a newly met target drops the previous open step without rewriting its starting level`() {
        service.setSkill(id, skillId = 1, level = 1, years = 1)
        service.chooseGoal(id, "backend")

        service.addGap(id, skillId = 1, targetLevel = 1).diff!!.dropped shouldContainExactly listOf(
            Step(1, 1, 2, StepState.DROPPED),
        )
        service.undoGapOverride(id, skillId = 1).diff!!.reAdded shouldContainExactly listOf(Step(1, 1, 2))
    }

    @Test
    fun `lowering a done step's target preserves the level at which the step started`() {
        service.setSkill(id, skillId = 1, level = 2, years = 1)
        service.applyFreeTextGoal(id, "Docker", listOf(Requirement(1, 3)))
        service.recordLevel(id, skillId = 1, level = 3)

        service.addGap(id, skillId = 1, targetLevel = 1).diff!!.kept shouldContainExactly listOf(
            Step(1, 2, 1, StepState.DONE),
        )
    }

    @Test
    fun `changing an empty path does not report steps that were never on it`() {
        service.setSkill(id, skillId = 1, level = 2, years = 1)
        service.applyFreeTextGoal(id, "Docker", listOf(Requirement(1, 2)))
        service.removeSkill(id, skillId = 1)

        val diff = service.applyFreeTextGoal(id, "Go", listOf(Requirement(2, 3))).diff!!

        diff.dropped shouldBe emptyList()
        diff.added shouldContainExactly listOf(Step(2, 0, 3))
    }
}
