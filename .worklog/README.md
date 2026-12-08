# Work log

Record the decisions that shaped your solution, and why you made them. Pick real choices you had to weigh, not every small step. Judges and reviewers read this alongside your code, demo and agent files.

Keep it short: a few lines per field is enough. Don't put your name or other personal details in this file.

## Linking decisions to your git history

Every decision must be traceable in your commits. Follow these three rules:

1. **Give each decision an ID**: `D1`, `D2`, `D3`, and so on, in the order you make them.
2. **Log it when you make it.** Add the entry to this file in the same commit as the first code that carries the decision out, or in an earlier commit. Don't write the log at the end.
3. **Tag every commit that carries the decision out** with a trailer on the last line of the commit message:

   ```
   Add retry wrapper for outbound HTTP calls

   Decision: D4
   ```

   A commit that carries out more than one decision gets one trailer line per decision.

Don't squash, rebase or force-push your history, because that removes the link between this log and your code.

Check your links before you submit:

```
git log --grep="Decision: D4" --oneline
git log --oneline -- .worklog/README.md
```

The first command should list the commits for that decision. The second should show this file growing over the five days, not appearing in one commit at the end.

## About your build

| | |
|---|---|
| Stack you built in | Kotlin (Ktor, kotlinx.html, Exposed, Flyway, PostgreSQL) |
| Interface (API, CLI, UI, other) | Server-rendered web UI over a JSON API |
| Coding agent(s) and model(s) | Claude Code, Claude Opus 5.5 |
| LLM used in the agent feature | Claude Haiku 5.5 (`claude-haiku-5-5`), configurable |
| Extensions built, if any | Goal interpreter, step coach, evidence assessor, path re-ranker (#11) |

## Decisions

### D1. Build in Kotlin with Ktor and kotlinx.html

- **When:** day 1
- **Area:** architecture
- **Context:** pick one assigned stack; idiomatic code is scored and only ~24h remain.
- **Options considered:** Go (stdlib); Python (FastAPI); Kotlin (Ktor or Spring Boot); Rust (Axum).
- **Choice:** Kotlin with Ktor, kotlinx.html for views, kotlinx.serialization for JSON.
- **Why:** Ktor is the Kotlin-native, coroutine-first option; the HTML DSL keeps views type-safe and in Kotlin. Spring Boot was rejected as reading like Java-in-Kotlin. Trade-off: Gradle/JVM setup cost.
- **Agent's role:** agent recommended Go; I overruled it and chose Kotlin, then picked Ktor from the agent's Kotlin shortlist.
- **Commits:** aa1c447 (walking skeleton, #2), plus its review fixes
- **Looking back:** to fill in at the end.

### D2. Server-rendered web UI over a JSON API

- **When:** day 1
- **Area:** interface
- **Context:** the 3-minute video must show all five capabilities on screen.
- **Options considered:** web UI; JSON API only; CLI.
- **Choice:** HTML pages rendered by the server, backed by JSON endpoints; no SPA framework.
- **Why:** demos clearly and keeps all code in one stack. Trade-off: less interactive than an SPA.
- **Agent's role:** agent proposed it; I accepted.
- **Commits:** aa1c447 (walking skeleton, #2), plus its review fixes
- **Looking back:** to fill in at the end.

### D3. PostgreSQL in Docker, accessed with Exposed and Flyway; profiles without auth

- **When:** day 1
- **Area:** data
- **Context:** profiles, gaps and paths must be stored; judges must run it locally.
- **Options considered:** SQLite file; in-memory + JSON; PostgreSQL in Docker. For access: Exposed, jOOQ, plain JDBC.
- **Choice:** PostgreSQL via `docker compose up db`, Exposed DSL, Flyway migrations. Several seeded profiles picked from a list, no login.
- **Why:** Postgres is the realistic production choice; Exposed is the idiomatic Kotlin pairing; Flyway keeps schema in plain SQL. Auth isn't scored. Trade-off: Docker is required to run it.
- **Agent's role:** agent recommended SQLite; I overruled it in favour of Postgres. Agent's Exposed + Flyway pick accepted.
- **Commits:** aa1c447 (walking skeleton, #2), plus its review fixes
- **Looking back:** to fill in at the end.

### D4. Hybrid goal catalog: curated goals as source of truth, LLM for free-text goals

- **When:** day 1
- **Area:** data / agent
- **Context:** `skills.json` is only a parent/child taxonomy; nothing says which skills a role, project or stack needs.
- **Options considered:** curated catalog only; LLM only; hybrid.
- **Choice:** ~6 curated goals (2 roles, 2 projects, 2 new stacks) listing graph skill IDs and target levels; the LLM maps free-text goals onto graph IDs and falls back to the nearest catalog goal.
- **Why:** gap analysis stays deterministic and grounded in the graph even when the LLM fails. Trade-off: catalog curation is manual. See `docs/adr/0001-hybrid-goal-catalog.md`.
- **Agent's role:** agent surfaced that the graph has no goal mapping and proposed the hybrid; I accepted.
- **Commits:** 7fbee25 (goal catalog and gaps, #3), de0557f (free-text goals with catalog fallback, #8), plus their review fixes
- **Looking back:** to fill in at the end.

### D5. Levels 0–4 with years; a gap is any skill below its target level

- **When:** day 1
- **Area:** domain
- **Context:** the profile must store levels and experience; gap analysis needs a rule.
- **Options considered:** named levels only; 0–4 plus years per skill; 1–10 score. Gap = missing only, or below target.
- **Choice:** level 0–4 (None to Expert) and years per skill, total years on the profile. A gap is current level < target level. Manual add/remove are stored as gap overrides that survive recalculation.
- **Why:** levels make partial knowledge count; overrides cover "additional skills can be added or removed". Trade-off: self-assessed levels are subjective.
- **Agent's role:** agent proposed; I accepted.
- **Commits:** 7fbee25 (gap rule, #3), plus its review fixes; gap overrides (#4)
- **Looking back:** to fill in at the end.

### D6. Path order: parent before child, then smallest gaps first

- **When:** day 1
- **Area:** domain
- **Context:** the graph has no prerequisite edges, so the order must come from somewhere.
- **Options considered:** parent-first + quick wins; LLM decides; catalog order.
- **Choice:** one step per gap skill; parent skills before their children (SQL before PostgreSQL), then smaller level gaps first. The LLM re-ranker may reorder but never breaks parent-first.
- **Why:** the only structure the graph offers is the hierarchy; quick wins give early progress. Trade-off: no real prerequisites across trees.
- **Agent's role:** agent proposed; I accepted.
- **Commits:** 2c594b3 (learning path with next step, #5), bc4242c (path re-ranker keeps parent-first, #11), plus their review fixes
- **Looking back:** to fill in at the end.

### D7. A step is done when the profile level reaches the target; evidence raises it

- **When:** day 1
- **Area:** domain / agent
- **Context:** the progress check must tell when a step is done.
- **Options considered:** manual tick; self-reported level only; level rule plus LLM-assessed evidence.
- **Choice:** done = profile level ≥ target. The user can submit evidence that the LLM assesses to propose a new level; on LLM failure the user self-reports.
- **Why:** one deterministic rule, with the LLM as an assistant rather than the judge of record.
- **Agent's role:** agent proposed; I accepted.
- **Commits:** f56b1d2 (progress check, #6): done rule, next step, progress and goal reached; evidence pending
- **Looking back:** to fill in at the end.

### D8. Path changes recompute and show a diff; dropped steps are kept

- **When:** day 1
- **Area:** domain
- **Context:** the progress check must say what happens if the path changes.
- **Options considered:** recompute + diff; regenerate from scratch.
- **Choice:** recompute on goal change or override; done steps that still apply stay done, unneeded steps are marked dropped, new ones inserted. UI shows kept/added/dropped and the new next step.
- **Why:** history is preserved and the change is visible on screen. Trade-off: more state than regenerating.
- **Agent's role:** agent proposed; I accepted.
- **Commits:** pending
- **Looking back:** to fill in at the end.

### D9. Claude Haiku via the Anthropic Java SDK, with a guarded fallback on every call

- **When:** day 1
- **Area:** agent setup
- **Context:** judges score how the agent feature behaves when an LLM call fails.
- **Options considered:** Claude; local model (Ollama); OpenAI. Client: official Java SDK or raw Ktor HttpClient. Model: Haiku, Sonnet, Opus.
- **Choice:** `claude-haiku-5-5` (model set by env var) through the official SDK behind a Kotlin interface. Every call: timeout, schema-checked JSON, unknown skill IDs rejected; any failure falls back to the deterministic result with a visible banner. `FAKE_LLM_FAIL=1` forces failure for the demo. API key from env only, never stored.
- **Why:** Haiku keeps page loads fast on camera. Trade-off: shallower evidence verdicts; the model can be switched without code changes.
- **Agent's role:** agent recommended Sonnet; I chose Haiku. Fallback design proposed by the agent and accepted.
- **Commits:** de0557f (LLM layer and goal interpreter, #8), plus its review fixes
- **Looking back:** to fill in at the end.

### D10. Four LLM touchpoints, built in a fixed cut order

- **When:** day 1
- **Area:** agent / scope
- **Context:** the agent feature must change the experience; time is ~24h.
- **Options considered:** any subset of goal interpreter, evidence assessor, step coach, path re-ranker.
- **Choice:** all four, built in that order; if time runs out, cut from the end.
- **Why:** the first two touch core capabilities; the last two are extras. Trade-off: risk of unfinished extras.
- **Agent's role:** agent flagged the scope risk and proposed the cut order; I accepted.
- **Commits:** de0557f (goal interpreter, the first touchpoint, #8); 2d2f725 (step coach, #10); e711173 (evidence assessor); bc4242c (path re-ranker, #11), plus its review fixes
- **Looking back:** to fill in at the end.

### D11. Tests on pure domain logic, a fake LLM, one Testcontainers smoke test; local run via compose + Gradle

- **When:** day 1
- **Area:** testing / tooling
- **Context:** limited time; failure paths must be provable; judges must run it locally.
- **Options considered:** domain unit tests only; TDD everything; domain tests + fake LLM + one DB integration test. Run: all in compose, or compose for DB and Gradle for the app.
- **Choice:** unit tests on gap/path/progress logic, fake LLM for failure paths, one Testcontainers Postgres test. `docker compose up db` then `./gradlew run`.
- **Why:** covers the logic judges care about at low cost; a fast dev loop. Trade-off: thin UI coverage.
- **Agent's role:** agent proposed; I accepted.
- **Commits:** aa1c447 (walking skeleton, #2), plus its review fixes
- **Looking back:** to fill in at the end.

### D12. Review capstone evidence one skill at a time

- **Context:** Issue #13 asks for one project with an assessment for each rubric skill and independent evidence review.
- **Options considered:** one project-level decision, one grouped set of per-skill evidence records, or a separate project and assessment store.
- **Choice:** assess one description against the whole rubric and group the resulting evidence records by project. Open manual review for link-only evidence or an unavailable assessment. Add a capstone Postgres smoke test alongside the original D11 smoke test.
- **Why:** project evidence uses the existing per-skill decisions and writes levels through the existing transaction. Each record is usable on its own, at the cost of repeating the project text.
- **Agent's role:** Codex implemented the issue, chose the evidence grouping, and used review feedback to handle link-only evidence through the manual fallback.
- **Commits:** f78e8a6 (inside the squash merge of #16; see Anything else)

## Anything else

Built in a new repository with the kit copied in as the first commit. The initial implementation decisions (D1–D11) were settled in one design interview with the coding agent before any code was written.

Two pull requests were squash-merged by mistake. #16 also carried the D12 capstone work, which had been committed locally but never pushed, so D12's code and its `Decision: D12` trailer sit inside f78e8a6 instead of their own commit. #17 had a single commit. Fixing either would need a force-push, so the history stays as it is, and later pull requests use merge commits.
