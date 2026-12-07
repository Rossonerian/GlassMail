---
name: superstack-grill
description: Combined OpenCode master skill: first runs a relentless round-based grill-me design-tree interview until shared understanding is confirmed, then executes with the full superstack (dev, UI/UX design, security, and context/credit efficiency). Trigger with /superstack-grill <task>.
---

# /superstack-grill — Grill First, Then Execute with Full Superstack

One self-contained skill combining **relentless requirements alignment (`grill-me`)** with **disciplined, low-token execution (`superstack`)**.

---

## Phase A: Relentless Design-Tree Interview (`grill-me`) — NO EDITS YET
Before writing code or making changes, interview the user until every branch of the design tree is settled.

1. **Map the design tree & ask the frontier in rounds**:
   - The **frontier** is every decision whose prerequisites are already settled.
   - Ask the whole frontier in one round, numbered, with your recommended answer. Wait for the user's answers before advancing.
   - Format every round as:
     ```
     ❓ **Q1** - **<question title>**: <concise question / choices>

     ➡️ <recommended answer>

     ---

     ❓ **Q2** - **<question title>**: <concise question / choices>

     ➡️ <recommended answer>
     ```
2. **Look up facts yourself (never ask the user for repo facts)**:
   - Use `rg -n`, `fd`, scoped `<=150`-line reads, or OpenCode's `explore` agent to answer codebase questions.
   - Do not block the whole round on an exploration: ask the settled frontier now, and save downstream questions for the next round.
3. **Stop grilling only when the frontier is empty**:
   - Once all branches are settled, summarize the crisp agreed spec/plan and wait for the user's confirmation before starting Phase B. (If the user says "skip grill / just build", proceed straight to Phase B.)

---

## Phase B: Execute with Full `superstack`
Once shared understanding is confirmed, execute with minimum tokens, minimal diff, and maximum engineering + UI/UX craft:

### 1. Context & Credit Guardrails (Always On)
- Check `.claude/napkin.md` (`napkin`) if present.
- Locate with `rg -n` / `fd` before reading `<=150`-line slices; never dump whole large files or raw logs.
- Apply `ponytail` (smallest clean diff, YAGNI, no duplicate helpers, no speculative refactors) and `caveman` (terse, technical responses, zero fluff).
- Use `ctx7` (`context7-cli`) for current library docs and `vibe-bill` awareness to avoid wasteful API/LLM/DB loops.

### 2. Development, Testing & Security
- **TDD & Debugging**: Follow `test-driven-development` and `systematic-debugging` (reproduce -> isolate root cause -> minimal fix -> verify).
- **Security**: Apply `security-audit` (boundary validation, authn/authz, no secret leaks or injection) and `threat-model` when trust boundaries change.
- **Database**: Apply `neon*` best practices (parameterized SQL, indexed queries, safe migrations) when using Neon/Postgres.

### 3. Full UI / UX Design & Frontend Stack (When Touching UI)
- **Direction & Anti-Slop**: `impeccable`, `hallmark`, `frontend-design`, `ui-ux-pro-max`, `unslop`, `awesome-design-md` — intentional typography, spacing, hierarchy, and tokens; zero AI-slop templates.
- **Systems & States**: `design-system`, `design-token`, `component-spec`, `shadcn`, `state-machine`, `loading-states`, `error-handling-ux`, `feedback-patterns`, `form-design`, `onboarding-design`, `information-architecture`.
- **Motion & React/Mobile**: `emil-design-eng`, `animate`, `vercel-react-view-transitions`, `vercel-react-best-practices`, `vercel-composition-patterns`, `mobile-native`.
- **Audit & Live Check**: `design-review`, `web-design-guidelines`, `accessibility-audit`, `heuristic-evaluation`, `critique-affordance`, `critique-information-density`, `critique-visual-hierarchy`, `break-ui`, `agent-browser`.

### 4. OpenCode Go-Routed Agent Delegation
Keep `team-lead` as coordinator and respect Go-only model routing:
- **`explore`**: Read-only codebase reconnaissance.
- **`principal-architect`**: Architecture & module boundaries.
- **`core-engineer`**: Backend, APIs, DB, and state logic.
- **`feature-engineer`**: Frontend/UI, styling, and motion.
- **`qa-reviewer`**: Diff review, edge-case tests, security, and verification.
- **`local-worker`**: OFF by default; use only for bounded mechanical edits when enabled via `/team-local`.

### 5. Verification Before Done (Mandatory)
- Run `git diff --stat` and targeted tests/typecheck/build/lint **after the final edit**.
- Verify live UI with `agent-browser` when applicable.
- Only report checks as passing if directly observed after the last edit (`verification-before-completion`).
