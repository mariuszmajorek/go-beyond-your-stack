package beyond

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.assertions.throwables.shouldThrow
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.junit.jupiter.api.Test

class LearningServiceTest {
    private val graph = SkillGraph.load()
    private val service = LearningService(InMemoryProfileRepository(), graph)

    @Test
    fun `a profile created by name appears in the profile list`() {
        service.createProfile("Backend dev")

        service.listProfiles().map { it.name } shouldContainExactly listOf("Backend dev")
    }

    @Test
    fun `a skill from the skill graph can be added with a level and years`() {
        val profile = service.createProfile("Backend dev")

        service.setSkill(profile.id, skillId = 92, level = 3, years = 5)

        service.getProfile(profile.id).skills shouldContainExactly listOf(ProfileSkill(skillId = 92, level = 3, years = 5))
    }

    @ParameterizedTest
    @ValueSource(ints = [-1, 5])
    fun `levels outside 0 to 4 are rejected`(level: Int) {
        val profile = service.createProfile("Backend dev")

        shouldThrow<ValidationException> { service.setSkill(profile.id, skillId = 92, level = level, years = 1) }
        service.getProfile(profile.id).skills shouldContainExactly emptyList()
    }

    @Test
    fun `skill ids not in the skill graph are rejected`() {
        val profile = service.createProfile("Backend dev")

        shouldThrow<ValidationException> { service.setSkill(profile.id, skillId = 999_999, level = 2, years = 1) }
        shouldThrow<ValidationException> { service.removeSkill(profile.id, skillId = 999_999) }
    }

    @Test
    fun `a skill can be removed from a profile`() {
        val profile = service.createProfile("Backend dev")
        service.setSkill(profile.id, skillId = 92, level = 3, years = 5)
        service.setSkill(profile.id, skillId = 14, level = 2, years = 2)

        service.removeSkill(profile.id, skillId = 92)

        service.getProfile(profile.id).skills shouldContainExactly listOf(ProfileSkill(skillId = 14, level = 2, years = 2))
    }

    @Test
    fun `total years can be set on a profile`() {
        val profile = service.createProfile("Backend dev")

        service.setTotalYears(profile.id, 8)

        service.getProfile(profile.id).totalYears shouldBe 8
    }

    @Test
    fun `negative years are rejected`() {
        val profile = service.createProfile("Backend dev")

        shouldThrow<ValidationException> { service.setTotalYears(profile.id, -1) }
        shouldThrow<ValidationException> { service.setSkill(profile.id, skillId = 92, level = 2, years = -1) }
    }

    @Test
    fun `a profile needs a non-blank name`() {
        shouldThrow<ValidationException> { service.createProfile("   ") }
        service.createProfile("  Frontend dev  ").name shouldBe "Frontend dev"
    }

    @Test
    fun `demo profiles are seeded once into an empty store`() {
        service.seedDemoProfiles()
        service.seedDemoProfiles()

        service.listProfiles().map { it.name } shouldContainExactly listOf(
            "Demo: Java backend developer",
            "Demo: React frontend developer",
        )
        service.listProfiles().forEach { it.skills.isNotEmpty() shouldBe true }
    }
}
