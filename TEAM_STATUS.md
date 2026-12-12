# OpsPilot — Team Status

> **Purpose:** lightweight shared task handoff log.
> Update this file when an assigned task is completed, blocked, handed off, or materially changes scope.
> Do not paste private Codex prompts here.

## Current sprint

| Member | Track | Current task | Status | Branch / PR | Verification | Handoff / Blocker | Updated |
|---|---|---|---|---|---|---|---|
| Joan | Owner / Full-stack / AI Integration | V4 Agent / Tool Calling final acceptance | Blocked | `feat/v4-agent-tool-calling` / [draft PR #11](https://github.com/JoanH-project/opspilot/pull/11) | Implementation commit `535b18c96a4b1719dd71fb014abd672a40f4fb61`: [Backend CI](https://github.com/JoanH-project/opspilot/actions/runs/49009984446), [AI CI](https://github.com/JoanH-project/opspilot/actions/runs/49009984456), [Frontend CI](https://github.com/JoanH-project/opspilot/actions/runs/49009984458) all passed. Local `mvn clean verify`: 72 unit + 17 Testcontainers integration tests passed. AI lock/Ruff passed; host pytest collection stalls in OpenTelemetry imports, no local pytest pass. Frontend 36 tests, lint, build passed. Real FastAPI/Pydantic → Ollama Qwen2.5 1.5B: original 18/24 HTTP 200, 15/24 correct; generalization 21/24 HTTP 200, 19/24 correct. Real React → Spring → FastAPI → Ollama query and preview/confirm/replay succeeded; workspace switch showed isolation. | `BLOCKED_FOR_MODEL_CAPACITY`: both model sets miss request-success and selection thresholds. Server response safety blocks injected tool text and only reports writes from persistence receipts. Responsive 820×1180 / 390×844 and remaining real-browser cancel/expiry/401 flows not verified; real browser refresh briefly rendered blank. See `docs/V4_ACCEPTANCE.md`. | 2026-12-12 |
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
