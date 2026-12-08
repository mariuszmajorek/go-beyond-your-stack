package beyond

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.ktor.client.HttpClient
import io.ktor.client.request.cookie
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import org.junit.jupiter.api.Test

/** The server-rendered pages, against the in-memory repository with Claude off. */
class PagesTest {
    private val graph = SkillGraph.load()
    private val service = LearningService(InMemoryProfileRepository(), graph, GoalCatalog.load(graph))

    private fun pages(test: suspend ApplicationTestBuilder.(HttpClient) -> Unit) = testApplication {
        application { module(service) }
        test(createClient { followRedirects = false })
    }

    @Test
    fun `the theme form stores the choice in a cookie and returns to the page`() = pages { client ->
        val response = client.submitForm("/theme", parameters { append("theme", "dark"); append("back", "/profiles/7/path") })

        response.status shouldBe HttpStatusCode.Found
        response.headers[HttpHeaders.Location] shouldBe "/profiles/7/path"
        response.headers[HttpHeaders.SetCookie]!! shouldContain "theme=dark"
    }

    @Test
    fun `the theme form only returns to a page of this site`() = pages { client ->
        for (back in listOf("https://evil.example/", "//evil.example/", "/\\evil.example", "")) {
            client.submitForm("/theme", parameters { append("theme", "light"); append("back", back) })
                .headers[HttpHeaders.Location] shouldBe "/"
        }
    }

    @Test
    fun `a page renders in the saved theme, and System leaves it to the browser`() = pages { client ->
        client.get("/") { cookie("theme", "dark") }.bodyAsText() shouldContain """<html data-theme="dark""""
        client.get("/") { cookie("theme", "light") }.bodyAsText() shouldContain """<html data-theme="light""""
        val system = client.get("/").bodyAsText()
        system shouldContain "<html lang=\"en\">"
        system shouldContain "prefers-color-scheme: dark"
    }

    @Test
    fun `every page offers the theme toggle with the current choice marked`() = pages { client ->
        val page = client.get("/") { cookie("theme", "light") }.bodyAsText()

        page shouldContain """action="/theme""""
        page shouldContain """<button name="theme" type="submit" value="light" aria-pressed="true">Light</button>"""
        page shouldContain """<button name="theme" type="submit" value="dark" aria-pressed="false">Dark</button>"""
        page shouldContain """<button name="theme" type="submit" value="system" aria-pressed="false">System</button>"""
    }

    @Test
    fun `a profile's pages share a header naming the profile, with the current page marked`() = pages { client ->
        val profile = service.createProfile("Header dev")
        service.chooseGoal(profile.id, "python-data")

        for ((page, current) in listOf("" to "Profile", "/goals" to "Goal", "/path" to "Learning path")) {
            val html = client.get("/profiles/${profile.id}$page").bodyAsText()
            html shouldContain """<a href="/" class="brand">"""
            html shouldContain "Header dev"
            html shouldContain """<a href="/profiles/${profile.id}$page" aria-current="page">$current</a>"""
        }
    }

    @Test
    fun `empty states name the next action and link to it`() = pages { client ->
        client.get("/").bodyAsText() shouldContain """No profiles yet. <a href="#profile-name">Create your first profile</a>"""

        val profile = service.createProfile("Empty dev")
        val profilePage = client.get("/profiles/${profile.id}").bodyAsText()
        profilePage shouldContain """No skills yet. <a href="#add-skill">Add your first skill</a>"""
        profilePage shouldContain """No goal yet. <a href="/profiles/${profile.id}/goals">Choose a goal</a>"""
        client.get("/profiles/${profile.id}/path").bodyAsText() shouldContain
            """No goal yet. <a href="/profiles/${profile.id}/goals">Choose a goal</a>"""

        service.setSkill(profile.id, skillId = 92, level = 4, years = 5)
        service.applyFreeTextGoal(profile.id, "SQL only", listOf(Requirement(92, 3)))
        client.get("/profiles/${profile.id}/path").bodyAsText() shouldContain
            """<a href="/profiles/${profile.id}#add-gap">Add a gap</a> or <a href="/profiles/${profile.id}/goals">choose another goal</a>"""
    }

    @Test
    fun `the learning path shows a progress bar and marks the next step`() = pages { client ->
        val profile = service.createProfile("Path dev")
        val path = service.chooseGoal(profile.id, "python-data").path!!
        service.recordLevel(profile.id, path.steps.first().skillId, path.steps.first().targetLevel)
        val next = service.learningPath(profile.id)!!.nextStep!!

        val html = client.get("/profiles/${profile.id}/path").bodyAsText()

        html shouldContain """<progress id="path-progress" value="1" max="${path.steps.size}">"""
        html shouldContain """<li class="next" id="step-${next.skillId}" aria-current="step">"""
        html shouldContain """<li class="done" id="step-${path.steps.first().skillId}">"""
    }

    @Test
    fun `recording a level returns to the edited step and shows the saved level`() = pages { client ->
        val profile = service.createProfile("Progress dev")
        val skillId = 92
        val pathUrl = "/profiles/${profile.id}/path"
        service.applyFreeTextGoal(profile.id, "SQL only", listOf(Requirement(skillId, 3)))

        for ((level, stepClass) in listOf(1 to "next", 3 to "done", 2 to "next")) {
            val response = client.submitForm("$pathUrl/steps/$skillId/level", parameters {
                append("level", level.toString())
            })

            response.status shouldBe HttpStatusCode.Found
            response.headers[HttpHeaders.Location] shouldBe "$pathUrl#step-$skillId"
            service.getProfile(profile.id).levelOf(skillId) shouldBe level

            val html = client.get(pathUrl).bodyAsText()
            html shouldContain """<li class="$stepClass" id="step-$skillId""""
            html shouldContain """<p class="step-level">Current level ${LEVEL_NAMES[level]} · Target ${LEVEL_NAMES[3]}</p>"""
            html shouldContain """<option value="$level" selected="selected">${LEVEL_NAMES[level]}</option>"""
        }
    }

    @Test
    fun `forms and links that call Claude are marked to show a pending state`() = pages { client ->
        val profile = service.createProfile("Pending dev")
        service.chooseGoal(profile.id, "python-data")
        val stepUrl = "/profiles/${profile.id}/path/steps/${service.learningPath(profile.id)!!.nextStep!!.skillId}"

        val path = client.get("/profiles/${profile.id}/path").bodyAsText()
        path shouldContain """<form action="/profiles/${profile.id}/path/re-rank" method="post" class="form-row" data-pending="Asking Claude…">"""
        path shouldContain """<form action="$stepUrl/evidence" method="post" class="evidence-form" data-pending="Asking Claude…">"""
        path shouldContain """data-pending="Preparing study plan…">Study plan</a>"""
        path shouldContain "addEventListener('submit'"
        client.get("/profiles/${profile.id}/goals").bodyAsText() shouldContain
            """<form action="/profiles/${profile.id}/goals/interpret" method="get" class="form-row" data-pending="Asking Claude…">"""
    }

    @Test
    fun `form controls have visible labels`() = pages { client ->
        val profile = service.createProfile("Label dev")

        client.get("/").bodyAsText() shouldContain """<span class="field-label">Name</span><input type="text" name="name" id="profile-name""""
        client.get("/profiles/${profile.id}").bodyAsText() shouldContain """<span class="field-label">Skill</span><select id="add-skill""""
    }

    @Test
    fun `the theme toggle on a page shown after a path change returns to the learning path`() = pages { client ->
        val profile = service.createProfile("Change dev")

        val html = client.submitForm("/profiles/${profile.id}/goal", parameters { append("goalId", "python-data") }).bodyAsText()

        html shouldContain "Path change summary"
        html shouldContain """<input type="hidden" name="back" value="/profiles/${profile.id}/path">"""
    }
}
