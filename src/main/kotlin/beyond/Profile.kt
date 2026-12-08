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
)

/** Port: where profiles are stored. */
interface ProfileRepository {
    fun all(): List<Profile>
    fun find(id: Long): Profile?
    fun create(name: String): Profile
    /** Replaces the stored profile (name, total years, skills and goal) with this one. */
    fun save(profile: Profile)
}
