package beyond

import io.ktor.http.Parameters
import io.ktor.http.encodeURLParameter
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.HTML
import kotlinx.html.InputType
import kotlinx.html.PhrasingContent
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.head
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.main
import kotlinx.html.meta
import kotlinx.html.ol
import kotlinx.html.optGroup
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.section
import kotlinx.html.select
import kotlinx.html.span
import kotlinx.html.strong
import kotlinx.html.style
import kotlinx.html.table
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

/** Server-rendered pages. Path changes show their result immediately; other forms redirect. */
fun Route.pageRoutes(service: LearningService) {
    get("/") {
        call.respondHtml {
            page("Profiles", call.error()) {
                h1 { +"Pick a profile" }
                ul {
                    for (profile in service.listProfiles()) {
                        li { a("/profiles/${profile.id}") { +profile.name } }
                    }
                }
                h2 { +"Or create one" }
                form("/profiles", method = FormMethod.post) {
                    input(InputType.text, name = "name") { placeholder = "Your name or role"; required = true }
                    button { +"Create profile" }
                }
            }
        }
    }

    post("/profiles") {
        val name = call.receiveParameters()["name"].orEmpty()
        call.formAction("/") { "/profiles/${service.createProfile(name).id}" }
    }

    get("/profiles/{id}") {
        val profile = service.getProfile(call.profileId())
        call.respondHtml { profilePage(service.graph, profile, service.gapAnalysis(profile.id), call.error()) }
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
        call.respondHtml { goalPickerPage(service.graph, service.catalog, profile, call.error()) }
    }

    get("/profiles/{id}/goals/interpret") {
        val profile = service.getProfile(call.profileId())
        val text = call.request.queryParameters["text"].orEmpty()
        val interpretation = try {
            service.interpretGoal(text)
        } catch (e: ValidationException) {
            return@get call.respondRedirect("/profiles/${profile.id}/goals?error=${e.message.orEmpty().encodeURLParameter()}")
        }
        call.respondHtml { goalProposalPage(service.graph, profile, interpretation) }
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
        call.respondHtml {
            pathPage(service.graph, profile, service.learningPath(profile.id), call.error(), notice = call.request.queryParameters["notice"])
        }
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
        val id = call.profileId()
        val coaching = service.coachStep(id, call.skillId())
        call.respondHtml { studyPlanPage(service.graph, id, coaching) }
    }

    post("/profiles/{id}/path/steps/{skillId}/level") {
        val id = call.profileId()
        val form = call.receiveParameters()
        call.formAction("/profiles/$id/path") {
            service.recordLevel(id, call.skillId(), form.int("level"))
            "/profiles/$id/path"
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

    post("/profiles/{id}/path/steps/{skillId}/evidence/{evidenceId}/confirm") {
        val id = call.profileId()
        val form = call.receiveParameters()
        call.formAction("/profiles/$id/path") {
            val skillId = call.skillId()
            val accepted = form["accepted"]?.let { it.toBooleanStrictOrNull() ?: invalid("Choose Accept or Reject") }
            val level = form["selfReportedLevel"]?.let { form.int("selfReportedLevel", label = "Level") }
            service.confirmEvidence(id, skillId, call.evidenceId(), accepted, level)
            "/profiles/$id/path#step-$skillId"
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
        respondHtml { pathPage(graph, change.profile, change.path, error = null, diff = change.diff) }
        null
    }

private fun HTML.profilePage(graph: SkillGraph, profile: Profile, analysis: GapAnalysis?, error: String?) = page(profile.name, error) {
    p { a("/") { +"← All profiles" } }
    h1 { +profile.name }

    form("/profiles/${profile.id}/total-years", method = FormMethod.post) {
        label { +"Total years of experience " }
        input(InputType.number, name = "totalYears") {
            min = "0"; value = profile.totalYears?.toString().orEmpty()
        }
        button { +"Save" }
    }

    h2 { +"Goal" }
    if (analysis == null) p { +"No goal yet. "; a("/profiles/${profile.id}/goals") { +"Choose a goal" } }
    else gapAnalysisSection(graph, profile, analysis)

    h2 { +"Skills" }
    if (profile.skills.isEmpty()) p { +"No skills yet: add one below." }
    else table {
        thead { tr { th { +"Skill" }; th { +"Level" }; th { +"Years" }; th { } } }
        for (skill in profile.skills.sortedBy { graph[it.skillId]?.name }) {
            tr {
                td { +graph.label(skill.skillId) }
                td {
                    form("/profiles/${profile.id}/skills", method = FormMethod.post) {
                        attributes["id"] = "edit-${skill.skillId}"
                        input(InputType.hidden, name = "skillId") { value = skill.skillId.toString() }
                    }
                    levelSelect(skill.level, formId = "edit-${skill.skillId}")
                }
                td {
                    input(InputType.number, name = "years") {
                        attributes["form"] = "edit-${skill.skillId}"; min = "0"; value = skill.years.toString()
                    }
                }
                td {
                    button { attributes["form"] = "edit-${skill.skillId}"; +"Save" }
                    form("/profiles/${profile.id}/skills/${skill.skillId}/delete", method = FormMethod.post) {
                        style = "display:inline"
                        button { +"Remove" }
                    }
                }
            }
        }
    }

    h2 { +"Add a skill" }
    form("/profiles/${profile.id}/skills", method = FormMethod.post) {
        skillSelect(graph)
        levelSelect(2)
        input(InputType.number, name = "years") { min = "0"; value = "1"; placeholder = "Years" }
        button { +"Add" }
    }
}

private fun FlowContent.gapAnalysisSection(graph: SkillGraph, profile: Profile, analysis: GapAnalysis) {
    p {
        strong { +analysis.goal.name }; +" (${analysis.goal.kind.label}) · "
        a("/profiles/${profile.id}/goals") { +"Change goal" }; +" · "
        a("/profiles/${profile.id}/path") { +"Learning path" }
    }
    requiredSkillTable(graph, profile, "Gaps", analysis.gaps, ifEmpty = "No gaps: every required skill is at its target level.", canRemove = true)
    requiredSkillTable(graph, profile, "Met", analysis.met, ifEmpty = "None yet.", canRemove = false)
    if (analysis.removed.isNotEmpty()) {
        requiredSkillTable(graph, profile, "Removed by you", analysis.removed, ifEmpty = "", canRemove = false)
    }

    val shown = (analysis.gaps + analysis.met + analysis.removed).map { it.skillId }.toSet()
    val dormant = profile.removedSkillIds - shown
    if (dormant.isNotEmpty()) {
        p { +"Also removed, applying if a later goal requires them:" }
        ul {
            for (skillId in dormant) li { +graph.label(skillId); +" "; undoButton(profile.id, skillId) }
        }
    }

    h3 { +"Add a gap" }
    p { +"Any skill from the skill graph, with the level you want to reach. It stays when you change goal." }
    form("/profiles/${profile.id}/added-gaps", method = FormMethod.post) {
        skillSelect(graph)
        select {
            name = "targetLevel"
            for (level in TARGET_LEVELS) option { value = level.toString(); selected = level == 3; +LEVEL_NAMES[level] }
        }
        button { +"Add gap" }
    }
}

/** Required skills in a table; a row the person overrode offers Undo, and with [canRemove] every row offers Remove. */
private fun FlowContent.requiredSkillTable(
    graph: SkillGraph,
    profile: Profile,
    heading: String,
    skills: List<RequiredSkill>,
    ifEmpty: String,
    canRemove: Boolean,
) {
    h3 { +"$heading (${skills.size})" }
    if (skills.isEmpty()) {
        p { +ifEmpty }
        return
    }
    table {
        thead { tr { th { +"Skill" }; th { +"Current level" }; th { +"Target level" }; th { } } }
        for (skill in skills) {
            val overridden = profile.hasGapOverride(skill.skillId)
            tr {
                td { +graph.label(skill.skillId); if (overridden) { +" "; span("kind") { +"overridden" } } }
                td { +LEVEL_NAMES[skill.currentLevel] }
                td { +LEVEL_NAMES[skill.targetLevel] }
                td {
                    if (canRemove) {
                        form("/profiles/${profile.id}/removed-gaps/${skill.skillId}", method = FormMethod.post) {
                            style = "display:inline"
                            button { +"Remove" }
                        }
                    }
                    if (overridden) undoButton(profile.id, skill.skillId)
                }
            }
        }
    }
}

/** Undoes the profile's gap override for one skill, so the goal decides again. */
private fun FlowContent.undoButton(profileId: Long, skillId: Int) =
    form("/profiles/$profileId/gap-overrides/$skillId/undo", method = FormMethod.post) {
        style = "display:inline"
        button { +"Undo" }
    }

/** [notice] is the reason a re-rank kept the path's order, if one just did. */
private fun HTML.pathPage(
    graph: SkillGraph,
    profile: Profile,
    path: LearningPath?,
    error: String?,
    diff: PathDiff? = null,
    notice: String? = null,
) = page("Learning path", error) {
    p { a("/profiles/${profile.id}") { +"← ${profile.name}" } }
    h1 { +"Learning path" }
    if (path == null) {
        p { +"No goal yet. "; a("/profiles/${profile.id}/goals") { +"Choose a goal" } }
        return@page
    }
    p {
        +"For "; strong { +path.goal.name }; +" (${path.goal.kind.label}). "
        +"Parent skills always come before their children; by default the smallest level gaps come first."
    }
    if (diff != null) pathChangeSummary(graph, diff)
    notice?.let { fallbackNotice(it) }
    if (path.steps.isEmpty()) {
        p { +"No steps: every required skill is at its target level." }
        return@page
    }
    if (path.goalReached) {
        p("reached") { strong { +"Goal reached! " }; +"You have reached ${path.goal.name}." }
    }
    p { strong { +"Progress: " }; +"${path.progress.done} of ${path.progress.total} steps done" }
    val pendingEvidence = profile.evidence.filter { it.awaitingReview }.groupBy { it.skillId }
    if (path.openSteps.size >= 2) {
        form("/profiles/${profile.id}/path/re-rank", method = FormMethod.post) {
            +"Claude can re-rank the open steps to suit your skills and experience. "
            button { +"Re-rank for me" }
        }
    }
    ol("path") {
        for (step in path.steps.filter { it.state != StepState.DROPPED }) {
            val isNext = step == path.nextStep
            li(if (isNext) "next" else step.state.name.lowercase()) {
                id = "step-${step.skillId}"
                stepLabel(graph, step, profile.levelOf(step.skillId))
                when {
                    isNext -> { +" "; span("badge") { +"Next step" } }
                    step.state == StepState.DONE -> { +" "; span("badge") { +"Done" } }
                }
                val stepUrl = "/profiles/${profile.id}/path/steps/${step.skillId}"
                +" · "
                a("$stepUrl/coach") {
                    attributes["aria-label"] = "Study plan for ${graph.label(step.skillId)}"
                    +"Study plan"
                }
                val pending = pendingEvidence[step.skillId].orEmpty()
                if (step.state == StepState.OPEN) {
                    evidenceForm(stepUrl)
                }
                for (evidence in pending) {
                    if (step.state == StepState.OPEN || (step.state == StepState.DONE && evidence.proposedLevel != null)) {
                        evidenceReview(stepUrl, evidence, profile.levelOf(step.skillId), step.state == StepState.OPEN)
                    }
                }
                if (step.state == StepState.DONE || (step.state == StepState.OPEN && pending.none { it.notice != null })) {
                    form("$stepUrl/level", method = FormMethod.post) {
                        label {
                            +"Your level "
                            levelSelect(profile.levelOf(step.skillId))
                        }
                        button { +"Record level" }
                    }
                }
            }
        }
    }
    val dropped = path.steps.filter { it.state == StepState.DROPPED }
    if (dropped.isNotEmpty()) {
        h2 { +"Dropped steps" }
        ul { for (step in dropped) li { stepLabel(graph, step) } }
    }
}

private fun FlowContent.pathChangeSummary(graph: SkillGraph, diff: PathDiff) = section {
    h2 { +"Path change summary" }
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

private fun FlowContent.stepLabel(graph: SkillGraph, step: Step, currentLevel: Int = step.fromLevel) {
    strong { +graph.label(step.skillId) }
    val start = if (step.state == StepState.OPEN) minOf(currentLevel, step.fromLevel) else step.fromLevel
    if (start > step.targetLevel) {
        +" · Started at ${LEVEL_NAMES[start]} · Target ${LEVEL_NAMES[step.targetLevel]}"
    } else {
        +" ${LEVEL_NAMES[start]} → ${LEVEL_NAMES[step.targetLevel]}"
    }
}

private fun FlowContent.evidenceForm(stepUrl: String) {
    form("$stepUrl/evidence", method = FormMethod.post) {
        label {
            +"Link or description of what you built"
            textArea(rows = "2", cols = "50") {
                name = "text"
                required = true
                maxLength = MAX_EVIDENCE_LENGTH.toString()
                placeholder = "Describe what the link shows so Claude can assess it."
            }
        }
        button { +"Submit evidence" }
    }
}

private fun FlowContent.evidenceReview(stepUrl: String, evidence: Evidence, currentLevel: Int, canAccept: Boolean) {
    section("evidence-review") {
        p { +evidence.text }
        val level = evidence.proposedLevel
        val action = "$stepUrl/evidence/${evidence.id}/confirm"
        if (level != null) {
            p { strong { +"Claude proposes ${LEVEL_NAMES[level]}" }; +". ${evidence.reason.orEmpty()}" }
            form(action, method = FormMethod.post) {
                if (canAccept) button { name = "accepted"; value = "true"; +"Accept" }
                button { name = "accepted"; value = "false"; +"Reject" }
            }
        } else {
            p("notice") { +evidence.notice.orEmpty() }
            form(action, method = FormMethod.post) {
                label {
                    +"Your level "
                    levelSelect(currentLevel, name = "selfReportedLevel")
                }
                button { +"Record your level" }
            }
        }
    }
}

private fun HTML.studyPlanPage(graph: SkillGraph, profileId: Long, coaching: StepCoaching) = page("Study plan", error = null) {
    p { a("/profiles/$profileId/path") { +"← Learning path" } }
    h1 { +"Study plan" }
    val step = coaching.step
    p { stepLabel(graph, step) }
    coaching.notice?.let { fallbackNotice(it) }
    ol {
        li { strong { +"Review " }; +coaching.plan.review }
        li { strong { +"Practice " }; +coaching.plan.practice }
        li { strong { +"Check " }; +coaching.plan.check }
    }
}

private fun HTML.goalPickerPage(graph: SkillGraph, catalog: GoalCatalog, profile: Profile, error: String?) =
    page("Choose a goal", error) {
        p { a("/profiles/${profile.id}") { +"← ${profile.name}" } }
        h1 { +"Choose a goal" }
        p { +"One goal at a time: choosing a goal replaces the current one." }
        profile.freeTextGoal?.let { goal -> p { +"Current goal, in your own words: "; strong { +goal.name } } }
        section("goal") {
            h2 { +"Describe it in your own words" }
            p { +"Claude maps it onto skills from the skill graph with target levels; you review them before applying." }
            form("/profiles/${profile.id}/goals/interpret", method = FormMethod.get) {
                input(InputType.text, name = "text") {
                    placeholder = "e.g. I want to build backend services in Go"; required = true; size = "50"
                }
                button { +"Propose skills" }
            }
        }
        h2 { +"Or pick one from the catalog" }
        for (goal in catalog.goals) {
            section("goal") {
                h3 { +goal.name; +" "; span("kind") { +goal.kind.label } }
                requirementList(graph, goal)
                if (goal.id == profile.goalId) p { strong { +"Current goal" } }
                else form("/profiles/${profile.id}/goal", method = FormMethod.post) {
                    input(InputType.hidden, name = "goalId") { value = goal.id }
                    button { +"Choose this goal" }
                }
            }
        }
    }

private fun FlowContent.skillSelect(graph: SkillGraph) = select {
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

private fun HTML.goalProposalPage(graph: SkillGraph, profile: Profile, interpretation: GoalInterpretation) =
    page("Review your goal", error = null) {
        p { a("/profiles/${profile.id}/goals") { +"← Choose a goal" } }
        h1 { +"Review your goal" }
        p { +"You wrote: "; strong { +interpretation.text } }
        val goal = interpretation.goal
        when (interpretation.source) {
            InterpretationSource.LLM -> {
                p { +"Claude proposes these skills. Untick any you don't want and adjust target levels, then apply." }
                form("/profiles/${profile.id}/free-text-goal", method = FormMethod.post) {
                    label { +"Goal name " }
                    input(InputType.text, name = "name") { value = goal.name; required = true; size = "40" }
                    table {
                        thead { tr { th { +"Keep" }; th { +"Skill" }; th { +"Target level" } } }
                        for (requirement in goal.requirements) {
                            tr {
                                td {
                                    input(InputType.checkBox, name = "skill") {
                                        value = requirement.skillId.toString(); checked = true
                                    }
                                }
                                td { +graph.label(requirement.skillId) }
                                td { levelSelect(requirement.targetLevel, name = "level-${requirement.skillId}", levels = TARGET_LEVELS) }
                            }
                        }
                    }
                    button { +"Apply this goal" }
                }
            }
            InterpretationSource.FALLBACK -> {
                fallbackNotice(interpretation.notice.orEmpty())
                h2 { +goal.name; +" "; span("kind") { +goal.kind.label } }
                requirementList(graph, goal)
                form("/profiles/${profile.id}/goal", method = FormMethod.post) {
                    input(InputType.hidden, name = "goalId") { value = goal.id }
                    button { +"Choose this goal" }
                }
            }
        }
        p { a("/profiles/${profile.id}/goals") { +"Try different words or pick from the catalog" } }
    }

private fun FlowContent.requirementList(graph: SkillGraph, goal: Goal) = ul {
    for (requirement in goal.requirements) {
        li { +"${graph.label(requirement.skillId)}: ${LEVEL_NAMES[requirement.targetLevel]}" }
    }
}

/** Shown wherever an LLM call failed and a deterministic result stands in; says why. Reused by every LLM feature. */
fun FlowContent.fallbackNotice(reason: String) = p("notice") {
    attributes["role"] = "status"
    strong { +"Claude couldn't help this time. " }
    +reason
}

private fun FlowContent.levelSelect(
    selected: Int,
    formId: String? = null,
    name: String = "level",
    levels: IntRange = MIN_LEVEL..MAX_LEVEL,
) = select {
    this.name = name
    formId?.let { attributes["form"] = it }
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

private fun HTML.page(heading: String, error: String?, content: FlowContent.() -> Unit) {
    head {
        meta(charset = "utf-8")
        title { +"$heading · Go beyond your stack" }
        style {
            unsafe {
                +"""
                body { font-family: system-ui, sans-serif; max-width: 52rem; margin: 2rem auto; padding: 0 1rem; color: #1d1d1f; }
                table { border-collapse: collapse; width: 100%; margin-bottom: 1rem; }
                th, td { text-align: left; padding: .35rem .5rem; border-bottom: 1px solid #ddd; }
                input[type=number] { width: 5rem; }
                form { margin: .25rem 0; }
                textarea { display: block; max-width: 100%; }
                .evidence-review { border-left: 2px solid #ccc; padding-left: .75rem; overflow-wrap: anywhere; }
                .goal { border: 1px solid #ddd; border-radius: 4px; padding: 0 1rem; margin-bottom: 1rem; }
                .kind { font-size: .8rem; font-weight: normal; background: #eef; padding: .1rem .4rem; border-radius: 4px; }
                .notice { background: #fff6dd; border: 1px solid #e8c766; padding: .5rem .75rem; border-radius: 4px; }
                .path li { padding: .4rem .5rem; margin-bottom: .25rem; border-radius: 4px; }
                .path li.next { background: #e8f4ea; border: 1px solid #8cc79a; }
                .path li.done { color: #555; }
                .reached { background: #e8f4ea; border: 1px solid #8cc79a; padding: .5rem .75rem; border-radius: 4px; }
                .badge { font-size: .8rem; background: #2e7d32; color: #fff; padding: .1rem .4rem; border-radius: 4px; }
                .error { background: #fde8e8; border: 1px solid #f5a3a3; padding: .5rem .75rem; border-radius: 4px; }
                """.trimIndent()
            }
        }
    }
    body {
        main {
            if (error != null) p("error") { +error }
            content()
        }
    }
}
