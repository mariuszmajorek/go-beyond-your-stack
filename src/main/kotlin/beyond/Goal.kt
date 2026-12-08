package beyond

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class GoalKind {
    @SerialName("role") ROLE,
    @SerialName("project") PROJECT,
    @SerialName("new_stack") NEW_STACK,
}

/** One skill a goal requires, with its target level. */
@Serializable
data class Requirement(val skillId: Int, val targetLevel: Int)

@Serializable
data class Goal(val id: String, val name: String, val kind: GoalKind, val requirements: List<Requirement>)

/** One required skill of the current goal, with the profile's level next to the target level. */
@Serializable
data class RequiredSkill(val skillId: Int, val currentLevel: Int, val targetLevel: Int) {
    val isGap: Boolean get() = currentLevel < targetLevel
}

/**
 * The profile's goal split into gaps (below target level), met skills, and required skills the person removed
 * from their gaps, each in the goal's order.
 */
@Serializable
data class GapAnalysis(
    val goal: Goal,
    val gaps: List<RequiredSkill>,
    val met: List<RequiredSkill>,
    val removed: List<RequiredSkill> = emptyList(),
)

/**
 * Compares a profile with a goal, after the profile's gap overrides. A skill the profile doesn't have counts as
 * level 0. An added skill takes its target level from the override, after the goal's own skills; a removed skill
 * is set aside in [GapAnalysis.removed].
 */
fun analyzeGaps(profile: Profile, goal: Goal): GapAnalysis {
    val targets = linkedMapOf<Int, Int>()
    goal.requirements.forEach { targets[it.skillId] = it.targetLevel }
    profile.gapOverrides.filterIsInstance<GapOverride.Added>().forEach { targets[it.skillId] = it.targetLevel }
    val required = targets.map { (skillId, target) -> RequiredSkill(skillId, profile.levelOf(skillId), target) }
    val removedIds = profile.gapOverrides.filterIsInstance<GapOverride.Removed>().map { it.skillId }.toSet()
    val (removed, kept) = required.partition { it.skillId in removedIds }
    val (gaps, met) = kept.partition { it.isGap }
    return GapAnalysis(goal, gaps, met, removed)
}
