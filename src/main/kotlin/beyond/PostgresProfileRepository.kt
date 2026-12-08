package beyond

import java.sql.Connection.TRANSACTION_REPEATABLE_READ
import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.dao.id.LongIdTable
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.Query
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
    val freeTextGoalName = text("free_text_goal_name").nullable()
}

/** The required skills of a profile's free-text goal, in the order Claude proposed them. */
private object GoalRequirements : Table("profile_goal_requirements") {
    val profileId = reference("profile_id", Profiles, onDelete = ReferenceOption.CASCADE)
    val skillId = integer("skill_id")
    val targetLevel = short("target_level")
    val position = integer("position")
    override val primaryKey = PrimaryKey(profileId, skillId)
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

private object PathSteps : Table("path_steps") {
    val profileId = reference("profile_id", Profiles, onDelete = ReferenceOption.CASCADE)
    val skillId = integer("skill_id")
    val fromLevel = short("from_level")
    val targetLevel = short("target_level")
    val state = text("state")
    val position = integer("position")
    override val primaryKey = PrimaryKey(profileId, skillId)
}

private object StepEvidence : Table("step_evidence") {
    val profileId = reference("profile_id", Profiles, onDelete = ReferenceOption.CASCADE)
    val id = text("id")
    val skillId = integer("skill_id")
    val evidenceText = text("evidence_text")
    val proposedLevel = short("proposed_level").nullable()
    val reason = text("reason").nullable()
    val notice = text("notice").nullable()
    val accepted = bool("accepted").nullable()
    val selfReportedLevel = short("self_reported_level").nullable()
    val capstoneGoalId = text("capstone_goal_id").nullable()
    val capstoneEvidenceId = text("capstone_evidence_id").nullable()
    val position = integer("position")
    override val primaryKey = PrimaryKey(profileId, id)
}

/** Postgres adapter for the ProfileRepository port. The schema is owned by Flyway migrations. */
class PostgresProfileRepository(private val db: Database) : ProfileRepository {
    override fun all(): List<Profile> = transaction(db, transactionIsolation = TRANSACTION_REPEATABLE_READ) {
        val skillsByProfile = ProfileSkills.selectAll().byPosition(ProfileSkills.position)
            .groupBy({ it[ProfileSkills.profileId].value }, ::toSkill)
        val requirementsByProfile = GoalRequirements.selectAll().orderBy(GoalRequirements.position to SortOrder.ASC)
            .groupBy({ it[GoalRequirements.profileId].value }, ::toRequirement)
        val overridesByProfile = ProfileGapOverrides.selectAll().byPosition(ProfileGapOverrides.position)
            .groupBy({ it[ProfileGapOverrides.profileId].value }, ::toOverride)
        val stepsByProfile = PathSteps.selectAll().byPosition(PathSteps.position)
            .groupBy({ it[PathSteps.profileId].value }, ::toStep)
        val evidenceByProfile = StepEvidence.selectAll().byPosition(StepEvidence.position)
            .groupBy({ it[StepEvidence.profileId].value }, ::toEvidence)
        Profiles.selectAll().orderBy(Profiles.id to SortOrder.ASC).map { row ->
            val id = row[Profiles.id].value
            row.toProfile(
                skillsByProfile[id].orEmpty(), overridesByProfile[id].orEmpty(), stepsByProfile[id].orEmpty(),
                requirementsByProfile[id].orEmpty(), evidenceByProfile[id].orEmpty(),
            )
        }
    }

    override fun find(id: Long): Profile? = transaction(db, transactionIsolation = TRANSACTION_REPEATABLE_READ) { load(id) }

    override fun update(id: Long, change: (Profile) -> Profile): Profile? = transaction(db) {
        val stored = load(id, lock = true) ?: return@transaction null
        val updated = change(stored)
        if (updated != stored) saveProfile(updated, writeEvidence = updated.evidence != stored.evidence)
        updated
    }

    private fun load(id: Long, lock: Boolean = false): Profile? {
        val query = Profiles.selectAll().where { Profiles.id eq id }
        val row = (if (lock) query.forUpdate() else query).singleOrNull() ?: return null
        return row.toProfile(
            skills = ProfileSkills.selectAll().where { ProfileSkills.profileId eq id }
                .byPosition(ProfileSkills.position).map(::toSkill),
            gapOverrides = ProfileGapOverrides.selectAll().where { ProfileGapOverrides.profileId eq id }
                .byPosition(ProfileGapOverrides.position).map(::toOverride),
            path = PathSteps.selectAll().where { PathSteps.profileId eq id }
                .byPosition(PathSteps.position).map(::toStep),
            goalRequirements = GoalRequirements.selectAll().where { GoalRequirements.profileId eq id }
                .byPosition(GoalRequirements.position).map(::toRequirement),
            evidence = StepEvidence.selectAll().where { StepEvidence.profileId eq id }
                .byPosition(StepEvidence.position).map(::toEvidence),
        )
    }

    override fun create(name: String): Profile = transaction(db) {
        val id = Profiles.insertAndGetId { it[Profiles.name] = name }.value
        Profile(id, name)
    }

    override fun save(profile: Profile) {
        transaction(db) { saveProfile(profile, writeEvidence = true) }
    }

    private fun saveProfile(profile: Profile, writeEvidence: Boolean) {
        Profiles.update({ Profiles.id eq profile.id }) {
            it[name] = profile.name
            it[totalYears] = profile.totalYears
            it[goalId] = profile.goalId
            it[freeTextGoalName] = profile.freeTextGoal?.name
        }
        ProfileSkills.deleteWhere { ProfileSkills.profileId eq profile.id }
        ProfileSkills.batchInsert(profile.skills.withIndex()) { (index, skill) ->
            this[ProfileSkills.profileId] = profile.id
            this[ProfileSkills.skillId] = skill.skillId
            this[ProfileSkills.level] = skill.level.toShort()
            this[ProfileSkills.years] = skill.years
            this[ProfileSkills.position] = index
        }
        GoalRequirements.deleteWhere { GoalRequirements.profileId eq profile.id }
        GoalRequirements.batchInsert(profile.freeTextGoal?.requirements.orEmpty().withIndex()) { (index, requirement) ->
            this[GoalRequirements.profileId] = profile.id
            this[GoalRequirements.skillId] = requirement.skillId
            this[GoalRequirements.targetLevel] = requirement.targetLevel.toShort()
            this[GoalRequirements.position] = index
        }
        PathSteps.deleteWhere { PathSteps.profileId eq profile.id }
        PathSteps.batchInsert(profile.path.withIndex()) { (index, step) ->
            this[PathSteps.profileId] = profile.id
            this[PathSteps.skillId] = step.skillId
            this[PathSteps.fromLevel] = step.fromLevel.toShort()
            this[PathSteps.targetLevel] = step.targetLevel.toShort()
            this[PathSteps.state] = step.state.name.lowercase()
            this[PathSteps.position] = index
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
        if (writeEvidence) {
            StepEvidence.deleteWhere { StepEvidence.profileId eq profile.id }
            StepEvidence.batchInsert(profile.evidence.withIndex()) { (index, evidence) ->
                this[StepEvidence.profileId] = profile.id
                this[StepEvidence.id] = evidence.id
                this[StepEvidence.skillId] = evidence.skillId
                this[StepEvidence.evidenceText] = evidence.text
                this[StepEvidence.proposedLevel] = evidence.proposedLevel?.toShort()
                this[StepEvidence.reason] = evidence.reason
                this[StepEvidence.notice] = evidence.notice
                this[StepEvidence.accepted] = evidence.accepted
                this[StepEvidence.selfReportedLevel] = evidence.selfReportedLevel?.toShort()
                this[StepEvidence.capstoneGoalId] = evidence.capstoneEvidence?.goalId
                this[StepEvidence.capstoneEvidenceId] = evidence.capstoneEvidence?.projectEvidenceId
                this[StepEvidence.position] = index
            }
        }
    }

    private fun Query.byPosition(position: Column<Int>) = orderBy(position to SortOrder.ASC)

    private fun ResultRow.toProfile(
        skills: List<ProfileSkill>,
        gapOverrides: List<GapOverride>,
        path: List<Step>,
        goalRequirements: List<Requirement>,
        evidence: List<Evidence>,
    ) = Profile(
        this[Profiles.id].value, this[Profiles.name], this[Profiles.totalYears], skills, this[Profiles.goalId],
        freeTextGoal = this[Profiles.freeTextGoalName]?.let { freeTextGoal(it, goalRequirements) },
        gapOverrides = gapOverrides, path = path, evidence = evidence,
    )

    private fun toRequirement(row: ResultRow) =
        Requirement(row[GoalRequirements.skillId], row[GoalRequirements.targetLevel].toInt())

    private fun toSkill(row: ResultRow) =
        ProfileSkill(row[ProfileSkills.skillId], row[ProfileSkills.level].toInt(), row[ProfileSkills.years])

    private fun toStep(row: ResultRow) = Step(
        row[PathSteps.skillId],
        row[PathSteps.fromLevel].toInt(),
        row[PathSteps.targetLevel].toInt(),
        StepState.valueOf(row[PathSteps.state].uppercase()),
    )

    private fun toEvidence(row: ResultRow) = Evidence(
        row[StepEvidence.id], row[StepEvidence.skillId], row[StepEvidence.evidenceText],
        row[StepEvidence.proposedLevel]?.toInt(), row[StepEvidence.reason], row[StepEvidence.notice],
        row[StepEvidence.accepted], row[StepEvidence.selfReportedLevel]?.toInt(),
        capstoneEvidence = row[StepEvidence.capstoneGoalId]?.let {
            CapstoneEvidenceRef(it, checkNotNull(row[StepEvidence.capstoneEvidenceId]))
        },
    )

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
