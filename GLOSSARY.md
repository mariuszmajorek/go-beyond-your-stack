# Learning Paths

Helps a person close the distance between the skills they have and the skills a goal needs, using Proxify's skill graph.

## Language

### Profile

**Profile**:
One person's skills, each with a level and years of experience, plus total years of experience and one goal.
_Avoid_: User, account, CV

**Level**:
How well a person knows a skill, from 0 to 4: None, Beginner, Intermediate, Advanced, Expert.
_Avoid_: Score, rating, seniority

**Skill graph**:
The taxonomy of skills from `skills.json`, where each skill may have one parent skill.
_Avoid_: Skill tree, taxonomy, catalog

### Goal

**Goal**:
What a person wants to reach: a role, a project or a new stack.
_Avoid_: Target, objective, ambition

**Goal catalog**:
The curated set of goals, each listing the skills it requires with a target level.
_Avoid_: Templates, presets

**Free-text goal**:
A goal the person describes in their own words; Claude maps it onto skills from the skill graph with target levels, and the person reviews the proposal before applying it.
_Avoid_: Custom goal, AI goal

**Target level**:
The level a goal requires for one skill.
_Avoid_: Required level, expected level

### Claude

**Fallback**:
The deterministic result used when a call to Claude fails, times out or returns an invalid answer, shown with a notice saying why. For a free-text goal it is the nearest catalog goal.
_Avoid_: Default, degraded mode

### Gap analysis

**Gap**:
A skill the goal requires where the profile's level is below the target level.
_Avoid_: Missing skill, deficit

**Gap override**:
A person's manual decision to add a skill to, or remove one from, their gaps; it outlives recalculation.
_Avoid_: Custom skill, exception

### Learning path

**Learning path**:
The ordered steps that close every gap for the current goal.
_Avoid_: Roadmap, plan, curriculum

**Step**:
Raising one skill from its current level to its target level.
_Avoid_: Task, lesson, module

**Done**:
The state of a step once the profile's level reaches its target level.
_Avoid_: Completed, finished, passed

**Dropped**:
The state of a step that a path change made unnecessary; it stays visible in history.
_Avoid_: Deleted, removed, cancelled

**Next step**:
The first step on the learning path that is neither done nor dropped.

**Progress**:
The done steps out of all steps on the learning path that are not dropped.
_Avoid_: Completion, score

**Goal reached**:
The state of a learning path once every step that is not dropped is done.
_Avoid_: Finished, complete

**Path change**:
A recalculation of the learning path after the goal or a gap override changes, reported as steps kept, added and dropped.
_Avoid_: Reset, regeneration

**Re-rank**:
Claude's new order for the open steps of a learning path, to suit the person's background; applied only if it keeps every step and every parent skill before its child, otherwise the order is kept (the fallback).
_Avoid_: Reprioritize, shuffle

**Open step**:
A step that is neither done nor dropped.

**Evidence**:
What a person submits to show they reached a level for a step's skill, such as a link or a description of what they built.
_Avoid_: Proof, submission
