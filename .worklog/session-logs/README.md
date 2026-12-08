# Session logs

The Claude Code session logs for this project, as the tool keeps them: one `.jsonl` file per session, with one JSON event per line. The subfolders hold the logs of subagents a session started (`subagents/`) and tool output too long to keep inline (`tool-results/`).

Personal details were replaced before the logs were committed:

| Replaced | With |
|---|---|
| Local home paths | `/Users/USER` |
| Email addresses | `user@example.com` |
| AWS account, organization, policy and role IDs, and assumed-role session names | zeros or `x` placeholders |
| Public IP addresses | `203.0.113.1` (reserved for documentation) |

No API keys, tokens or private keys appear in the logs. The Claude API key was only ever read from the environment.
