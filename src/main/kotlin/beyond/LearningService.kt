package beyond


class NotFoundException(message: String) : RuntimeException(message)
class ValidationException(message: String) : RuntimeException(message)

const val MIN_LEVEL = 0
const val MAX_LEVEL = 4

/** A goal's target level is at least Beginner: a target of None could never be a gap. */
val TARGET_LEVELS = MIN_LEVEL + 1..MAX_LEVEL

/** The one entry point for every profile operation, whatever the interface (HTML or JSON). */
class LearningService(
    private val profiles: ProfileRepository,
    val graph: SkillGraph,
    val catalog: GoalCatalog,
    /** Off unless given: tests and tools that don't touch Claude needn't configure it. */
    llm: GuardedLlm = GuardedLlm(FailingLlmAdvisor("Claude is not configured"), DEFAULT_LLM_TIMEOUT),
) {
    private val goalInterpreter = GoalInterpreter(llm, graph, catalog)

    fun listProfiles(): List<Profile> = profiles.all()

    fun getProfile(id: Long): Profile = profiles.find(id) ?: throw NotFoundException("Profile $id not found")

    fun createProfile(name: String): Profile {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw ValidationException("A profile needs a name")
        return profiles.create(trimmed)
    }

    fun setTotalYears(profileId: Long, totalYears: Int?): Profile {
        if (totalYears != null) requireYears(totalYears)
        return getProfile(profileId).copy(totalYears = totalYears).also(profiles::save)
    }

    /** Adds the skill to the profile, or edits it if the profile already has it. */
    fun setSkill(profileId: Long, skillId: Int, level: Int, years: Int): Profile {
        requireInGraph(skillId)
        if (level !in MIN_LEVEL..MAX_LEVEL) throw ValidationException("Level must be between $MIN_LEVEL and $MAX_LEVEL, got $level")
        requireYears(years)
        val profile = getProfile(profileId)
        val skills = profile.skills.filterNot { it.skillId == skillId } + ProfileSkill(skillId, level, years)
        return profile.copy(skills = skills).also(profiles::save)
    }

    fun removeSkill(profileId: Long, skillId: Int): Profile {
        requireInGraph(skillId)
        val profile = getProfile(profileId)
        return profile.copy(skills = profile.skills.filterNot { it.skillId == skillId }).also(profiles::save)
    }

    /** Makes [goalId] the profile's goal, replacing any earlier one. */
    fun chooseGoal(profileId: Long, goalId: String): Profile {
        val goal = catalog[goalId] ?: throw ValidationException("Goal $goalId is not in the goal catalog")
        return getProfile(profileId).copy(goalId = goal.id, freeTextGoal = null).also(profiles::save)
    }

    /**
     * Makes a reviewed goal proposal the profile's goal, replacing any earlier one. The proposal comes back from
     * the person, who may have edited it, so it is checked against the skill graph again.
     */
    fun applyFreeTextGoal(profileId: Long, name: String, requirements: List<Requirement>): Profile {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw ValidationException("A goal needs a name")
        if (requirements.isEmpty()) throw ValidationException("A goal needs at least one skill")
        val problems = graph.problemsWithGoal(requirements)
        if (problems.isNotEmpty()) throw ValidationException("This goal can't be applied: ${problems.joinToString("; ")}")
        return getProfile(profileId).copy(goalId = null, freeTextGoal = freeTextGoal(trimmed, requirements)).also(profiles::save)
    }

    /** Proposes a goal for [text], the person's own words; nothing is stored until they apply it. */
    suspend fun interpretGoal(text: String): GoalInterpretation {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw ValidationException("Describe your goal first")
        return goalInterpreter.interpret(trimmed)
    }

    /** The profile's gaps and met skills for its goal, or null while it has no goal. */
    fun gapAnalysis(profileId: Long): GapAnalysis? {
        val profile = getProfile(profileId)
        val goal = profile.freeTextGoal ?: profile.goalId?.let { catalog[it] } ?: return null
        return analyzeGaps(profile, goal)
    }

    private fun requireInGraph(skillId: Int) {
        if (skillId !in graph) throw ValidationException("Skill $skillId is not in the skill graph")
    }

    private fun requireYears(years: Int) {
        if (years < 0) throw ValidationException("Years cannot be negative, got $years")
    }
}
