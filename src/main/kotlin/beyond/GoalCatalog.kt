package beyond

import kotlinx.serialization.json.Json

/** The curated goals that ship with the app (ADR 0001). */
class GoalCatalog(val goals: List<Goal>, graph: SkillGraph) {
    private val byId = goals.associateBy { it.id }

    init {
        require(byId.size == goals.size) { "Goal IDs must be unique in the goal catalog" }
        for (goal in goals) {
            val unknown = goal.requirements.map { it.skillId }.filterNot { it in graph }
            require(unknown.isEmpty()) { "Goal ${goal.id} names skill IDs absent from the skill graph: ${unknown.joinToString()}" }
            val badTargets = goal.requirements.filterNot { it.targetLevel in TARGET_LEVELS }
            require(badTargets.isEmpty()) {
                "Goal ${goal.id} has target levels outside ${TARGET_LEVELS.first}–${TARGET_LEVELS.last} for skills ${badTargets.joinToString { "${it.skillId}" }}"
            }
        }
    }

    operator fun get(id: String): Goal? = byId[id]

    companion object {
        fun load(graph: SkillGraph): GoalCatalog {
            val text = GoalCatalog::class.java.getResource("/goals.json")?.readText()
                ?: error("goals.json is missing from the classpath")
            return GoalCatalog(Json.decodeFromString<List<Goal>>(text), graph)
        }
    }
}
