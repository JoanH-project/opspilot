# OpsPilot — Team Status

> **Purpose:** lightweight shared task handoff log.
> Update this file when an assigned task is completed, blocked, handed off, or materially changes scope.
> Do not paste private Codex prompts here.

## Current sprint

| Member | Track | Current task | Status | Branch / PR | Verification | Handoff / Blocker | Updated |
|---|---|---|---|---|---|---|---|
| Joan | Owner / Full-stack / AI Integration | V4 Agent / Tool Calling final acceptance | Blocked | `feat/v4-agent-tool-calling` / [draft PR #11](https://github.com/JoanH-project/opspilot/pull/11) | Baseline code SHA `6ac3596d`: CI #43 Backend, #24 AI, #51 Frontend passed. Local `mvn clean verify` passed 72 unit + 15 Testcontainers integration tests with `-Dapi.version=1.44` and the Java agent. AI lock/Ruff passed; local pytest stalled for 250s at collection with 0 tests. Frontend 36 tests, lint, build passed. Synthetic React browser smoke covered login/401, projects/tasks, documents, knowledge, and Agent unavailable at 1440×900, 820×1180, and 390×844; no horizontal overflow. Native Ollama Qwen3 1.7B Q4: original 18/24 correct, generalization 15/24; Q8 stopped at 13/24 after 6 correct and a 394s timeout. | No local model meets threshold; injected results produced unsafe final text. Docker Desktop recovered; real-model-to-Spring and real V4 browser acceptance remain unverified. Keep PR #11 Draft; do not merge or start V5. See `docs/evaluation/v4-real-ollama-2026-12-12.md`. | 2026-12-12 |
| Member A | Frontend / Product | Frontend F2 — Workspace Bootstrap + Real Dashboard | Done | `main` / PR #6 merged | `npm ci`; `npm test` (13 passed); `npm run lint`; `npm run build`; `git diff --check` all pass | F2 is merged. Later F2 hardening and F3/F4 work is included in PR #7; no F2 review remains. | 2026-11-06 |
| Member B | QA / DevOps | Q3 — Auth Regression Checklist (R4 browser verification) | In progress | `main` / PR #5 merged (checklist) | `docs/AUTH_REGRESSION.md` merged. Human F1 acceptance reported R1 duplicate 409, R2 wrong-password 401, and R3 network failure/recovery PASS. R4 has not been verified. | Follow up with the documented login-success/`/api/users/me`-failure browser check; do not report R4 as PASS without observing it. This is separate from the merged V1 milestone. | 2026-11-06 |

## Update rule

When you finish or hand off a task, update **your row** above.

Record only:

- **Current task:** short human-readable scope.
- **Status:** `Ready`, `In progress`, `Blocked`, `Review`, or `Done`.
- **Branch / PR:** branch name and PR number/link when available.
- **Verification:** tests/build/integration checks actually run.
- **Handoff / Blocker:** what the next person needs to know.
- **Updated:** `YYYY-MM-DD`.

If you start a new task after one is merged, replace your current row with the new active task. Important completed milestones belong in `PROJECT_ROADMAP.md`; detailed history already exists in Git commits/PRs and should not be duplicated here.

## Example

| Member | Track | Current task | Status | Branch / PR | Verification | Handoff / Blocker | Updated |
|---|---|---|---|---|---|---|---|
| Member A | Frontend | Login/Register UI | Review | `feat/frontend-auth` / PR #12 | `npm test`, `npm run build` | Waiting for Joan API review | 2026-08-27 |
