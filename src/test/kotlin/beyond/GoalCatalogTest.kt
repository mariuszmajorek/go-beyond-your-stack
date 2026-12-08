package beyond

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

/** The catalog is checked against the skill graph when it is built, so a bad catalog stops the app at startup. */
class GoalCatalogTest {
    private val graph = SkillGraph.load()

    private fun goal(id: String, vararg requirements: Requirement) =
        Goal(id, name = id, kind = GoalKind.ROLE, requirements = requirements.toList())

    @Test
    fun `a goal naming a skill id absent from the skill graph is refused`() {
        val error = shouldThrow<IllegalStateException> {
            GoalCatalog(listOf(goal("ghost", Requirement(skillId = 999_999, targetLevel = 2))), graph)
        }
        error.message shouldContain "ghost"
        error.message shouldContain "999999"
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 5])
    fun `a target level outside 1 to 4 is refused`(targetLevel: Int) {
        val error = shouldThrow<IllegalStateException> {
            GoalCatalog(listOf(goal("odd", Requirement(skillId = 92, targetLevel = targetLevel))), graph)
        }
        error.message shouldContain "odd"
    }

    @Test
    fun `two goals with the same id are refused`() {
        shouldThrow<IllegalStateException> {
            GoalCatalog(listOf(goal("twin", Requirement(92, 2)), goal("twin", Requirement(14, 2))), graph)
        }
    }
}
