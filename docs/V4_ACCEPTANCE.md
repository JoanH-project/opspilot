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
| Tool selection, argument validity, latency and multi-step completion | PARTIAL / NOT ACCEPTED | The local 24-case evaluation used `qwen2.5:1.5b-instruct` because the configured `qwen3:4b` loader was killed under the Docker memory limit. Qwen2.5 returned HTTP 200 for 16/24 cases; selection accuracy was 13/24 (54.17%), with five HTTP 502 and three HTTP 503 failures. No multi-step business flow was measured; see [V4 Agent evaluation](V4_AGENT_EVALUATION.md) |
| End-to-end JWT, MySQL, ActivityLog, source navigation | NOT RUN | Requires isolated test resources and live local model |
| Java unit tests | PASS | `MAVEN_OPTS="-javaagent:...byte-buddy-agent-1.17.5.jar" mvn -q -DforkCount=0 test`: 70 tests passed, including Agent tool allowlist, tenant-scoped lookup, missing-project clarification, expiry, ownership, replay, status-only update, and stale snapshot cases |
| `mvn clean verify` integration phase | PASS ON PREVIOUS HEAD; FINAL HEAD PENDING | Local Testcontainers Java still receives HTTP 400 with empty Docker info fields from `/info`. After updating the V3 acceptance fixture from Flyway 9 to 10, PR CI passed the backend verify step, including Testcontainers integration. A later frontend-only lint fix requires one final run against the updated PR head |
| Python dependency lock and Ruff | PASS | `UV_CACHE_DIR=/private/tmp/opspilot-uv-cache uv lock --check` passed; `ruff check app tests scripts` passed |
| Python pytest | BLOCKED | Pytest stalled during collection while Python read a local AnyIO file (`Errno 60: Operation timed out`); no tests were collected |
| Frontend tests, lint, build | PENDING RERUN | PR CI now passes all 36 tests and lint after removing the stale default-answer assertion and render-time ref write. Build then found a missing `references` property in an Agent test fixture; the fixture is fixed and latest-head CI must rerun. Local Vitest, lint, and build commands did not finish because local workers/file operations stalled |
| Git branch, push, CI against final HEAD, PR | Branch pushed; draft PR opened; final-head CI pending | `feat/v4-agent-tool-calling` is based on V3 merge `f757650e4c8806720d87faec0c302ef58f39b0b9`; implementation commit `2b4bc74` and subsequent verification fixes are on [draft PR #11](https://github.com/JoanH-project/opspilot/pull/11). The render-time ref correction and this CI record update still need to be pushed before the final checks. |

## Security / failure review

Implemented guards include strict unknown-field rejection, tool allowlists in two services, bounded model turns, exact-workspace queries, no direct Python database access, stored approval arguments, action ownership checks, and safe Markdown rendering. Java unit coverage verifies unknown-tool rejection, workspace-scoped project lookup, missing-project clarification, expired/removed/wrong-owner actions, replay, stale task snapshots, and status-only approval. V4 still needs database-backed evidence for cross-workspace/JWT/tenant boundaries, prompt injection, parallel confirmation, late responses, dependency outages, and wrong-resource cases. Do not treat prompt text, unit tests, or an HTTP stub as that evidence.

## Remaining blockers

1. Push the test-fixture corrections and confirm CI against the updated PR #11 head. Keep PR #11 as a draft and do not merge in this task.
2. Resolve the Testcontainers/Docker `/info` incompatibility and run MySQL/Redis integration acceptance; Docker Desktop and the existing V3 services are running, and the original MySQL container and `opspilot_mysql_data` volume were preserved.
3. Resolve the local memory limit for the configured Qwen3 model and run the held-out evaluation. Treat the Qwen2.5 fallback result as diagnostic only; its 54.17% tool-selection result is below acceptance.
4. Run MySQL/Redis Testcontainers acceptance, concurrent approval tests, and the real browser checks at 1440×900, 820×1180, and 390×844.
5. Rerun all CI checks against the final PR HEAD. Do not merge in this task.
