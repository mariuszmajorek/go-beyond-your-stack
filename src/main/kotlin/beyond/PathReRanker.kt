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

/** Reorders a learning path's open steps to suit the person's background with Claude, never putting a child before its parent (D6). */
class PathReRanker(private val llm: GuardedLlm, private val graph: SkillGraph) {
    /**
     * [steps] in a new order, or the reason the order is kept. Only open steps move: they take each other's places,
     * and done and dropped steps stay where they are.
     */
    suspend fun reRank(profile: Profile, goal: Goal, steps: List<Step>): LlmResult<List<Step>> {
        val open = steps.filter { it.state == StepState.OPEN }
        return when (val result = llm.askJson(prompt(profile, goal, open), ProposedOrder.serializer()) { problemsWith(it.order, open) }) {
            is LlmResult.Failed -> result
            is LlmResult.Answer -> {
                val reordered = result.value.order.map { id -> open.first { it.skillId == id } }.iterator()
                LlmResult.Answer(steps.map { if (it.state == StepState.OPEN) reordered.next() else it })
            }
        }
    }

    /**
     * Problems that keep [order] from being the open steps' new order: it must be a permutation of their skill IDs,
     * and every step must come after the steps for its ancestors in the skill graph.
     */
    private fun problemsWith(order: List<Int>, open: List<Step>): List<String> = buildList {
        val openIds = open.map { it.skillId }
        val missing = openIds.filterNot { it in order }
        if (missing.isNotEmpty()) add("steps missing: ${missing.joinToString()}")
        val extra = order.filterNot { it in openIds }.distinct()
        if (extra.isNotEmpty()) add("steps not open on the path: ${extra.joinToString()}")
        val repeated = order.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        if (repeated.isNotEmpty()) add("steps listed more than once: ${repeated.joinToString()}")
        if (isNotEmpty()) return@buildList
        for ((index, skillId) in order.withIndex()) {
            for (ancestor in graph.ancestorsOf(skillId).filter { it in openIds && order.indexOf(it) > index }) {
                add("${nameOf(skillId)} ($skillId) before its parent ${nameOf(ancestor)} ($ancestor)")
            }
        }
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
