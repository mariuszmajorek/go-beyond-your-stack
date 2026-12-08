package beyond

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The fixed JSON shape Claude must answer with for a free-text goal. */
@Serializable
private data class ProposedGoal(val name: String, val requirements: List<Requirement>)

@Serializable
enum class InterpretationSource {
    /** Claude mapped the text onto the skill graph. */
    @SerialName("llm") LLM,

    /** Claude failed, so the nearest catalog goal stands in; [GoalInterpretation.notice] says why. */
    @SerialName("fallback") FALLBACK,
}

/** A goal proposal for the person to review before applying it. */
@Serializable
data class GoalInterpretation(
    val text: String,
    val source: InterpretationSource,
    val goal: Goal,
    val notice: String? = null,
)

/** Maps a free-text goal onto skills from the skill graph with Claude (ADR 0001). */
class GoalInterpreter(private val llm: GuardedLlm, private val graph: SkillGraph, private val catalog: GoalCatalog) {
    suspend fun interpret(text: String): GoalInterpretation {
        val result = llm.askJson(prompt(text), ProposedGoal.serializer()) { proposed ->
            graph.problemsWithGoal(proposed.requirements) +
                listOfNotNull("no skills proposed".takeIf { proposed.requirements.isEmpty() })
        }
        return when (result) {
            is LlmResult.Answer -> GoalInterpretation(text, InterpretationSource.LLM, freeTextGoal(result.value.name.ifBlank { text }, result.value.requirements))
            is LlmResult.Failed -> GoalInterpretation(
                text, InterpretationSource.FALLBACK, nearestCatalogGoal(text),
                notice = "${result.failure.reason.replaceFirstChar { it.uppercase() }}. " +
                    "The nearest catalog goal is shown instead.",
            )
        }
    }

    /**
     * The catalog goal sharing the most words with [text], counting the goal's name and its skills' names.
     * Ties, and text sharing no word with any goal, go to the earlier goal in the catalog.
     */
    private fun nearestCatalogGoal(text: String): Goal {
        val wanted = words(text)
        return catalog.goals.maxBy { goal ->
            val vocabulary = words(goal.name) + goal.requirements.flatMap { words(graph[it.skillId]?.name.orEmpty()) }
            wanted.count { it in vocabulary }
        }
    }

    private fun prompt(text: String) = LlmPrompt(system = systemPrompt, user = "Goal: $text")

    private val systemPrompt: String by lazy {
        val skills = graph.skills.sortedBy { it.id }.joinToString("\n") { skill ->
            val parent = skill.parentId?.let { graph[it]?.name }
            if (parent == null) "${skill.id}: ${skill.name}" else "${skill.id}: ${skill.name} (under ${parent})"
        }
        """
        You help a software developer plan their learning. They describe a goal in their own words: a role, a project
        or a new stack. Map it onto the skills it requires, chosen only from the skill graph below, each with the
        target level the goal needs.

        Levels: 1 Beginner, 2 Intermediate, 3 Advanced, 4 Expert.

        Pick the 4 to 10 skills that matter most for the goal. Use only IDs from the list; never invent one.
        Answer with JSON only, no prose and no code fence, in exactly this shape:
        {"name": "<short name for the goal>", "requirements": [{"skillId": <id>, "targetLevel": <1-4>}]}

        Skill graph (id: name):
        $skills
        """.trimIndent()
    }
}

/** A goal the person described in their own words and applied after review. */
fun freeTextGoal(name: String, requirements: List<Requirement>) =
    Goal(id = FREE_TEXT_GOAL_ID, name = name, kind = GoalKind.FREE_TEXT, requirements = requirements)

const val FREE_TEXT_GOAL_ID = "free-text"

/** Problems that keep [requirements] from being a goal: unknown skills, target levels outside 1–4, repeats. */
fun SkillGraph.problemsWithGoal(requirements: List<Requirement>): List<String> =
    problemsWith(requirements.map { SkillLevel(it.skillId, it.targetLevel) }, TARGET_LEVELS)

private val wordPattern = Regex("[\\p{L}\\p{N}+#.]+")
private val fillerWords = setOf("a", "an", "the", "to", "in", "of", "and", "for", "on", "with", "i", "my", "want", "be", "become", "learn", "build", "using")

private fun words(text: String): Set<String> =
    wordPattern.findAll(text.lowercase()).map { it.value.trim('.') }.filter { it.isNotEmpty() && it !in fillerWords }.toSet()
