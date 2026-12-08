package beyond

private data class DemoProfile(val name: String, val totalYears: Int, val skills: List<ProfileSkill>)

private val demoProfiles = listOf(
    DemoProfile(
        "Demo: Java backend developer", totalYears = 7,
        skills = listOf(
            ProfileSkill(56, level = 4, years = 7),  // Java
            ProfileSkill(80, level = 3, years = 5),  // Spring Boot
            ProfileSkill(92, level = 3, years = 6),  // SQL
            ProfileSkill(14, level = 3, years = 4),  // PostgreSQL
            ProfileSkill(377, level = 3, years = 5), // REST API
            ProfileSkill(13, level = 2, years = 3),  // Docker
            ProfileSkill(233, level = 3, years = 7), // Git
        ),
    ),
    DemoProfile(
        "Demo: React frontend developer", totalYears = 5,
        skills = listOf(
            ProfileSkill(7, level = 4, years = 5),   // JavaScript
            ProfileSkill(26, level = 3, years = 3),  // TypeScript
            ProfileSkill(9, level = 4, years = 4),   // React.js
            ProfileSkill(21, level = 4, years = 5),  // HTML
            ProfileSkill(22, level = 3, years = 5),  // CSS
            ProfileSkill(452, level = 2, years = 2), // Jest
            ProfileSkill(233, level = 3, years = 5), // Git
        ),
    ),
)

/** Gives a fresh install something to click on. Does nothing once any profile exists. */
fun LearningService.seedDemoProfiles() {
    if (listProfiles().isNotEmpty()) return
    for (demo in demoProfiles) {
        val profile = createProfile(demo.name)
        setTotalYears(profile.id, demo.totalYears)
        demo.skills.forEach { setSkill(profile.id, it.skillId, it.level, it.years) }
    }
}
