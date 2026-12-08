package beyond

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class StudyPlan(val review: String, val practice: String, val check: String)

@Serializable
enum class CoachingSource {
    @SerialName("llm") LLM,
    @SerialName("fallback") FALLBACK,
}

@Serializable
data class StepCoaching(val step: Step, val plan: StudyPlan, val source: CoachingSource, val notice: String? = null)

/** Provides a short study plan for one step on the learning path. */
internal class StepCoach(private val llm: GuardedLlm, private val graph: SkillGraph) {
    suspend fun coach(step: Step): StepCoaching {
        val skill = graph[step.skillId] ?: throw NotFoundException("Skill ${step.skillId} is not in the skill graph")
        val parent = skill.parentId?.let { graph[it] }
        val prompt = LlmPrompt(
            system = """
                Write a short study plan for a software developer raising their level in one skill.
                Use only the named skill and its parent as study subjects. When a parent is given, use it as foundation.
                Keep every instruction relevant to the given level change.
                Levels are 0 (None), 1 (Beginner), 2 (Intermediate), 3 (Advanced), 4 (Expert).
                Suggest what to review, one concrete practice exercise, and how to check the result against the target level.
                Return only a JSON object with three plain-text strings: "review", "practice", and "check".
                Use one concise instruction per field. Aim for 240 characters or fewer and never exceed $MAX_INSTRUCTION_LENGTH characters in any field.
            """.trimIndent(),
            user = """
                Skill: ${skill.name}
                Parent skill: ${parent?.name ?: "None"}
                Level change: ${step.fromLevel} → ${step.targetLevel}
            """.trimIndent(),
            maxTokens = 512,
        )
        val result = llm.askJson(prompt, StudyPlan.serializer()) { plan ->
            listOf("review" to plan.review, "practice" to plan.practice, "check" to plan.check)
                .mapNotNull { (name, instruction) ->
                    if (instruction.isBlank() || instruction.length > MAX_INSTRUCTION_LENGTH) {
                        "$name must contain 1–$MAX_INSTRUCTION_LENGTH characters of instruction"
                    } else null
                }
        }
        return when (result) {
            is LlmResult.Answer -> StepCoaching(step, result.value, CoachingSource.LLM)
            is LlmResult.Failed -> StepCoaching(
                step, fallbackPlan(step, skill, parent), CoachingSource.FALLBACK,
                notice = "${result.failure.reason.replaceFirstChar { it.uppercase() }}. The template study plan is shown below.",
            )
        }
    }

    private fun fallbackPlan(step: Step, skill: Skill, parent: Skill?): StudyPlan {
        val name = skill.name
        val foundation = if (parent == null) "" else "Revisit the related basics in ${parent.name}. "
        return StudyPlan(
            review = "${foundation}Review the core concepts of $name and pick one you need to strengthen.",
            practice = "Pick a small task that uses the concept in $name. Work through an example, then repeat it with a different input or requirement.",
            check = "Redo the task independently and explain your choices. Compare what you can do with the expectations for level ${step.targetLevel}.",
        )
    }

    private companion object {
        const val MAX_INSTRUCTION_LENGTH = 480
    }
}
