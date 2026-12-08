package beyond

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Skill(val id: Int, val name: String, @SerialName("parent_id") val parentId: Int? = null)

/** The fixed set of skills from the kit's skills.json, with their parent hierarchy. */
class SkillGraph(val skills: List<Skill>) {
    private val byId = skills.associateBy { it.id }

    operator fun get(id: Int): Skill? = byId[id]
    operator fun contains(id: Int): Boolean = id in byId

    /** The skill's parent, its parent's parent and so on, nearest first. */
    fun ancestorsOf(id: Int): List<Int> =
        generateSequence(byId[id]?.parentId) { byId[it]?.parentId }.takeWhile { it in byId }.toList()

    companion object {
        fun load(): SkillGraph {
            val text = SkillGraph::class.java.getResource("/skills.json")?.readText()
                ?: error("skills.json is missing from the classpath")
            return SkillGraph(Json.decodeFromString<List<Skill>>(text))
        }
    }
}
