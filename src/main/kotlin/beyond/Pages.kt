package beyond

import io.ktor.http.Cookie
import io.ktor.http.HttpMethod
import io.ktor.http.Parameters
import io.ktor.http.encodeURLParameter
import io.ktor.http.formUrlEncode
import io.ktor.server.html.respondHtml
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.HTMLTag
import kotlinx.html.InputType
import kotlinx.html.TD
import kotlinx.html.TR
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.footer
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.head
import kotlinx.html.header
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.main
import kotlinx.html.meta
import kotlinx.html.nav
import kotlinx.html.ol
import kotlinx.html.optGroup
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.progress
import kotlinx.html.script
import kotlinx.html.section
import kotlinx.html.select
import kotlinx.html.span
import kotlinx.html.strong
import kotlinx.html.style
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.textArea
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import kotlinx.html.ul
import kotlinx.html.unsafe

/** Human-readable meaning of each level, shown wherever a level is picked. */
val LEVEL_NAMES = listOf("0 – None", "1 – Beginner", "2 – Intermediate", "3 – Advanced", "4 – Expert")

private val GoalKind.label: String
    get() = when (this) {
        GoalKind.ROLE -> "Role"
        GoalKind.PROJECT -> "Project"
        GoalKind.NEW_STACK -> "New stack"
        GoalKind.FREE_TEXT -> "Your own words"
    }

/** What a button or link that calls Claude says while the request is in progress (see [PENDING_SCRIPT]). */
private const val ASKING_CLAUDE = "Asking Claude…"

/** Server-rendered pages. Path changes show their result immediately; other forms redirect. */
fun Route.pageRoutes(service: LearningService) {
    get("/") {
        val profiles = service.listProfiles()
        call.respondPage("Profiles", call.error()) {
            div("page-heading home-heading") {
                h1 { +"Your learning workspace" }
                p { +"Build a learning path around the skills you have and the goal you want to reach." }
            }
            div("workspace-grid") {
                section("card") {
                    h2 { +"Profiles" }
                    if (profiles.isEmpty()) {
                        emptyState("No profiles yet.", "#profile-name", "Create your first profile")
                    } else {
                        p("hint") { +"Open a profile to continue your learning path." }
                        ul("profile-list") {
                            for (profile in profiles) li {
                                a("/profiles/${profile.id}") {
                                    span("avatar") {
                                        attributes["aria-hidden"] = "true"
                                        +profile.name.trim().split(Regex("\\s+")).filter(String::isNotEmpty).take(2)
                                            .joinToString("") { it.substring(0, it.offsetByCodePoints(0, 1)).uppercase() }
                                    }
                                    span("profile-name") { +profile.name }
                                    span("arrow") { attributes["aria-hidden"] = "true"; +"→" }
                                }
                            }
                        }
                    }
                }
                section("card create-profile") {
                    h2 { +"Create a profile" }
                    p("hint") { +"Start with a name. You can add your skills and choose a goal next." }
                    form("/profiles", method = FormMethod.post) {
                        field("Name", grow = true) {
                            input(InputType.text, name = "name") {
                                id = "profile-name"; placeholder = "Your name or role"; required = true
                            }
                        }
                        primaryButton("Create profile")
                    }
                }
            }
        }
    }

    post("/theme") {
        val form = call.receiveParameters()
        val theme = Theme.parse(form["theme"])
        call.response.cookies.append(
            Cookie(
                THEME_COOKIE, theme.value, maxAge = THEME_COOKIE_MAX_AGE, path = "/", httpOnly = true,
                extensions = mapOf("SameSite" to "Lax"),
            ),
        )
        call.respondRedirect(safeReturnPath(form["back"]))
    }

    post("/profiles") {
        val name = call.receiveParameters()["name"].orEmpty()
        call.formAction("/") { "/profiles/${service.createProfile(name).id}" }
    }

    get("/profiles/{id}") {
        val profile = service.getProfile(call.profileId())
        call.profilePage(service.graph, profile, service.gapAnalysis(profile.id))
    }

    post("/profiles/{id}/total-years") {
        val id = call.profileId()
        val raw = call.receiveParameters()["totalYears"].orEmpty().trim()
        call.formAction("/profiles/$id") {
            service.setTotalYears(id, if (raw.isEmpty()) null else raw.toIntOrNull() ?: invalid("Total years must be a number"))
            "/profiles/$id"
        }
    }

    post("/profiles/{id}/skills") {
        val id = call.profileId()
        val form = call.receiveParameters()
        call.formAction("/profiles/$id") {
            service.setSkill(id, form.skillId(), form.int("level"), form.int("years"))
            "/profiles/$id"
        }
    }

    get("/profiles/{id}/goals") {
        val profile = service.getProfile(call.profileId())
        call.goalPickerPage(service.graph, service.catalog, profile)
    }

    get("/profiles/{id}/goals/interpret") {
        val profile = service.getProfile(call.profileId())
        val text = call.request.queryParameters["text"].orEmpty()
        val interpretation = try {
            service.interpretGoal(text)
        } catch (e: ValidationException) {
            return@get call.respondRedirect("/profiles/${profile.id}/goals?error=${e.message.orEmpty().encodeURLParameter()}")
        }
        call.goalProposalPage(service.graph, profile, interpretation)
    }

    post("/profiles/{id}/free-text-goal") {
        val id = call.profileId()
        val form = call.receiveParameters()
        call.pathChangeAction("/profiles/$id/goals", service.graph) {
            val requirements = form.getAll("skill").orEmpty().map { raw ->
                val skillId = raw.toIntOrNull() ?: invalid("Skill id must be a number, got $raw")
                Requirement(skillId, form.int("level-$skillId"))
            }
            service.applyFreeTextGoal(id, form["name"].orEmpty(), requirements)
        }
    }

    post("/profiles/{id}/goal") {
        val id = call.profileId()
        val goalId = call.receiveParameters()["goalId"].orEmpty()
        call.pathChangeAction("/profiles/$id/goals", service.graph) {
            service.chooseGoal(id, goalId)
        }
    }

    post("/profiles/{id}/added-gaps") {
        val id = call.profileId()
        val form = call.receiveParameters()
        call.pathChangeAction("/profiles/$id", service.graph) {
            service.addGap(id, form.skillId(), form.int("targetLevel", label = "Target level"))
        }
    }

    post("/profiles/{id}/removed-gaps/{skillId}") {
        val id = call.profileId()
        call.pathChangeAction("/profiles/$id", service.graph) {
            service.removeGap(id, call.skillId())
        }
    }

    post("/profiles/{id}/gap-overrides/{skillId}/undo") {
        val id = call.profileId()
        call.pathChangeAction("/profiles/$id", service.graph) {
            service.undoGapOverride(id, call.skillId())
        }
    }

    get("/profiles/{id}/path") {
        val profile = service.getProfile(call.profileId())
        call.pathPage(service.graph, profile, service.learningPath(profile.id), notice = call.request.queryParameters["notice"])
    }

    post("/profiles/{id}/path/re-rank") {
        val id = call.profileId()
        call.formAction("/profiles/$id/path") {
            val reRanking = service.reRankPath(id)
            when (reRanking.source) {
                ReRankSource.LLM -> "/profiles/$id/path"
                ReRankSource.FALLBACK -> "/profiles/$id/path?notice=${reRanking.notice.orEmpty().encodeURLParameter()}"
            }
        }
    }

    get("/profiles/{id}/path/steps/{skillId}/coach") {
        val profile = service.getProfile(call.profileId())
        val coaching = service.coachStep(profile.id, call.skillId())
        call.studyPlanPage(service.graph, profile, coaching)
    }

    post("/profiles/{id}/path/steps/{skillId}/level") {
        val id = call.profileId()
        val form = call.receiveParameters()
        call.formAction("/profiles/$id/path") {
            val skillId = call.skillId()
            service.recordLevel(id, skillId, form.int("level"))
            "/profiles/$id/path#step-$skillId"
        }
    }

    post("/profiles/{id}/path/steps/{skillId}/evidence") {
        val id = call.profileId()
        val form = call.receiveParameters()
        call.formAction("/profiles/$id/path") {
            val skillId = call.skillId()
            service.submitEvidence(id, skillId, form["text"].orEmpty())
            "/profiles/$id/path#step-$skillId"
        }
    }

    post("/profiles/{id}/path/capstone/evidence") {
        val id = call.profileId()
        val form = call.receiveParameters()
        call.formAction("/profiles/$id/path") {
            val assessments = service.submitCapstoneEvidence(id, form["text"].orEmpty())
            val project = checkNotNull(assessments.first().capstoneEvidence)
            "/profiles/$id/path#capstone-${project.projectEvidenceId}"
        }
    }

    post("/profiles/{id}/path/steps/{skillId}/evidence/{evidenceId}/confirm") {
        val id = call.profileId()
        val form = call.receiveParameters()
        call.formAction("/profiles/$id/path") {
            val skillId = call.skillId()
            val accepted = form["accepted"]?.let { it.toBooleanStrictOrNull() ?: invalid("Choose Accept or Reject") }
            val level = form["selfReportedLevel"]?.let { form.int("selfReportedLevel", label = "Level") }
            val reviewed = service.confirmEvidence(id, skillId, call.evidenceId(), accepted, level)
            val anchor = reviewed.capstoneEvidence?.let { "capstone-${it.projectEvidenceId}" } ?: "step-$skillId"
            "/profiles/$id/path#$anchor"
        }
    }

    post("/profiles/{id}/skills/{skillId}/delete") {
        val id = call.profileId()
        call.formAction("/profiles/$id") {
            service.removeSkill(id, call.skillId())
            "/profiles/$id"
        }
    }
}

private const val THEME_COOKIE_MAX_AGE = 365 * 24 * 60 * 60

/** [raw] if it is a path on this site, so the theme form can't redirect elsewhere; otherwise the home page. */
private fun safeReturnPath(raw: String?): String =
    raw?.takeIf { it.startsWith("/") && !it.startsWith("//") && !it.startsWith("/\\") && it.none(Char::isISOControl) }
        ?: "/"

private fun invalid(message: String): Nothing = throw ValidationException(message)

private fun Parameters.int(name: String, label: String = name.replaceFirstChar { it.uppercase() }): Int =
    this[name]?.trim()?.toIntOrNull() ?: invalid("$label must be a number")

private fun Parameters.skillId(): Int = this["skillId"]?.toIntOrNull() ?: invalid("Pick a skill from the skill graph")

private fun RoutingCall.error(): String? = request.queryParameters["error"]

/** Runs a form action and redirects to its returned path, if any. Validation errors redirect back to [onError]. */
private suspend fun RoutingCall.formAction(onError: String, action: suspend () -> String?) {
    val target = try {
        action()
    } catch (e: ValidationException) {
        "$onError?error=${e.message.orEmpty().encodeURLParameter()}"
    }
    if (target != null) respondRedirect(target)
}

private suspend fun RoutingCall.pathChangeAction(onError: String, graph: SkillGraph, action: () -> PathChange) =
    formAction(onError) {
        val change = action()
        if (change.path == null) return@formAction "/profiles/${change.profile.id}"
        pathPage(graph, change.profile, change.path, diff = change.diff)
        null
    }

/** The pages a profile's header links to; the current one is marked. */
private enum class Section(val label: String, val suffix: String) {
    PROFILE("Profile", ""), GOAL("Goal", "/goals"), PATH("Learning path", "/path"),
}

private suspend fun RoutingCall.profilePage(graph: SkillGraph, profile: Profile, analysis: GapAnalysis?) =
    respondPage(profile.name, error(), profile, Section.PROFILE) {
        div("page-heading") {
            h1 { +profile.name }
            p { +"Keep your experience and skills up to date to track progress toward your goal." }
        }
        section("card") {
            h2 { +"Experience" }
            form("/profiles/${profile.id}/total-years", method = FormMethod.post, classes = "form-row") {
                field("Total years of experience") {
                    input(InputType.number, name = "totalYears") {
                        min = "0"; value = profile.totalYears?.toString().orEmpty()
                    }
                }
                secondaryButton("Save")
            }
        }

        section("card") {
            h2 { +"Goal" }
            if (analysis == null) noGoal(profile)
            else gapAnalysisSection(graph, profile, analysis)
        }

        section("card") {
            h2 { +"Skills" }
            if (profile.skills.isEmpty()) emptyState("No skills yet.", "#add-skill", "Add your first skill")
            else profileSkillTable(graph, profile)

            h3 { +"Add a skill" }
            form("/profiles/${profile.id}/skills", method = FormMethod.post, classes = "form-row") {
                field("Skill", grow = true) { skillSelect(graph, id = "add-skill") }
                field("Level") { levelSelect(2) }
                field("Years") { input(InputType.number, name = "years") { min = "0"; value = "1" } }
                primaryButton("Add skill")
            }
        }
    }

private fun FlowContent.profileSkillTable(graph: SkillGraph, profile: Profile) = table("stack") {
    thead { tr { th { +"Skill" }; th { +"Level" }; th { +"Years" }; th { span("visually-hidden") { +"Actions" } } } }
    tbody {
        for (skill in profile.skills.sortedBy { graph[it.skillId]?.name }) {
            val skillName = graph.label(skill.skillId)
            val formId = "edit-${skill.skillId}"
            tr {
                cell("Skill") {
                    +skillName
                    form("/profiles/${profile.id}/skills", method = FormMethod.post) {
                        id = formId
                        input(InputType.hidden, name = "skillId") { value = skill.skillId.toString() }
                    }
                }
                cell("Level") { levelSelect(skill.level, formId = formId, ariaLabel = "Level for $skillName") }
                cell("Years") {
                    input(InputType.number, name = "years") {
                        attributes["form"] = formId; min = "0"; value = skill.years.toString()
                        attributes["aria-label"] = "Years with $skillName"
                    }
                }
                td("row-actions") {
                    button(type = ButtonType.submit) {
                        attributes["form"] = formId; attributes["aria-label"] = "Save $skillName"; +"Save"
                    }
                    form("/profiles/${profile.id}/skills/${skill.skillId}/delete", method = FormMethod.post, classes = "inline") {
                        button(type = ButtonType.submit, classes = "destructive") {
                            attributes["aria-label"] = "Remove $skillName"; +"Remove"
                        }
                    }
                }
            }
        }
    }
}

private fun FlowContent.noGoal(profile: Profile) =
    emptyState("No goal yet.", "/profiles/${profile.id}/goals", "Choose a goal")

private fun FlowContent.gapAnalysisSection(graph: SkillGraph, profile: Profile, analysis: GapAnalysis) {
    div("goal-heading") {
        strong { +analysis.goal.name }; span("kind") { +analysis.goal.kind.label }
    }
    div("actions") {
        a("/profiles/${profile.id}/path", classes = "button primary") { +"Open learning path" }
        a("/profiles/${profile.id}/goals", classes = "button") { +"Change goal" }
    }
    requiredSkillTable(graph, profile, "Gaps", analysis.gaps, canRemove = true) {
        emptyState("No gaps: every required skill is at its target level.", "#add-gap", "Add a gap")
    }
    requiredSkillTable(graph, profile, "Met", analysis.met, canRemove = false) {
        emptyState("None yet.", "/profiles/${profile.id}/path", "Work through your learning path")
    }
    if (analysis.removed.isNotEmpty()) {
        requiredSkillTable(graph, profile, "Removed by you", analysis.removed, canRemove = false) {}
    }

    val shown = (analysis.gaps + analysis.met + analysis.removed).map { it.skillId }.toSet()
    val dormant = profile.removedSkillIds - shown
    if (dormant.isNotEmpty()) {
        p { +"Also removed, applying if a later goal requires them:" }
        ul {
            for (skillId in dormant) li { +graph.label(skillId); +" "; undoButton(graph, profile.id, skillId) }
        }
    }

    h3 { +"Add a gap" }
    p("hint") { +"Any skill from the skill graph, with the level you want to reach. It stays when you change goal." }
    form("/profiles/${profile.id}/added-gaps", method = FormMethod.post, classes = "form-row") {
        field("Skill", grow = true) { skillSelect(graph, id = "add-gap") }
        field("Target level") { levelSelect(3, name = "targetLevel", levels = TARGET_LEVELS) }
        primaryButton("Add gap")
    }
}

/** Required skills in a table; a row the person overrode offers Undo, and with [canRemove] every row offers Remove. */
private fun FlowContent.requiredSkillTable(
    graph: SkillGraph,
    profile: Profile,
    heading: String,
    skills: List<RequiredSkill>,
    canRemove: Boolean,
    ifEmpty: FlowContent.() -> Unit,
) {
    h3 { +"$heading (${skills.size})" }
    if (skills.isEmpty()) {
        ifEmpty()
        return
    }
    table("stack") {
        thead {
            tr { th { +"Skill" }; th { +"Current level" }; th { +"Target level" }; th { span("visually-hidden") { +"Actions" } } }
        }
        for (skill in skills) {
            val overridden = profile.hasGapOverride(skill.skillId)
            val skillName = graph.label(skill.skillId)
            tr {
                cell("Skill") { span { +skillName; if (overridden) { +" "; span("kind") { +"overridden" } } } }
                cell("Current level") { +LEVEL_NAMES[skill.currentLevel] }
                cell("Target level") { +LEVEL_NAMES[skill.targetLevel] }
                td("row-actions") {
                    if (canRemove) {
                        form("/profiles/${profile.id}/removed-gaps/${skill.skillId}", method = FormMethod.post, classes = "inline") {
                            button(type = ButtonType.submit, classes = "destructive") {
                                attributes["aria-label"] = "Remove $skillName from gaps"; +"Remove"
                            }
                        }
                    }
                    if (overridden) undoButton(graph, profile.id, skill.skillId)
                }
            }
        }
    }
}

/** Undoes the profile's gap override for one skill, so the goal decides again. */
private fun FlowContent.undoButton(graph: SkillGraph, profileId: Long, skillId: Int) =
    form("/profiles/$profileId/gap-overrides/$skillId/undo", method = FormMethod.post, classes = "inline") {
        button(type = ButtonType.submit) { attributes["aria-label"] = "Undo change to ${graph.label(skillId)}"; +"Undo" }
    }

/** [notice] is the reason a re-rank kept the path's order, if one just did. */
private suspend fun RoutingCall.pathPage(
    graph: SkillGraph,
    profile: Profile,
    path: LearningPath?,
    diff: PathDiff? = null,
    notice: String? = null,
) = respondPage("Learning path", error(), profile, Section.PATH, here = "/profiles/${profile.id}/path") {
    div("page-heading") {
        h1 { +"Learning path" }
        if (path != null) {
            div("goal-heading") {
                strong { +path.goal.name }; span("kind") { +path.goal.kind.label }
            }
            p { +"Parent skills come first, followed by the smallest level gaps by default." }
            if (path.goal.capstone != null) p { a("#capstone") { +"Capstone project" } }
        }
    }
    if (path == null) {
        noGoal(profile)
        return@respondPage
    }
    if (diff != null) pathChangeSummary(graph, diff)
    notice?.let { fallbackNotice(it) }
    if (path.goalReached && path.steps.isNotEmpty()) {
        p("reached") { strong { +"Goal reached! " }; +"You have reached ${path.goal.name}." }
    }
    if (path.steps.none { it.state != StepState.DROPPED }) {
        p("empty") {
            +"No steps: every required skill is at its target level. "
            a("/profiles/${profile.id}#add-gap") { +"Add a gap" }
            +" or "
            a("/profiles/${profile.id}/goals") { +"choose another goal" }
            +"."
        }
    } else {
        pathSteps(graph, profile, path)
    }
    val dropped = path.steps.filter { it.state == StepState.DROPPED }
    if (dropped.isNotEmpty()) {
        h2 { +"Dropped steps" }
        ul("dropped") { for (step in dropped) li { stepLabel(graph, step) } }
    }
    path.goal.capstone?.let { capstone -> capstoneProject(graph, profile, path.goal.id, capstone) }
}

private fun FlowContent.capstoneProject(graph: SkillGraph, profile: Profile, goalId: String, capstone: Capstone) {
    section("card") {
        id = "capstone"
        h2 { +"Capstone project" }
        h3 { +capstone.title }
        p { +capstone.description }
        h3 { +"Rubric" }
        ul {
            for (item in capstone.rubric) li {
                strong { +graph.label(item.skillId) }
                +" — ${item.criterion}"
            }
        }
        p("hint") { +"Include a description for automated assessment. Claude can only assess the text you provide." }
        evidenceForm("/profiles/${profile.id}/path/capstone/evidence", "capstone-evidence", "Submit project")
    }
    val projects = profile.evidence.filter { it.capstoneEvidence?.goalId == goalId }
        .groupBy { checkNotNull(it.capstoneEvidence).projectEvidenceId }
    for ((projectEvidenceId, assessments) in projects.entries.reversed()) section("card") {
        id = "capstone-$projectEvidenceId"
        h2 { +"Project assessment" }
        p { +assessments.first().text }
        assessments.first().notice?.let { p("notice") { +it } }
        for (assessment in assessments) {
            evidenceReview(profile.id, assessment, profile.levelOf(assessment.skillId)) {
                h3 { +graph.label(assessment.skillId) }
            }
        }
    }
}

private fun FlowContent.pathSteps(graph: SkillGraph, profile: Profile, path: LearningPath) {
    section("card progress") {
        label {
            htmlFor = "path-progress"
            strong { +"Progress" }
            span("hint") { +"${path.progress.done} of ${path.progress.total} steps done" }
        }
        progress {
            id = "path-progress"
            value = path.progress.done.toString(); max = path.progress.total.toString()
            +"${path.progress.done} of ${path.progress.total}"
        }
        path.nextStep?.let { next ->
            p { strong { +"Next step " }; a("#step-${next.skillId}") { +graph.label(next.skillId) } }
        }
    }
    val pendingEvidence = profile.evidence.filter { it.capstoneEvidence == null && it.awaitingReview }.groupBy { it.skillId }
    if (path.openSteps.size >= 2) {
        form("/profiles/${profile.id}/path/re-rank", method = FormMethod.post, classes = "form-row") {
            pending()
            span("hint") { +"Claude can re-rank the open steps to suit your skills and experience." }
            secondaryButton("Re-rank for me")
        }
    }
    h2 { +"Steps" }
    ol("path") {
        for (step in path.steps.filter { it.state != StepState.DROPPED }) {
            val isNext = step == path.nextStep
            val skillName = graph.label(step.skillId)
            li(if (isNext) "next" else step.state.name.lowercase()) {
                id = "step-${step.skillId}"
                if (isNext) attributes["aria-current"] = "step"
                div("step-head") {
                    h3 { +skillName }
                    when {
                        isNext -> span("badge") { +"Next step" }
                        step.state == StepState.DONE -> span("badge done") { +"✓ Done" }
                    }
                }
                val currentLevel = profile.levelOf(step.skillId)
                p("step-level") { +"Current level ${LEVEL_NAMES[currentLevel]} · Target ${LEVEL_NAMES[step.targetLevel]}" }
                val stepUrl = "/profiles/${profile.id}/path/steps/${step.skillId}"
                p("step-links") {
                    a("$stepUrl/coach", classes = "button") {
                        attributes["aria-label"] = "Study plan for $skillName"
                        pending("Preparing study plan…")
                        +"Study plan"
                    }
                }
                val pending = pendingEvidence[step.skillId].orEmpty()
                if (step.state == StepState.OPEN) {
                    evidenceForm("$stepUrl/evidence", "evidence-${step.skillId}")
                }
                for (evidence in pending) {
                    if (step.state == StepState.OPEN || (step.state == StepState.DONE && evidence.proposedLevel != null)) {
                        evidenceReview(profile.id, evidence, currentLevel, canAccept = step.state == StepState.OPEN) {
                            p { +evidence.text }
                            evidence.notice?.let { p("notice") { +it } }
                        }
                    }
                }
                if (step.state == StepState.DONE || (step.state == StepState.OPEN && pending.none { it.notice != null })) {
                    form("$stepUrl/level", method = FormMethod.post, classes = "form-row") {
                        field("Your level") { levelSelect(currentLevel) }
                        secondaryButton("Record level")
                    }
                }
            }
        }
    }
}

private fun FlowContent.pathChangeSummary(graph: SkillGraph, diff: PathDiff) = section("card summary") {
    attributes["aria-labelledby"] = "path-change-summary"
    h2 { id = "path-change-summary"; +"Path change summary" }
    ul {
        for ((label, steps) in listOf(
            "Kept" to diff.kept,
            "Added" to diff.added,
            "Dropped" to diff.dropped,
            "Re-added" to diff.reAdded,
        )) {
            li {
                strong { +"$label " }
                +if (steps.isEmpty()) "None" else steps.joinToString { graph.label(it.skillId) }
            }
        }
    }
    p { strong { +"Next step " }; +(diff.nextStep?.let { graph.label(it.skillId) } ?: "None") }
}

private fun FlowContent.stepLabel(graph: SkillGraph, step: Step) {
    strong { +graph.label(step.skillId) }; +" · "
    stepLevels(step)
}

private fun FlowContent.stepLevels(step: Step) {
    val start = step.fromLevel
    if (start > step.targetLevel) {
        +"Started at ${LEVEL_NAMES[start]} · Target ${LEVEL_NAMES[step.targetLevel]}"
    } else {
        +"${LEVEL_NAMES[start]} → ${LEVEL_NAMES[step.targetLevel]}"
    }
}

private fun FlowContent.evidenceForm(action: String, fieldId: String, submitLabel: String = "Submit evidence") {
    form(action, method = FormMethod.post, classes = "evidence-form") {
        pending()
        field("Link or description of what you built") {
            textArea(rows = "2") {
                id = fieldId
                name = "text"
                required = true
                maxLength = MAX_EVIDENCE_LENGTH.toString()
                placeholder = "Describe what the link shows so Claude can assess it."
            }
        }
        primaryButton(submitLabel)
    }
}

private fun FlowContent.evidenceReview(
    profileId: Long,
    evidence: Evidence,
    currentLevel: Int,
    canAccept: Boolean = true,
    summary: FlowContent.() -> Unit,
) {
    section("evidence-review") {
        summary()
        val level = evidence.proposedLevel
        val action = "/profiles/$profileId/path/steps/${evidence.skillId}/evidence/${evidence.id}/confirm"
        if (level != null) {
            p { strong { +"Claude proposes ${LEVEL_NAMES[level]}" }; +". ${evidence.reason.orEmpty()}" }
            if (evidence.awaitingReview) form(action, method = FormMethod.post, classes = "actions") {
                if (canAccept) button(type = ButtonType.submit, name = "accepted", classes = "primary") { value = "true"; +"Accept" }
                button(type = ButtonType.submit, name = "accepted") { value = "false"; +"Reject" }
            } else {
                p { +(if (evidence.accepted == true) "Accepted" else "Rejected") }
            }
        } else {
            val recorded = evidence.selfReportedLevel
            if (recorded == null) form(action, method = FormMethod.post, classes = "form-row") {
                field("Your level") { levelSelect(currentLevel, name = "selfReportedLevel") }
                primaryButton("Record your level")
            } else {
                p { +"Recorded ${LEVEL_NAMES[recorded]}" }
            }
        }
    }
}

private suspend fun RoutingCall.studyPlanPage(graph: SkillGraph, profile: Profile, coaching: StepCoaching) =
    respondPage("Study plan", error = null, profile, Section.PATH) {
        val step = coaching.step
        div("page-heading") {
            p { a("/profiles/${profile.id}/path#step-${step.skillId}") { +"← Learning path" } }
            h1 { +"Study plan" }
            p { stepLabel(graph, step) }
        }
        coaching.notice?.let { fallbackNotice(it) }
        ol("plan") {
            li("card") { h2 { +"Review" }; p { +coaching.plan.review } }
            li("card") { h2 { +"Practice" }; p { +coaching.plan.practice } }
            li("card") { h2 { +"Check" }; p { +coaching.plan.check } }
        }
    }

private suspend fun RoutingCall.goalPickerPage(graph: SkillGraph, catalog: GoalCatalog, profile: Profile) =
    respondPage("Choose a goal", error(), profile, Section.GOAL) {
        div("page-heading") {
            h1 { +"Choose a goal" }
            p { +"Choose a goal to build your learning path. Applying a new goal replaces your current one." }
            profile.freeTextGoal?.let { goal -> p { +"Current goal: "; strong { +goal.name } } }
        }
        section("card") {
            h2 { +"Describe it in your own words" }
            p("hint") { +"Claude suggests skills and target levels for you to review before applying." }
            form("/profiles/${profile.id}/goals/interpret", method = FormMethod.get, classes = "form-row") {
                pending()
                field("Your goal", grow = true) {
                    input(InputType.text, name = "text") {
                        placeholder = "e.g. I want to build backend services in Go"; required = true
                    }
                }
                primaryButton("Propose skills")
            }
        }
        h2 { +"Or pick one from the catalog" }
        div("catalog-grid") {
            for (goal in catalog.goals) {
                val current = goal.id == profile.goalId
                section(if (current) "card catalog-card current-goal" else "card catalog-card") {
                    div("goal-heading") {
                        span("kind") { +goal.kind.label }
                        if (current) span("badge") { +"Current goal" }
                    }
                    h3 { +goal.name }
                    requirementList(graph, goal)
                    if (!current) chooseGoalForm(profile, goal)
                }
            }
        }
    }

private fun FlowContent.chooseGoalForm(profile: Profile, goal: Goal) =
    form("/profiles/${profile.id}/goal", method = FormMethod.post) {
        input(InputType.hidden, name = "goalId") { value = goal.id }
        button(type = ButtonType.submit, classes = "primary") {
            attributes["aria-label"] = "Choose ${goal.name}"; +"Choose this goal"
        }
    }

private fun FlowContent.skillSelect(graph: SkillGraph, id: String) = select {
    this.id = id
    name = "skillId"; required = true
    option { value = ""; +"Choose a skill…" }
    for ((root, members) in graph.byRoot()) {
        optGroup(root.name) {
            for ((skill, depth) in members) {
                option { value = skill.id.toString(); +("  ".repeat(depth) + skill.name) }
            }
        }
    }
}

private suspend fun RoutingCall.goalProposalPage(graph: SkillGraph, profile: Profile, interpretation: GoalInterpretation) =
    respondPage("Review your goal", error = null, profile, Section.GOAL) {
        div("page-heading") {
            p { a("/profiles/${profile.id}/goals") { +"← Choose a goal" } }
            h1 { +"Review your goal" }
            p { +"You wrote: "; strong { +interpretation.text } }
        }
        val goal = interpretation.goal
        when (interpretation.source) {
            InterpretationSource.LLM -> {
                p { +"Claude proposes these skills. Untick any you don't want and adjust target levels, then apply." }
                form("/profiles/${profile.id}/free-text-goal", method = FormMethod.post, classes = "card") {
                    field("Goal name", grow = true) {
                        input(InputType.text, name = "name") { value = goal.name; required = true }
                    }
                    table("stack") {
                        thead { tr { th { +"Keep" }; th { +"Skill" }; th { +"Target level" } } }
                        for (requirement in goal.requirements) {
                            val skillName = graph.label(requirement.skillId)
                            tr {
                                cell("Keep") {
                                    input(InputType.checkBox, name = "skill") {
                                        id = "keep-${requirement.skillId}"
                                        value = requirement.skillId.toString(); checked = true
                                    }
                                }
                                cell("Skill") { label { htmlFor = "keep-${requirement.skillId}"; +skillName } }
                                cell("Target level") {
                                    levelSelect(
                                        requirement.targetLevel, name = "level-${requirement.skillId}", levels = TARGET_LEVELS,
                                        ariaLabel = "Target level for $skillName",
                                    )
                                }
                            }
                        }
                    }
                    primaryButton("Apply this goal")
                }
            }
            InterpretationSource.FALLBACK -> {
                fallbackNotice(interpretation.notice.orEmpty())
                section("card") {
                    h2 { +goal.name; +" "; span("kind") { +goal.kind.label } }
                    requirementList(graph, goal)
                    chooseGoalForm(profile, goal)
                }
            }
        }
        p { a("/profiles/${profile.id}/goals") { +"Try different words or pick from the catalog" } }
    }

private fun FlowContent.requirementList(graph: SkillGraph, goal: Goal) = ul("requirements") {
    for (requirement in goal.requirements) {
        li {
            span { +graph.label(requirement.skillId) }
            span("requirement-level") { +LEVEL_NAMES[requirement.targetLevel] }
        }
    }
}

/** Shown wherever an LLM call failed and a deterministic result stands in; says why. Reused by every LLM feature. */
fun FlowContent.fallbackNotice(reason: String) = p("notice") {
    attributes["role"] = "status"
    strong { +"Claude couldn't help this time. " }
    +reason
}

/** Says there is nothing here yet, and links to the action that fills it. */
private fun FlowContent.emptyState(message: String, href: String, action: String) = p("empty") {
    +"$message "
    a(href) { +action }
}

/** A visible label wrapping one form control. */
private fun FlowContent.field(text: String, grow: Boolean = false, control: FlowContent.() -> Unit) =
    label(if (grow) "field grow" else "field") {
        span("field-label") { +text }
        control()
    }

private fun FlowContent.primaryButton(text: String) = button(type = ButtonType.submit, classes = "primary") { +text }

private fun FlowContent.secondaryButton(text: String) = button(type = ButtonType.submit) { +text }

/**
 * Marks a form or link that calls Claude: [PENDING_SCRIPT] shows [text] on it (on a form, on its buttons) and
 * ignores a second submit or click.
 */
private fun HTMLTag.pending(text: String = ASKING_CLAUDE) {
    attributes["data-pending"] = text
}

/** A table cell that, on a narrow screen, shows its column name beside the value. */
private fun TR.cell(label: String, content: TD.() -> Unit) = td {
    attributes["data-label"] = label
    content()
}

private fun FlowContent.levelSelect(
    selected: Int,
    formId: String? = null,
    name: String = "level",
    levels: IntRange = MIN_LEVEL..MAX_LEVEL,
    ariaLabel: String? = null,
) = select {
    this.name = name
    formId?.let { attributes["form"] = it }
    ariaLabel?.let { attributes["aria-label"] = it }
    for (level in levels) {
        option { value = level.toString(); this.selected = level == selected; +LEVEL_NAMES[level] }
    }
}

private fun SkillGraph.label(skillId: Int): String {
    val skill = this[skillId] ?: return "Unknown skill $skillId"
    val parent = skill.parentId?.let { this[it] }
    return if (parent == null) skill.name else "${skill.name} (${parent.name})"
}

/** Skills grouped under their top-level parent, each with its depth below that parent, for browsing. */
private fun SkillGraph.byRoot(): List<Pair<Skill, List<Pair<Skill, Int>>>> {
    val children = skills.groupBy { it.parentId }
    fun walk(skill: Skill, depth: Int): List<Pair<Skill, Int>> =
        listOf(skill to depth) + children[skill.id].orEmpty().sortedBy { it.name }.flatMap { walk(it, depth + 1) }
    return skills.filter { it.parentId == null || this[it.parentId] == null }
        .sortedBy { it.name }
        .map { root -> root to walk(root, 0) }
}

/** This page's path and query without one-off messages, for the theme form to return to. */
private fun RoutingCall.currentPage(): String {
    val query = request.queryParameters.entries()
        .filter { (name, _) -> name != "error" && name != "notice" }
        .flatMap { (name, values) -> values.map { name to it } }
        .formUrlEncode()
    return request.path() + if (query.isEmpty()) "" else "?$query"
}

/**
 * Responds with a page: the header (with the profile's links when [profile] is given), [content], and the theme toggle.
 * [here] is where the theme toggle returns to; pages rendered by a POST must give it, since the form can't return to a POST.
 */
private suspend fun RoutingCall.respondPage(
    heading: String,
    error: String?,
    profile: Profile? = null,
    section: Section? = null,
    here: String = if (request.httpMethod == HttpMethod.Get) currentPage() else "/",
    content: FlowContent.() -> Unit,
) {
    val theme = Theme.parse(request.cookies[THEME_COOKIE])
    respondHtml {
        if (theme != Theme.SYSTEM) attributes["data-theme"] = theme.value
        attributes["lang"] = "en"
        head {
            meta(charset = "utf-8")
            meta(name = "viewport", content = "width=device-width, initial-scale=1")
            title { +"$heading · Go beyond your stack" }
            style { unsafe { +STYLESHEET } }
        }
        body {
            a("#main-content", classes = "skip-link") { +"Skip to content" }
            header("site-header") {
                div("bar") {
                    a("/", classes = "brand") {
                        span("brand-mark") { attributes["aria-hidden"] = "true"; +"↗" }
                        +"Go beyond your stack"
                    }
                    if (profile != null) {
                        nav {
                            attributes["aria-label"] = "Profile"
                            span("nav-profile") { +profile.name }
                            ul {
                                for (link in Section.entries) {
                                    li {
                                        a("/profiles/${profile.id}${link.suffix}") {
                                            if (link == section) attributes["aria-current"] = "page"
                                            +link.label
                                        }
                                    }
                                }
                            }
                        }
                        a("/", classes = "button switch-profile") { +"Switch profile" }
                    }
                }
            }
            main {
                id = "main-content"
                attributes["tabindex"] = "-1"
                if (error != null) p("error") { attributes["role"] = "alert"; +error }
                content()
            }
            footer("site-footer") { themeToggle(theme, here) }
            div("visually-hidden") { id = "pending-status"; attributes["role"] = "status" }
            script { unsafe { +PENDING_SCRIPT } }
        }
    }
}

/** System, Light or Dark, as a plain form post, so it works without JavaScript. */
private fun FlowContent.themeToggle(current: Theme, here: String) =
    form("/theme", method = FormMethod.post, classes = "theme-toggle") {
        input(InputType.hidden, name = "back") { value = here }
        span("field-label") { id = "theme-label"; +"Theme" }
        div("segmented") {
            attributes["role"] = "group"
            attributes["aria-labelledby"] = "theme-label"
            for (theme in Theme.entries) {
                button(type = ButtonType.submit, name = "theme") {
                    value = theme.value
                    attributes["aria-pressed"] = (theme == current).toString()
                    +theme.label
                }
            }
        }
    }

/**
 * Progressive enhancement for forms and links that call Claude: while the request runs they say so, and a second
 * submit or click is ignored. Restored when the browser shows the page again from its back/forward cache.
 */
private val PENDING_SCRIPT = """
    (function () {
      var status = document.getElementById('pending-status');
      function busy(el) {
        el.dataset.busy = '1'; el.setAttribute('aria-busy', 'true');
        if (status) status.textContent = el.dataset.pending;
      }
      document.addEventListener('submit', function (e) {
        var form = e.target;
        if (!form.matches('form[data-pending]')) return;
        if (form.dataset.busy) { e.preventDefault(); return; }
        busy(form);
        setTimeout(function () {
          form.querySelectorAll('button').forEach(function (b) {
            b.dataset.label = b.textContent; b.textContent = form.dataset.pending; b.disabled = true;
          });
        }, 0);
      });
      document.addEventListener('click', function (e) {
        var link = e.target.closest && e.target.closest('a[data-pending]');
        if (!link || e.button !== 0 || e.ctrlKey || e.metaKey || e.shiftKey || e.altKey) return;
        if (link.dataset.busy) { e.preventDefault(); return; }
        busy(link);
        link.dataset.label = link.textContent; link.textContent = link.dataset.pending;
        link.removeAttribute('aria-label');
      });
      window.addEventListener('pageshow', function () {
        if (status) status.textContent = '';
        document.querySelectorAll('[data-busy]').forEach(function (el) {
          delete el.dataset.busy; el.removeAttribute('aria-busy');
          var labelled = el.tagName === 'A' ? [el] : el.querySelectorAll('button');
          labelled.forEach(function (b) {
            if (b.dataset.label) { b.textContent = b.dataset.label; delete b.dataset.label; }
            b.disabled = false;
          });
        });
      });
    })();
""".trimIndent()
