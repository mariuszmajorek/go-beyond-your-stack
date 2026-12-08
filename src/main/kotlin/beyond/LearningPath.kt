package beyond

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class StepState {
    @SerialName("open") OPEN,
    @SerialName("done") DONE,
    @SerialName("dropped") DROPPED,
}

/** Raising one skill from [fromLevel] (the profile's level when the step was made) to [targetLevel]. */
@Serializable
data class Step(val skillId: Int, val fromLevel: Int, val targetLevel: Int, val state: StepState = StepState.OPEN)

/** The ordered steps for the profile's goal, and the next step (null when none is left). */
@Serializable
data class LearningPath(val goal: Goal, val steps: List<Step>, val nextStep: Step?)

/** The first step that is neither done nor dropped. */
fun List<Step>.nextStep(): Step? = firstOrNull { it.state == StepState.OPEN }

/**
 * One step per gap (D6). A step comes after every gap that is one of its ancestors in the skill graph;
 * of the steps free to go next, the one with the smaller level gap goes first, then by skill name.
 */
fun buildPath(gaps: List<RequiredSkill>, graph: SkillGraph): List<Step> {
    val gapIds = gaps.map { it.skillId }.toSet()
    val waitingFor = gaps.associate { gap -> gap.skillId to graph.ancestorsOf(gap.skillId).filter { it in gapIds }.toMutableSet() }
    val remaining = gaps.sortedWith(
        compareBy<RequiredSkill>({ it.targetLevel - it.currentLevel }, { graph[it.skillId]?.name }, { it.skillId }),
    ).toMutableList()
    val ordered = mutableListOf<RequiredSkill>()
    while (remaining.isNotEmpty()) {
        val next = remaining.first { waitingFor.getValue(it.skillId).isEmpty() }
        remaining.remove(next)
        ordered += next
        waitingFor.values.forEach { it.remove(next.skillId) }
    }
    return ordered.map { Step(it.skillId, fromLevel = it.currentLevel, targetLevel = it.targetLevel) }
}
