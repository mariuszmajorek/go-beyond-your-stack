package beyond

import org.jetbrains.exposed.v1.jdbc.Query
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.dao.id.LongIdTable
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update

private object Profiles : LongIdTable("profiles") {
    val name = text("name")
    val totalYears = integer("total_years").nullable()
    val goalId = text("goal_id").nullable()
}

private object ProfileSkills : Table("profile_skills") {
    val profileId = reference("profile_id", Profiles, onDelete = ReferenceOption.CASCADE)
    val skillId = integer("skill_id")
    val level = short("level")
    val years = integer("years")
    val position = integer("position")
    override val primaryKey = PrimaryKey(profileId, skillId)
}

private object ProfileGapOverrides : Table("profile_gap_overrides") {
    val profileId = reference("profile_id", Profiles, onDelete = ReferenceOption.CASCADE)
    val skillId = integer("skill_id")
    val kind = text("kind")
    val targetLevel = short("target_level").nullable()
    val position = integer("position")
    override val primaryKey = PrimaryKey(profileId, skillId)
}

/** Postgres adapter for the ProfileRepository port. The schema is owned by Flyway migrations. */
class PostgresProfileRepository(private val db: Database) : ProfileRepository {
    override fun all(): List<Profile> = transaction(db) {
        val skillsByProfile = ProfileSkills.selectAll().inOrder()
            .groupBy({ it[ProfileSkills.profileId].value }, ::toSkill)
        val overridesByProfile = ProfileGapOverrides.selectAll().orderBy(ProfileGapOverrides.position to SortOrder.ASC)
            .groupBy({ it[ProfileGapOverrides.profileId].value }, ::toOverride)
        Profiles.selectAll().orderBy(Profiles.id to SortOrder.ASC).map { row ->
            val id = row[Profiles.id].value
            row.toProfile(skillsByProfile[id].orEmpty(), overridesByProfile[id].orEmpty())
        }
    }

    override fun find(id: Long): Profile? = transaction(db) {
        val row = Profiles.selectAll().where { Profiles.id eq id }.singleOrNull() ?: return@transaction null
        row.toProfile(
            ProfileSkills.selectAll().where { ProfileSkills.profileId eq id }.inOrder().map(::toSkill),
            ProfileGapOverrides.selectAll().where { ProfileGapOverrides.profileId eq id }
                .orderBy(ProfileGapOverrides.position to SortOrder.ASC).map(::toOverride),
        )
    }

    override fun create(name: String): Profile = transaction(db) {
        val id = Profiles.insertAndGetId { it[Profiles.name] = name }.value
        Profile(id, name)
    }

    override fun save(profile: Profile) {
        transaction(db) {
            Profiles.update({ Profiles.id eq profile.id }) {
                it[name] = profile.name
                it[totalYears] = profile.totalYears
                it[goalId] = profile.goalId
            }
            ProfileSkills.deleteWhere { ProfileSkills.profileId eq profile.id }
            ProfileSkills.batchInsert(profile.skills.withIndex()) { (index, skill) ->
                this[ProfileSkills.profileId] = profile.id
                this[ProfileSkills.skillId] = skill.skillId
                this[ProfileSkills.level] = skill.level.toShort()
                this[ProfileSkills.years] = skill.years
                this[ProfileSkills.position] = index
            }
            ProfileGapOverrides.deleteWhere { ProfileGapOverrides.profileId eq profile.id }
            ProfileGapOverrides.batchInsert(profile.gapOverrides.withIndex()) { (index, override) ->
                this[ProfileGapOverrides.profileId] = profile.id
                this[ProfileGapOverrides.skillId] = override.skillId
                this[ProfileGapOverrides.position] = index
                when (override) {
                    is GapOverride.Added -> {
                        this[ProfileGapOverrides.kind] = ADDED
                        this[ProfileGapOverrides.targetLevel] = override.targetLevel.toShort()
                    }
                    is GapOverride.Removed -> {
                        this[ProfileGapOverrides.kind] = REMOVED
                        this[ProfileGapOverrides.targetLevel] = null
                    }
                }
            }
        }
    }

    private fun Query.inOrder() = orderBy(ProfileSkills.position to SortOrder.ASC)

    private fun ResultRow.toProfile(skills: List<ProfileSkill>, gapOverrides: List<GapOverride>) = Profile(
        this[Profiles.id].value, this[Profiles.name], this[Profiles.totalYears], skills, this[Profiles.goalId], gapOverrides,
    )

    private fun toSkill(row: ResultRow) =
        ProfileSkill(row[ProfileSkills.skillId], row[ProfileSkills.level].toInt(), row[ProfileSkills.years])

    private fun toOverride(row: ResultRow): GapOverride {
        val skillId = row[ProfileGapOverrides.skillId]
        return when (val kind = row[ProfileGapOverrides.kind]) {
            ADDED -> GapOverride.Added(skillId, checkNotNull(row[ProfileGapOverrides.targetLevel]).toInt())
            REMOVED -> GapOverride.Removed(skillId)
            else -> error("Unknown gap override kind $kind for skill $skillId")
        }
    }

    private companion object {
        const val ADDED = "added"
        const val REMOVED = "removed"
    }
}
