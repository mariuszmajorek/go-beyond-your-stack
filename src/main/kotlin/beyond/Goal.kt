package beyond

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class GoalKind(val label: String) {
    @SerialName("role") ROLE("Role"),
    @SerialName("project") PROJECT("Project"),
    @SerialName("new_stack") NEW_STACK("New stack"),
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

/** The profile's goal split into gaps (below target level) and met skills, both in the goal's order. */
@Serializable
data class GapAnalysis(val goal: Goal, val gaps: List<RequiredSkill>, val met: List<RequiredSkill>)

/** Compares a profile with a goal. A skill the profile doesn't have counts as level 0. */
fun gapAnalysis(profile: Profile, goal: Goal): GapAnalysis {
    val levels = profile.skills.associate { it.skillId to it.level }
    val required = goal.requirements.map { RequiredSkill(it.skillId, levels[it.skillId] ?: 0, it.targetLevel) }
    val (gaps, met) = required.partition { it.isGap }
    return GapAnalysis(goal, gaps, met)
}
