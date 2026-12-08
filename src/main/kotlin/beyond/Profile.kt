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
)

/** Port: where profiles are stored. */
interface ProfileRepository {
    fun all(): List<Profile>
    fun find(id: Long): Profile?
    fun create(name: String): Profile
    /** Replaces the stored profile (name, total years and skills) with this one. */
    fun save(profile: Profile)
}
