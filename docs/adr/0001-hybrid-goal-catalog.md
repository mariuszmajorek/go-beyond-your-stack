# Hybrid goal catalog: curated goals as source of truth, LLM for free-text goals

`skills.json` only records parent/child relationships, so nothing in it says which skills a role, project or stack requires. We keep a small hand-curated goal catalog (goal → skill IDs from the graph with target levels) as the source of truth, and let the LLM map free-text goals onto graph skill IDs, falling back to the nearest catalog goal when the call fails or returns unknown skills. This keeps gap analysis deterministic and grounded in the skill graph even without the LLM.

## Considered Options

- **Catalog only**: fully deterministic, but free-text goals are impossible and the agent feature loses its most visible use.
- **LLM only**: covers any goal, but gap analysis breaks entirely when the LLM fails, which judges test explicitly.
