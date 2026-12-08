package beyond

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The fixed JSON shape Claude must answer with: the open steps' skill IDs in the proposed order. */
@Serializable
private data class ProposedOrder(val order: List<Int>)

@Serializable
enum class ReRankSource {
    /** Claude's order was valid and is now the path's order. */
    @SerialName("llm") LLM,

    /** Claude failed or proposed an invalid order, so the path keeps its order; [PathReRanking.notice] says why. */
    @SerialName("fallback") FALLBACK,
}

/** The learning path after a re-rank: in Claude's order, or in its earlier order with a notice. */
@Serializable
data class PathReRanking(val source: ReRankSource, val path: LearningPath, val notice: String? = null)

/** Re-ranks a learning path's open steps with Claude to suit the person's background, never putting a child before its parent (D6). */
class PathReRanker(private val llm: GuardedLlm, private val graph: SkillGraph) {
    /**
     * The path's steps in a new order, or why Claude gave none. Done and dropped steps come first, in their earlier
     * order, so every one of them that is a parent stays before its open children; the open steps follow in Claude's
     * order.
     */
    suspend fun reRank(profile: Profile, path: LearningPath): LlmResult<List<Step>> {
        val open = path.openSteps
        val settled = path.steps - open.toSet()
        val result = llm.askJson(prompt(profile, path.goal, open), ProposedOrder.serializer()) { proposed ->
            problemsWith(proposed.order, open).ifEmpty { problemsWith(settled + proposed.order.map { open.single(it) }) }
        }
        return when (result) {
            is LlmResult.Failed -> result
            is LlmResult.Answer -> LlmResult.Answer(settled + result.value.order.map { open.single(it) })
        }
    }

    private fun List<Step>.single(skillId: Int) = single { it.skillId == skillId }

    /** A step that is not dropped before a parent skill's step that is not dropped, as in "Kubernetes (5) before its parent Docker (4)". */
    private fun problemsWith(steps: List<Step>): List<String> {
        val order = steps.filter { it.state != StepState.DROPPED }.map { it.skillId }
        return order.withIndex().flatMap { (index, skillId) ->
            graph.ancestorsOf(skillId).filter { order.indexOf(it) > index }
                .map { "${nameOf(skillId)} ($skillId) before its parent ${nameOf(it)} ($it)" }
        }
    }

    /** Problems that keep [order] from being a permutation of the open steps' skill IDs. */
    private fun problemsWith(order: List<Int>, open: List<Step>): List<String> = buildList {
        val openIds = open.map { it.skillId }
        val missing = openIds.filterNot { it in order }
        if (missing.isNotEmpty()) add("steps missing: ${missing.joinToString()}")
        val extra = order.filterNot { it in openIds }.distinct()
        if (extra.isNotEmpty()) add("steps not open on the path: ${extra.joinToString()}")
        val repeated = order.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        if (repeated.isNotEmpty()) add("steps listed more than once: ${repeated.joinToString()}")
    }

    private fun prompt(profile: Profile, goal: Goal, open: List<Step>): LlmPrompt {
        val background = profile.skills.sortedBy { graph[it.skillId]?.name }.joinToString("\n") { skill ->
            "- ${nameOf(skill.skillId)}: level ${skill.level}, ${skill.years} years"
        }.ifEmpty { "- no skills recorded" }
        val stepLines = open.joinToString("\n") { step ->
            val parents = graph.ancestorsOf(step.skillId).filter { id -> open.any { it.skillId == id } }
            val after = if (parents.isEmpty()) "" else " (must come after ${parents.joinToString()})"
            "${step.skillId}: ${nameOf(step.skillId)}, level ${step.fromLevel} → ${step.targetLevel}$after"
        }
        val user = listOf(
            "Goal: ${goal.name}",
            "Total years of experience: ${profile.totalYears ?: "unknown"}",
            "Skills they have:",
            background,
            "",
            "Open steps (id: skill, level now → target level):",
            stepLines,
        ).joinToString("\n")
        return LlmPrompt(system = SYSTEM_PROMPT, user = user)
    }

    private fun nameOf(skillId: Int) = graph[skillId]?.name ?: "skill $skillId"

    private companion object {
        val SYSTEM_PROMPT = """
            You help a software developer plan their learning. Given their background and the open steps of their
            learning path, order the steps to suit them: for example, steps that build on skills they already have can
            come early, and steps that need a wholly new area can come later.

            Rules: list every open step exactly once, and no other IDs. A step marked "must come after" a skill must
            come after that skill's step.
            Levels: 0 None, 1 Beginner, 2 Intermediate, 3 Advanced, 4 Expert.
            Answer with JSON only, no prose and no code fence, in exactly this shape:
            {"order": [<step id>, ...]}
        """.trimIndent()
    }
}
