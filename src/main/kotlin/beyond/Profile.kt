package beyond

import kotlinx.serialization.Serializable

@Serializable
data class ProfileSkill(val skillId: Int, val level: Int, val years: Int)

@Serializable
data class Profile(
    val id: Long,
    val name: String,
    val totalYears: Int? = null,
    val skills: List<ProfileSkill> = emptyList(),
    /** The catalog goal the person is working towards; one at a time. */
    val goalId: String? = null,
    /** The learning path for the goal, in order; stored so each step's state can be tracked. */
    val path: List<Step> = emptyList(),
) {
    /** The profile's level for a skill; [MIN_LEVEL] (None) when the profile doesn't have it. */
    fun levelOf(skillId: Int): Int = skills.firstOrNull { it.skillId == skillId }?.level ?: MIN_LEVEL
}

/** Port: where profiles are stored. */
interface ProfileRepository {
    fun all(): List<Profile>
    fun find(id: Long): Profile?
    fun create(name: String): Profile
    /** Replaces the stored profile (name, total years, skills, goal and learning path) with this one. */
    fun save(profile: Profile)
}
