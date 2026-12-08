# V4 Acceptance Record

**State: PARTIAL / implementation in progress.** V4 is not marked complete or ready for merge. This record separates implemented behavior from evidence that still needs a live model, Docker/MySQL, or browser.

## Code scope

- React route `/app/:workspaceId/agent` with scoped in-memory conversation, markdown rendering, workspace result links, tool status, retry, candidate selection, and task preview/confirm/cancel states.
- Spring endpoints under `/api/workspaces/{workspaceId}/agent`; server-side membership checks; five allowlisted tools that reuse V3 knowledge and existing task/member/project services.
- Python internal `/internal/v1/agent/decide` using Ollama native tool schemas, strict Pydantic argument validation, service token, bounded context, and sanitized model failures.
- Flyway V10 pending action persistence, action ownership binding, expiry, one-time state, fixed stored parameters, transactional reuse of `TaskService`, and replay response.
- Synthetic 24-case real-model evaluation set and live endpoint runner.

## Acceptance matrix

| Requirement | State | Evidence / limitation |
|---|---|---|
| Current workspace is authoritative; read tools use tenant-scoped services | Implemented; integration evidence pending | Spring principal/membership and workspace-scoped repository/service methods; MySQL HTTP tests still required |
| Search only current active knowledge revision | Implemented through V3 service | Reuses `WorkspaceKnowledgeService.search`; V3 contract unchanged |
| Emails and credentials stay out of model context | Implemented | Minimal task/member projections; inspect final test coverage before review |
| Model chooses among five native tools; no arbitrary tools | Python and Java unit tests added; Java suite passes | Allowlist, tool-call validation, and Java dispatch rejection are covered; actual local model selection accuracy NOT RUN |
| Create/update need explicit human confirmation | Implemented; database test pending | Fixed V10 pending payload and separate authenticated confirm endpoint |
| Repeated confirmation cannot duplicate a successful write | Replay unit test passes; concurrent MySQL test NOT RUN | Stored terminal result is replayed; pessimistic action lock still needs Testcontainers concurrency proof |
| Snapshot change, expiry, removal, wrong owner/workspace are rejected | Expiry, removal, wrong owner/workspace, and changed-task snapshot unit tests pass | Snapshot comparison and terminal states; database/RBAC cases remain |
| Session response isolation on account/workspace changes | Implemented; component test NOT RUN | Route key includes user/workspace and effect aborts in-flight request |
| Desktop/tablet/mobile browser and keyboard behavior | NOT RUN | Vite could not read/transform local source modules; app root stayed blank |
| Tool selection, argument validity, latency and multi-step completion | IN PROGRESS | See [V4 Agent evaluation](V4_AGENT_EVALUATION.md); the free local `qwen3:4b` pull is running in the existing V3 Ollama container, but the held-out evaluation has not run |
| End-to-end JWT, MySQL, ActivityLog, source navigation | NOT RUN | Requires isolated test resources and live local model |
| Java unit tests | PASS | `MAVEN_OPTS="-javaagent:...byte-buddy-agent-1.17.5.jar" mvn -q -DforkCount=0 test`: 70 tests passed, including Agent tool allowlist, tenant-scoped lookup, missing-project clarification, expiry, ownership, replay, status-only update, and stale snapshot cases |
| `mvn clean verify` integration phase | BLOCKED | Compilation and unit tests passed. Docker Desktop is running and its CLI/API report healthy containers, but Testcontainers Java receives HTTP 400 with empty Docker info fields from `/info`; the existing V2/V3 HTTP tests cannot initialize |
| Python dependency lock and Ruff | PASS | `UV_CACHE_DIR=/private/tmp/opspilot-uv-cache uv lock --check` passed; `ruff check app tests scripts` passed |
| Python pytest | BLOCKED | Pytest stalled during collection while Python read a local AnyIO file (`Errno 60: Operation timed out`); no tests were collected |
| Frontend tests, lint, build | NOT RUN | Vitest workers timed out reading local files; TypeScript/build did not finish. Vite reported `ETIMEDOUT: read` while transforming React modules |
| Git branch, push, CI against final HEAD, PR | Local branch created; push blocked pending auth | `feat/v4-agent-tool-calling` is based on the verified V3 merge `f757650e4c8806720d87faec0c302ef58f39b0b9`. GitHub App branch creation returned `403 Resource not accessible by integration`; local `gh auth status` still reports an invalid token. `git diff --check` passes. No remote branch, PR, or final-head CI is claimed. |

## Security / failure review

Implemented guards include strict unknown-field rejection, tool allowlists in two services, bounded model turns, exact-workspace queries, no direct Python database access, stored approval arguments, action ownership checks, and safe Markdown rendering. Java unit coverage verifies unknown-tool rejection, workspace-scoped project lookup, missing-project clarification, expired/removed/wrong-owner actions, replay, stale task snapshots, and status-only approval. V4 still needs database-backed evidence for cross-workspace/JWT/tenant boundaries, prompt injection, parallel confirmation, late responses, dependency outages, and wrong-resource cases. Do not treat prompt text, unit tests, or an HTTP stub as that evidence.

## Remaining blockers

1. Restore GitHub write authorization to push the local feature branch and open a reviewable PR. The GitHub App currently returns 403 for branch creation and local GitHub CLI auth is invalid; the local branch has been created from the verified V3 merge.
2. Resolve the Testcontainers/Docker `/info` incompatibility and run MySQL/Redis integration acceptance; Docker Desktop and the existing V3 services are running, and the original MySQL container and `opspilot_mysql_data` volume were preserved.
3. Finish pulling and exercise the configured Qwen3 model locally, run the held-out evaluation, and record failures without special-casing prompts.
4. Run MySQL/Redis Testcontainers acceptance, concurrent approval tests, and the real browser checks at 1440×900, 820×1180, and 390×844.
5. Rerun all CI checks against the final PR HEAD. Do not merge in this task.
