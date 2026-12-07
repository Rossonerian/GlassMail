# GlassMail — Agent Routing & Credit Rules

## Credit-saving division of labor (standing rule)
- Go/cloud models (principal-architect, feature-engineer, core-engineer, qa-reviewer, explore) do THINKING only: architecture, design decisions, specs, task-card authoring, diff review, arbitration.
- All big, tedious, labor-intensive execution (bulk replacements, token/color swaps, applying exact fix-cards across many files, mechanical refactors, sweep edits) MUST be delegated to local-worker (local Ollama qwen3:1.7b) as bounded instruction cards: exact file paths, line refs, exact old→new values, explicit stop conditions.
- Go specialists write the instruction cards; local workers execute them; qa-reviewer (read-only) reviews resulting diffs; team-lead runs observed build/test verification.
- If local-worker escalates or local inference is unavailable, re-route that card immediately to core-engineer or feature-engineer — never let a Go model do bulk mechanical labor that a card could specify.
- Max two leased cloud workers at once; acquire a cooperative worker lease before each cloud specialist starts; claim tasks before edits; disjoint file ownership per worker.
- Verification before Done: only report checks as passing if directly observed after the final edit. No push/destructive git ops without explicit user approval.

Rules for you:
- Create only this one file. Do not modify anything else. Do not run git commands.
- If file creation is permission-denied, STOP and report exactly: PERMISSION_DENIED: file-create AGENTS.md.
- Report: created (path) or the denial string. Terse.