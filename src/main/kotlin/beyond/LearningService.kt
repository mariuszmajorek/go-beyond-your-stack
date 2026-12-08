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
    private val pathReRanker = PathReRanker(llm, graph)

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
        return profile.copy(skills = skills).withStepStates().also(profiles::save)
    }

    fun removeSkill(profileId: Long, skillId: Int): Profile {
        requireInGraph(skillId)
        val profile = getProfile(profileId)
        return profile.copy(skills = profile.skills.filterNot { it.skillId == skillId }).withStepStates().also(profiles::save)
    }

    /** Makes [goalId] the profile's goal, replacing any earlier one, and builds a fresh learning path for it. */
    fun chooseGoal(profileId: Long, goalId: String): Profile {
        val goal = catalog[goalId] ?: throw ValidationException("Goal $goalId is not in the goal catalog")
        val profile = getProfile(profileId)
        val path = buildPath(analyzeGaps(profile, goal).gaps, graph)
        return profile.copy(goalId = goal.id, freeTextGoal = null, path = path).also(profiles::save)
    }

    /**
     * Makes a reviewed goal proposal the profile's goal, replacing any earlier one, and builds a fresh learning path
     * for it. The proposal comes back from the person, who may have edited it, so it is checked against the skill
     * graph again.
     */
    fun applyFreeTextGoal(profileId: Long, name: String, requirements: List<Requirement>): Profile {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw ValidationException("A goal needs a name")
        if (requirements.isEmpty()) throw ValidationException("A goal needs at least one skill")
        val problems = graph.problemsWithGoal(requirements)
        if (problems.isNotEmpty()) throw ValidationException("This goal can't be applied: ${problems.joinToString("; ")}")
        val goal = freeTextGoal(trimmed, requirements)
        val profile = getProfile(profileId)
        val path = buildPath(analyzeGaps(profile, goal).gaps, graph)
        return profile.copy(goalId = null, freeTextGoal = goal, path = path).also(profiles::save)
    }

    /** Proposes a goal for [text], the person's own words; nothing is stored until they apply it. */
    suspend fun interpretGoal(text: String): GoalInterpretation {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw ValidationException("Describe your goal first")
        return goalInterpreter.interpret(trimmed)
    }

    /** Makes [skillId] a required skill with [targetLevel], replacing any earlier override for it. */
    fun addGap(profileId: Long, skillId: Int, targetLevel: Int): Profile {
        requireInGraph(skillId)
        if (targetLevel !in TARGET_LEVELS) {
            throw ValidationException("Target level must be between ${TARGET_LEVELS.first} and ${TARGET_LEVELS.last}, got $targetLevel")
        }
        return replaceGapOverride(profileId, GapOverride.Added(skillId, targetLevel))
    }

    /** Takes [skillId] out of the gaps, replacing any earlier override for it. */
    fun removeGap(profileId: Long, skillId: Int): Profile {
        requireInGraph(skillId)
        return replaceGapOverride(profileId, GapOverride.Removed(skillId))
    }

    /**
     * Drops the profile's override for [skillId], if any, so the goal decides again. Not checked against the skill
     * graph, so an override for a skill the graph has since lost can still be undone.
     */
    fun undoGapOverride(profileId: Long, skillId: Int): Profile {
        val profile = getProfile(profileId)
        return profile.copy(gapOverrides = profile.gapOverrides.filterNot { it.skillId == skillId }).also(profiles::save)
    }

    private fun replaceGapOverride(profileId: Long, gapOverride: GapOverride): Profile {
        val profile = getProfile(profileId)
        val overrides = profile.gapOverrides.filterNot { it.skillId == gapOverride.skillId } + gapOverride
        return profile.copy(gapOverrides = overrides).also(profiles::save)
    }

    /** The profile's gaps and met skills for its goal, or null while it has no goal. */
    fun gapAnalysis(profileId: Long): GapAnalysis? {
        val profile = getProfile(profileId)
        val goal = goalOf(profile) ?: return null
        return analyzeGaps(profile, goal)
    }

    /**
     * The profile's stored learning path with its next step and progress, or null while it has no goal. A goal chosen
     * before paths were stored has no steps yet: its path is built and stored on first read. Likewise, step states
     * stored before levels marked steps done are brought up to date and stored.
     */
    fun learningPath(profileId: Long): LearningPath? {
        val stored = getProfile(profileId)
        val goal = goalOf(stored) ?: return null
        val built = if (stored.path.isEmpty()) stored.copy(path = buildPath(analyzeGaps(stored, goal).gaps, graph)) else stored
        val profile = built.withStepStates()
        if (profile.path != stored.path) profiles.save(profile)
        return learningPathOf(goal, profile.path)
    }

    /**
     * Records a new level for the skill of a step on the profile's learning path, keeping its years, and returns the
     * path with each step's state brought up to date.
     */
    fun recordLevel(profileId: Long, skillId: Int, level: Int): LearningPath {
        val path = learningPath(profileId) ?: throw ValidationException("Choose a goal before recording progress")
        if (path.steps.none { it.skillId == skillId && it.state != StepState.DROPPED }) {
            throw ValidationException("Skill $skillId is not a step on the learning path")
        }
        val profile = setSkill(profileId, skillId, level, getProfile(profileId).yearsOf(skillId))
        return learningPathOf(path.goal, profile.path)
    }

    /**
     * Asks Claude to reorder the open steps of the profile's learning path to suit the person's background, and stores
     * the new order. If Claude fails or proposes an invalid order, the path keeps its order and the notice says why.
     */
    suspend fun reRankPath(profileId: Long): PathReRanking {
        val path = learningPath(profileId) ?: throw ValidationException("Choose a goal before re-ranking the learning path")
        if (path.steps.count { it.state == StepState.OPEN } < 2) {
            throw ValidationException("Re-ranking needs at least two open steps on the learning path")
        }
        val result = pathReRanker.reRank(getProfile(profileId), path.goal, path.steps)
        // The call takes seconds: read again, so a level recorded meanwhile is neither lost nor reordered blindly.
        val current = learningPath(profileId)
        return when (result) {
            is LlmResult.Failed -> path.keptWith(result.failure.reason.replaceFirstChar { it.uppercase() })
            is LlmResult.Answer if current != path ->
                (current ?: path).keptWith("The learning path changed while Claude was answering")
            is LlmResult.Answer -> {
                profiles.save(getProfile(profileId).copy(path = result.value))
                PathReRanking(ReRankSource.LLM, learningPathOf(path.goal, result.value))
            }
        }
    }

    private fun LearningPath.keptWith(reason: String) =
        PathReRanking(ReRankSource.FALLBACK, this, notice = "$reason. The path keeps its order.")

    private fun Profile.withStepStates(): Profile = copy(path = path.withStatesFor(this))

    private fun goalOf(profile: Profile): Goal? = profile.freeTextGoal ?: profile.goalId?.let { catalog[it] }

    private fun requireInGraph(skillId: Int) {
        if (skillId !in graph) throw ValidationException("Skill $skillId is not in the skill graph")
    }

    private fun requireYears(years: Int) {
        if (years < 0) throw ValidationException("Years cannot be negative, got $years")
    }
}
