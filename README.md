# Go beyond your stack: learning paths

A service that helps a developer grow into an unfamiliar stack. It keeps a **skill profile**, finds the **gaps** for a goal, builds a **learning path**, and checks **progress**, with an LLM to help along the way. The challenge brief is in [docs/BRIEF.md](docs/BRIEF.md), and the domain vocabulary is in [GLOSSARY.md](GLOSSARY.md).

## Stack

**Kotlin** on the JVM, using:

- **Ktor** (Netty) for HTTP
- **kotlinx.html** for the server-rendered pages
- **kotlinx.serialization** for the JSON API
- **Exposed** (DSL) for data access
- **Flyway** for migrations
- **PostgreSQL**
- JUnit 5 with Kotest assertions and Testcontainers for tests

## Run it locally

You need **JDK 21 or newer** (`JAVA_HOME` must point to it) and **Docker** with Compose.

```sh
docker compose up db      # Postgres on 127.0.0.1:54399 (leave it running, or add -d)
./gradlew run             # app on http://localhost:8080
```

On first start the app applies the migrations and seeds two demo profiles. Open http://localhost:8080 to pick a profile or create one.

Settings come from the environment. The defaults match `compose.yaml`, so nothing needs setting for a local run. Nothing secret is stored in the repo.

| Variable | Default |
|---|---|
| `DATABASE_URL` | `jdbc:postgresql://localhost:54399/beyond` |
| `DATABASE_USER` | `beyond` |
| `DATABASE_PASSWORD` | unset (the local database trusts host connections) |
| `PORT` | `8080` |
| `ANTHROPIC_API_KEY` | unset: Claude is off and every LLM feature uses its fallback |
| `LLM_MODEL` | `claude-haiku-5-5` |
| `LLM_TIMEOUT_SECONDS` | `20` (per call) |
| `FAKE_LLM_FAIL` | unset; `1` makes every call to Claude fail, to show the fallbacks |

## Light and dark mode

The pages follow your system's light or dark setting by default. To override it, use the **Theme** buttons (System, Light, Dark) at the bottom of every page. The choice is a plain form post that stores a `theme` cookie for a year, so it works without JavaScript, and the page renders in that mode from the first byte, with no flash. Choose **System** to follow the system setting again.

Every color comes from CSS custom properties, with one light and one dark palette in `Theme.kt`. A unit test checks that every text and UI color pair in both palettes meets WCAG AA contrast.

## Claude

The app runs fully without an API key. With `ANTHROPIC_API_KEY` set, Claude (through the official Anthropic Java SDK) maps a goal written in your own words onto skills from the skill graph, which you review before applying, and re-ranks a learning path to suit your background. The key is read from the environment and kept out of storage and logs.

Open **Study plan** on a learning path step to get a review topic, a practice exercise, and a way to check your work, tailored to the skill, its parent when present, and the level change.

On an open learning path step, you can submit a link or describe what you built. Claude proposes a level from 0 to 4 with a short reason. Include a description if the evidence depends on details from a link, since Claude receives the text you submit. Accept the proposal to update your profile, or reject it to keep your current level.

The Go backend learning path also has a capstone project. Submit one project description to get a separate proposal for each rubric skill. You can record levels yourself when you submit only a link or when automated assessment is unavailable.

Every call has a timeout and requires valid JSON in the feature's expected shape. When Claude is unavailable or its answer fails validation, the page shows a notice with the reason. Goal interpretation uses the nearest catalog goal, step coaching fills in a template with the skill and its parent, and evidence assessment lets you record your own level. A re-rank must answer with JSON listing the open steps' skill IDs; if it fails or the order is invalid, the path keeps its order, with a notice.

## Tests

```sh
./gradlew test
```

The service tests run against an in-memory profile repository. The smoke tests use a real Postgres started by Testcontainers, so Docker must be running. On **Colima**, point Testcontainers at its socket first:

```sh
export DOCKER_HOST=unix://$HOME/.colima/default/docker.sock
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
```

## JSON API

Every operation the pages offer is also available as JSON. Errors come back as `{"error": "..."}`, with status 400 for invalid input and 404 for a missing profile (or for gaps or a path on a profile with no goal yet).

| Method and path | Body | Does |
|---|---|---|
| `GET /api/skills` | | The skill graph |
| `GET /api/profiles` | | All profiles |
| `POST /api/profiles` | `{"name": "..."}` | Creates a profile (201) |
| `GET /api/profiles/{id}` | | One profile |
| `PUT /api/profiles/{id}/total-years` | `{"totalYears": 6}` | Sets total years of experience |
| `PUT /api/profiles/{id}/skills/{skillId}` | `{"level": 3, "years": 4}` | Adds or edits a skill (level 0–4) |
| `DELETE /api/profiles/{id}/skills/{skillId}` | | Removes a skill |
| `GET /api/goals` | | The goal catalog: each goal's kind and required skills with target levels |
| `PUT /api/profiles/{id}/goal` | `{"goalId": "go-backend"}` | Chooses the profile's goal, replacing any earlier one |
| `POST /api/goals/interpret` | `{"text": "..."}` | Proposes a goal for free text: `source` is `llm`, or `fallback` with the nearest catalog goal and a `notice` saying why. Nothing is stored |
| `PUT /api/profiles/{id}/free-text-goal` | `{"name": "...", "requirements": [{"skillId": 52, "targetLevel": 3}]}` | Applies a reviewed proposal as the profile's goal, replacing any earlier one |
| `GET /api/profiles/{id}/gaps` | | Gap analysis for the profile's goal, after gap overrides: `gaps` (below target level), `met`, and `removed` (required skills the person removed) |
| `PUT /api/profiles/{id}/added-gaps/{skillId}` | `{"targetLevel": 2}` | Gap override: makes any skill from the skill graph a required skill with this target level (1–4) |
| `PUT /api/profiles/{id}/removed-gaps/{skillId}` | | Gap override: takes the skill out of the gaps |
| `DELETE /api/profiles/{id}/gap-overrides/{skillId}` | | Undoes the skill's override, back to the goal's default |
| `GET /api/profiles/{id}/path` | | The learning path for the profile's goal: ordered `steps` (skill, from level, target level, state), the `nextStep`, `progress` (`done` out of `total` steps that are not dropped) and `goalReached` |
| `GET /api/profiles/{id}/path/steps/{skillId}/coach` | | Generates a study plan for the step with `review`, `practice`, and `check`. The response includes the `step`, the `plan`, and a `source` of `llm` or `fallback`. Fallbacks include a `notice`. Returns 404 when the step is missing or dropped |
| `PUT /api/profiles/{id}/path/steps/{skillId}/level` | `{"level": 3}` | Records a new level for a step's skill (years are kept) and returns the updated learning path |
| `POST /api/profiles/{id}/path/steps/{skillId}/evidence` | `{"text": "..."}` | Stores evidence for an open step and returns the record (201) with an `id`, a proposal and reason, or a fallback notice |
| `POST /api/profiles/{id}/path/capstone/evidence` | `{"text": "..."}` | Assesses the project for the current goal and returns an evidence record for each rubric skill (201). Use each record's `skillId` and `id` to review it below. |
| `POST /api/profiles/{id}/path/steps/{skillId}/evidence/{evidenceId}/confirm` | `{"accepted": true}`, `{"accepted": false}` or `{"selfReportedLevel": 3}` | Reviews the proposal or records a level after a fallback, and returns the updated evidence |
| `POST /api/profiles/{id}/path/re-rank` | | Asks Claude to re-rank the open steps to suit the profile: `source` is `llm` with the stored new `path`, or `fallback` with the path in its earlier order and a `notice` saying why. 400 with fewer than two open steps |

Evidence and review outcomes are available under `evidence` on the profile. A proposal's `accepted` flag is set after review. The fallback outcome is stored as `selfReportedLevel`.

A profile keeps at most one gap override per skill (`gapOverrides` on the profile). Overrides are kept when the goal changes, and a removed skill stays removed if a later goal requires it.

Choosing a goal builds and stores the learning path. Changing the goal or editing a gap override recalculates it. A parent skill comes before its child (also across a level of the graph that is not a gap), then the smaller level gap comes first, then skill name breaks ties. Steps that still apply keep their progress. Dropped steps remain visible in the learning path's history and are reactivated if needed again.

Goal and gap override mutations return the updated profile with a `diff` field. It contains lists of `kept`, `added`, `dropped` and `reAdded` steps, plus `nextStep`. An override on a profile without a goal returns `diff: null`.

A developer can ask Claude to re-rank the path for their background (skills, levels, years and total years). Done and dropped steps come first, in their earlier order, then the open steps in Claude's order. Claude's order is applied only if it lists every open step exactly once and nothing else, and keeps every parent skill before its child, done parents included; otherwise, or if the call fails, the path keeps its order and a notice says why. The new order is stored until the path is next recalculated (changing the goal or a gap override).

A step is done exactly when the profile's level for its skill is at or above the target level, however the level was set (the path page, the profile page or the API); lowering the level opens it again. The next step is the first step that is neither done nor dropped, and the goal is reached when every step that is not dropped is done.

The goal catalog ships in `src/main/resources/goals.json`. The app refuses to start if a goal names a skill ID that is not in the skill graph, or a target level outside 1–4.

## Decisions

The main decisions and their reasons are in the work log, [.worklog/README.md](.worklog/README.md).
