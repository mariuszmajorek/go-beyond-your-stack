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

/**
 * The ordered steps for the profile's goal, the next step (null when none is left), progress, and whether the goal is
 * reached: every step that is not dropped is done. Build one with [learningPathOf].
 */
@Serializable
data class LearningPath(val goal: Goal, val steps: List<Step>, val nextStep: Step?, val progress: Progress, val goalReached: Boolean) {
    /** The steps that are neither done nor dropped, in order. */
    val openSteps: List<Step> get() = steps.filter { it.state == StepState.OPEN }
}

/** Done steps out of all steps that are not dropped. */
@Serializable
data class Progress(val done: Int, val total: Int)

@Serializable
data class PathDiff(
    val kept: List<Step>,
    val added: List<Step>,
    val dropped: List<Step>,
    val reAdded: List<Step>,
    val nextStep: Step?,
)

data class PathChange(val profile: Profile, val path: LearningPath?, val diff: PathDiff?)

/** Reconciles steps by skill (D8), keeping done steps that still apply alongside the new gaps. */
fun recalculatePath(profile: Profile, analysis: GapAnalysis, graph: SkillGraph): PathChange {
    val previous = profile.path.withStatesFor(profile).associateBy { it.skillId }
    val required = analysis.gaps + analysis.met.filter { previous[it.skillId]?.state == StepState.DONE }
    val active = buildPath(required, graph).map { step ->
        val old = previous[step.skillId]
        if (old == null) step else step.copy(fromLevel = old.fromLevel)
    }.withStatesFor(profile)
    val activeIds = active.mapTo(mutableSetOf()) { it.skillId }
    val dropped = profile.path.filterNot { it.skillId in activeIds }
    val steps = active + dropped.map { it.copy(state = StepState.DROPPED) }
    val path = learningPathOf(analysis.goal, steps)
    val diff = PathDiff(
        kept = active.filter { previous[it.skillId]?.let { old -> old.state != StepState.DROPPED } == true },
        added = active.filter { it.skillId !in previous },
        dropped = dropped.filter { it.state != StepState.DROPPED }.map { it.copy(state = StepState.DROPPED) },
        reAdded = active.filter { previous[it.skillId]?.state == StepState.DROPPED },
        nextStep = path.nextStep,
    )
    return PathChange(profile.copy(path = steps), path, diff)
}

/** The learning path for [goal] over its stored [steps], with the next step and progress worked out from them. */
fun learningPathOf(goal: Goal, steps: List<Step>): LearningPath {
    val nextStep = steps.nextStep()
    val counted = steps.filter { it.state != StepState.DROPPED }
    val progress = Progress(done = counted.count { it.state == StepState.DONE }, total = counted.size)
    return LearningPath(goal, steps, nextStep, progress, goalReached = nextStep == null)
}

/**
 * Each step's state for the profile's current levels (D7): done exactly when the level is at or above the target,
 * open otherwise. A dropped step stays dropped.
 */
fun List<Step>.withStatesFor(profile: Profile): List<Step> = map { step ->
    if (step.state == StepState.DROPPED) step
    else step.copy(state = if (profile.levelOf(step.skillId) >= step.targetLevel) StepState.DONE else StepState.OPEN)
}

/** The first step that is neither done nor dropped. */
fun List<Step>.nextStep(): Step? = firstOrNull { it.state == StepState.OPEN }

/**
 * One step per supplied skill (D6), including any done steps retained during recalculation.
 * A step comes after every supplied skill that is one of its ancestors in the skill graph;
 * of the steps free to go next, the one with the smaller level gap goes first, then by skill name.
 */
fun buildPath(skills: List<RequiredSkill>, graph: SkillGraph): List<Step> {
    val skillIds = skills.map { it.skillId }.toSet()
    val waitingFor = skills.associate { skill ->
        skill.skillId to graph.ancestorsOf(skill.skillId).filter { it in skillIds }.toMutableSet()
    }
    val remaining = skills.sortedWith(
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
