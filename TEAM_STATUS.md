# OpsPilot — Team Status

> **Purpose:** lightweight shared task handoff log.
> Update this file when an assigned task is completed, blocked, handed off, or materially changes scope.
> Do not paste private Codex prompts here.

## Current sprint

| Member | Track | Current task | Status | Branch / PR | Verification | Handoff / Blocker | Updated |
|---|---|---|---|---|---|---|---|
| Joan | Owner / Full-stack / AI Integration | V4 engineering closure and release decision evidence | Blocked | `feat/v4-agent-tool-calling` / [draft PR #11](https://github.com/JoanH-project/opspilot/pull/11) | Application-code commit `686948d069dc634c9bf7e811d9d704983a0ffadc`: [Backend CI run 49655357971](https://github.com/JoanH-project/opspilot/actions/runs/49655357971), [AI Service CI run 49655357847](https://github.com/JoanH-project/opspilot/actions/runs/49655357847), and [Frontend CI run 49655357955](https://github.com/JoanH-project/opspilot/actions/runs/49655357955) all passed. Local `mvn clean verify -Dapi.version=1.44` passed 77 unit + 17 Testcontainers integration tests. AI Service lock/Ruff and 32 pytest tests passed. Frontend 38 tests, lint, and build passed. Real Edge browser verified login/JWT, 401/logout, Workspace switch with delayed-response isolation, real document indexing/search/citation navigation, repeated refresh, and Desktop 1440×900 / Tablet 820×1180 / Mobile 390×844 routes with no horizontal overflow. Real feature-off browser check returned `enabled:false`; `/chat` was blocked with 503 and Dashboard/Projects/Documents/Knowledge remained usable. | `V4_ENGINEERING_RELEASE_CANDIDATE / MODEL_QUALITY_BLOCKED`. Preserved real Qwen2.5 1.5B results are 18/24 and 21/24 HTTP success, with 15/24 and 19/24 tool selections. Qwen3 1.7B Q4 remains 18/24 and 15/24. The isolated AI container was OOM-killed during the 2026-12-15 real browser model request, so preview/confirm/cancel were not re-run in the browser. Spring/MySQL integration tests cover these deterministic paths. Keep PR #11 Draft pending Owner decision. Do not merge or start V5 without approval. See `docs/V4_ACCEPTANCE.md`, `docs/V4_AGENT_EVALUATION.md`, and `docs/evaluation/v4-browser-acceptance-2026-12-15.json`. | 2026-12-15 |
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
