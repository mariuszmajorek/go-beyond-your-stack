package beyond

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ProfileSkill(val skillId: Int, val level: Int, val years: Int)

@Serializable
data class Profile(
    val id: Long,
    val name: String,
    val totalYears: Int? = null,
    val skills: List<ProfileSkill> = emptyList(),
    /** The catalog goal the person is working towards. A profile has one goal at a time: this or [freeTextGoal]. */
    val goalId: String? = null,
    /** The goal the person described in their own words and applied after review; null while [goalId] is set. */
    val freeTextGoal: Goal? = null,
    /** Manual changes to the gaps, at most one per skill; they outlive recalculation and goal changes. */
    val gapOverrides: List<GapOverride> = emptyList(),
    /** The learning path for the goal, in order; stored so each step's state can be tracked. */
    val path: List<Step> = emptyList(),
    val evidence: List<Evidence> = emptyList(),
) {
    /** The profile's level for a skill; [MIN_LEVEL] (None) when the profile doesn't have it. */
    fun levelOf(skillId: Int): Int = skills.firstOrNull { it.skillId == skillId }?.level ?: MIN_LEVEL

    /** The profile's years of experience with a skill; 0 when the profile doesn't have it. */
    fun yearsOf(skillId: Int): Int = skills.firstOrNull { it.skillId == skillId }?.years ?: 0

    /** Skills the person added as gaps, with the target level each should reach. */
    val addedGaps: List<GapOverride.Added> get() = gapOverrides.filterIsInstance<GapOverride.Added>()

    /** Skills the person took out of their gaps. */
    val removedSkillIds: Set<Int> get() = gapOverrides.filterIsInstance<GapOverride.Removed>().mapTo(mutableSetOf()) { it.skillId }

    fun hasGapOverride(skillId: Int): Boolean = gapOverrides.any { it.skillId == skillId }
}

/** A person's manual decision about one skill's place in their gaps. */
@Serializable
sealed interface GapOverride {
    val skillId: Int

    /** The skill is a required skill with this target level, whether or not the goal requires it. */
    @Serializable @SerialName("added")
    data class Added(override val skillId: Int, val targetLevel: Int) : GapOverride

    /** The skill is never a gap or met skill, even when the goal requires it. */
    @Serializable @SerialName("removed")
    data class Removed(override val skillId: Int) : GapOverride
}

/** Port: where profiles are stored. */
interface ProfileRepository {
    fun all(): List<Profile>
    fun find(id: Long): Profile?
    fun create(name: String): Profile
    /** Replaces the stored profile with this one. */
    fun save(profile: Profile)
    /** Reads and updates the profile atomically, returning null if it does not exist. */
    fun update(id: Long, change: (Profile) -> Profile): Profile?
}
