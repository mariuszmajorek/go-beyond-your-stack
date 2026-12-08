package beyond

import java.util.UUID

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
    private val stepCoach = StepCoach(llm, graph)
    private val evidenceAssessor = EvidenceAssessor(llm)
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
        return updateProfile(profileId) { it.copy(totalYears = totalYears) }
    }

    /** Adds the skill to the profile, or edits it if the profile already has it. */
    fun setSkill(profileId: Long, skillId: Int, level: Int, years: Int): Profile {
        requireInGraph(skillId)
        requireLevel(level)
        requireYears(years)
        return updateProfile(profileId) { it.withSkill(ProfileSkill(skillId, level, years)) }
    }

    fun removeSkill(profileId: Long, skillId: Int): Profile {
        requireInGraph(skillId)
        return updateProfile(profileId) { profile ->
            profile.copy(skills = profile.skills.filterNot { it.skillId == skillId }).withStepStates()
        }
    }

    /** Makes [goalId] the profile's goal and recalculates its learning path. */
    fun chooseGoal(profileId: Long, goalId: String): PathChange {
        val goal = catalog[goalId] ?: throw ValidationException("Goal $goalId is not in the goal catalog")
        return updatePath(profileId) { it.copy(goalId = goal.id, freeTextGoal = null) }
    }

    /**
     * Makes a reviewed goal proposal the profile's goal, replacing any earlier one, and recalculates the learning path
     * for it. The proposal comes back from the person, who may have edited it, so it is checked against the skill
     * graph again.
     */
    fun applyFreeTextGoal(profileId: Long, name: String, requirements: List<Requirement>): PathChange {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw ValidationException("A goal needs a name")
        if (requirements.isEmpty()) throw ValidationException("A goal needs at least one skill")
        val problems = graph.problemsWithGoal(requirements)
        if (problems.isNotEmpty()) throw ValidationException("This goal can't be applied: ${problems.joinToString("; ")}")
        val goal = freeTextGoal(trimmed, requirements)
        return updatePath(profileId) { it.copy(goalId = null, freeTextGoal = goal) }
    }

    /** Proposes a goal for [text], the person's own words; nothing is stored until they apply it. */
    suspend fun interpretGoal(text: String): GoalInterpretation {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw ValidationException("Describe your goal first")
        return goalInterpreter.interpret(trimmed)
    }

    /** Assesses evidence for an open step and stores the result for review. */
    suspend fun submitEvidence(profileId: Long, skillId: Int, text: String): Evidence {
        val trimmed = validateEvidenceText(text)
        val skill = graph[skillId] ?: throw ValidationException("Skill $skillId is not in the skill graph")
        getProfile(profileId).withCurrentPath().requireOpenStep(skillId)
        val evidence = evidenceAssessor.assess(UUID.randomUUID().toString(), skill, trimmed)
        updateProfile(profileId) { it.copy(evidence = it.evidence + evidence) }
        return evidence
    }

    /** Assesses one project against every skill in the current goal's capstone rubric. */
    suspend fun submitCapstoneEvidence(profileId: Long, text: String): List<Evidence> {
        val trimmed = validateEvidenceText(text)
        val goal = goalOf(getProfile(profileId))?.takeIf { it.capstone != null }
            ?: throw ValidationException("The current goal has no capstone project")
        val assessments = evidenceAssessor.assessCapstone(goal, graph, trimmed)
        updateProfile(profileId) { it.copy(evidence = it.evidence + assessments) }
        return assessments
    }

    private fun validateEvidenceText(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw ValidationException("Enter a link or describe what you built")
        if (trimmed.length > MAX_EVIDENCE_LENGTH) throw ValidationException("Evidence must be at most $MAX_EVIDENCE_LENGTH characters")
        if ('\u0000' in trimmed) throw ValidationException("Evidence cannot contain a null character")
        return trimmed
    }

    /** Reviews a proposal or records a self-reported level after a fallback, keeping the skill's years. */
    fun confirmEvidence(
        profileId: Long,
        skillId: Int,
        evidenceId: String,
        accepted: Boolean? = null,
        selfReportedLevel: Int? = null,
    ): Evidence {
        if ((accepted == null) == (selfReportedLevel == null)) {
            throw ValidationException("Choose whether to accept the proposal or enter a self-reported level")
        }
        if (selfReportedLevel != null) requireLevel(selfReportedLevel)
        val updated = updateProfile(profileId) { stored ->
            val evidence = stored.evidence.firstOrNull { it.id == evidenceId && it.skillId == skillId }
                ?: throw NotFoundException("Evidence $evidenceId not found for skill $skillId")
            val reviewed = evidence.copy(accepted = accepted, selfReportedLevel = selfReportedLevel)
            if (evidence == reviewed) return@updateProfile stored
            if (!evidence.awaitingReview) throw ValidationException("This evidence has already been reviewed")
            if (accepted != null && evidence.proposedLevel == null) {
                throw ValidationException("There is no proposed level to review")
            }
            if (selfReportedLevel != null && evidence.proposedLevel != null) {
                throw ValidationException("Self-reporting here is available when Claude could not assess the evidence")
            }

            val level = if (accepted == true) evidence.proposedLevel else selfReportedLevel
            val profile = if (level == null) stored else stored.withEvidenceLevel(evidence, level)
            profile.copy(evidence = profile.evidence.map { if (it.id == evidenceId) reviewed else it })
        }
        return updated.evidence.first { it.id == evidenceId }
    }

    private fun Profile.withEvidenceLevel(evidence: Evidence, level: Int): Profile {
        val skillId = evidence.skillId
        val current = withCurrentPath()
        if (evidence.capstoneEvidence == null) current.requireOpenStep(skillId)
        val updated = current.withSkill(ProfileSkill(skillId, level, current.yearsOf(skillId)))
        val goal = goalOf(updated) ?: return updated
        // A capstone also covers skills that already met their target when the learning path was built.
        if (updated.path.any { it.skillId == skillId && it.state != StepState.DROPPED }) return updated
        val analysis = analyzeGaps(updated, goal)
        return if (analysis.gaps.any { it.skillId == skillId }) recalculatePath(updated, analysis, graph).profile else updated
    }

    /** Makes [skillId] a required skill with [targetLevel], replacing any earlier override for it. */
    fun addGap(profileId: Long, skillId: Int, targetLevel: Int): PathChange {
        requireInGraph(skillId)
        if (targetLevel !in TARGET_LEVELS) {
            throw ValidationException("Target level must be between ${TARGET_LEVELS.first} and ${TARGET_LEVELS.last}, got $targetLevel")
        }
        return replaceGapOverride(profileId, GapOverride.Added(skillId, targetLevel))
    }

    /** Takes [skillId] out of the gaps, replacing any earlier override for it. */
    fun removeGap(profileId: Long, skillId: Int): PathChange {
        requireInGraph(skillId)
        return replaceGapOverride(profileId, GapOverride.Removed(skillId))
    }

    /**
     * Drops the profile's override for [skillId], if any, so the goal decides again. Not checked against the skill
     * graph, so an override for a skill the graph has since lost can still be undone.
     */
    fun undoGapOverride(profileId: Long, skillId: Int): PathChange =
        changeGapOverrides(profileId, skillId, null)

    private fun replaceGapOverride(profileId: Long, gapOverride: GapOverride): PathChange =
        changeGapOverrides(profileId, gapOverride.skillId, gapOverride)

    private fun changeGapOverrides(profileId: Long, skillId: Int, replacement: GapOverride?): PathChange =
        updatePath(profileId) { profile ->
            profile.copy(gapOverrides = profile.gapOverrides.filterNot { it.skillId == skillId } + listOfNotNull(replacement))
        }

    private fun updatePath(profileId: Long, update: (Profile) -> Profile): PathChange {
        lateinit var change: PathChange
        updateProfile(profileId) { stored ->
            val profile = update(stored)
            val goal = goalOf(profile)
            change = if (goal == null) PathChange(profile, null, null)
            else recalculatePath(profile, analyzeGaps(profile, goal), graph)
            change.profile
        }
        return change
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
        val current = stored.withCurrentPath()
        val profile = if (current.path != stored.path) updateProfile(profileId) { it.withCurrentPath() } else current
        val goal = goalOf(profile) ?: return null
        return learningPathOf(goal, profile.path)
    }

    /** Generates a study plan for one step on the profile's learning path that is not dropped. */
    suspend fun coachStep(profileId: Long, skillId: Int): StepCoaching {
        val step = learningPath(profileId)?.steps?.firstOrNull { it.skillId == skillId && it.state != StepState.DROPPED }
            ?: throw NotFoundException("Skill $skillId is not a step on the learning path for profile $profileId")
        return stepCoach.coach(step)
    }

    /**
     * Records a new level for the skill of a step on the profile's learning path, keeping its years, and returns the
     * path with each step's state brought up to date.
     */
    fun recordLevel(profileId: Long, skillId: Int, level: Int): LearningPath {
        val profile = updateProfile(profileId) { stored ->
            val current = stored.withCurrentPath()
            if (goalOf(current) == null) throw ValidationException("Choose a goal before recording progress")
            if (current.path.none { it.skillId == skillId && it.state != StepState.DROPPED }) {
                throw ValidationException("Skill $skillId is not a step on the learning path")
            }
            requireInGraph(skillId)
            requireLevel(level)
            current.withSkill(ProfileSkill(skillId, level, current.yearsOf(skillId)))
        }
        return learningPathOf(checkNotNull(goalOf(profile)), profile.path)
    }

    private fun Profile.withSkill(skill: ProfileSkill): Profile =
        copy(skills = skills.filterNot { it.skillId == skill.skillId } + skill).withStepStates()

    /**
     * Asks Claude to re-rank the open steps of the profile's learning path to suit the person's background, and stores
     * the new order. If Claude fails or proposes an invalid order, the path keeps its order and the notice says why.
     */
    suspend fun reRankPath(profileId: Long): PathReRanking {
        val path = learningPath(profileId) ?: throw ValidationException("Choose a goal before re-ranking the learning path")
        if (path.openSteps.size < 2) {
            throw ValidationException("Re-ranking needs at least two open steps on the learning path")
        }
        val result = pathReRanker.reRank(getProfile(profileId), path)
        if (result is LlmResult.Failed) return path.keptWith(result.failure.reason.replaceFirstChar { it.uppercase() })
        val steps = (result as LlmResult.Answer).value
        // The call takes seconds: check again, so a level or goal changed meanwhile is neither lost nor re-ranked blindly.
        var changed: LearningPath? = null
        val profile = updateProfile(profileId) { stored ->
            val current = stored.withCurrentPath()
            val goal = goalOf(current)
            if (goal == path.goal && current.path == path.steps) return@updateProfile current.copy(path = steps)
            changed = goal?.let { learningPathOf(it, current.path) } ?: path
            current
        }
        changed?.let { return it.keptWith("The learning path changed while Claude was answering") }
        return PathReRanking(ReRankSource.LLM, learningPathOf(path.goal, profile.path))
    }

    private fun LearningPath.keptWith(reason: String) =
        PathReRanking(ReRankSource.FALLBACK, this, notice = "$reason. The path keeps its order.")

    private fun Profile.withStepStates(): Profile = copy(path = path.withStatesFor(this))

    private fun Profile.withCurrentPath(): Profile {
        val goal = goalOf(this) ?: return this
        val built = if (path.isEmpty()) copy(path = buildPath(analyzeGaps(this, goal).gaps, graph)) else this
        return built.withStepStates()
    }

    private fun Profile.requireOpenStep(skillId: Int) {
        if (goalOf(this) == null || path.none { it.skillId == skillId && it.state == StepState.OPEN }) {
            throw ValidationException("Skill $skillId is not an open step on the learning path")
        }
    }

    private fun updateProfile(id: Long, change: (Profile) -> Profile): Profile =
        profiles.update(id, change) ?: throw NotFoundException("Profile $id not found")

    private fun goalOf(profile: Profile): Goal? = profile.freeTextGoal ?: profile.goalId?.let { catalog[it] }

    private fun requireInGraph(skillId: Int) {
        if (skillId !in graph) throw ValidationException("Skill $skillId is not in the skill graph")
    }

    private fun requireLevel(level: Int) {
        if (level !in MIN_LEVEL..MAX_LEVEL) throw ValidationException("Level must be between $MIN_LEVEL and $MAX_LEVEL, got $level")
    }

    private fun requireYears(years: Int) {
        if (years < 0) throw ValidationException("Years cannot be negative, got $years")
    }
}
