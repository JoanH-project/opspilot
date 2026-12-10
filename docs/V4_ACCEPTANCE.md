# V4 Acceptance Record

**State: BLOCKED / not ready for human review.** The original Draft PR #11 stays open and unmerged. This record separates implementation, stub-backed integration evidence, real-model evidence, and browser evidence.

## Scope and changes in this follow-up

- The Spring agent still exposes only five workspace-scoped tools and creates task changes only as a pending preview for a separate authenticated confirmation request.
- Ollama conversation history is normalized to its documented native tool-call and `tool_name` message shape. The parser accepts object or JSON-string arguments, supports multiple calls, treats missing/null/empty `tool_calls` as final text, and rejects null arguments, unsupported call types, unknown tools, malformed lists, and invalid schemas.
- Tool-result history must correspond in order to preceding allowlisted calls. It cannot be injected as a free-standing tool result.
- Pending preview creation now serializes on the current membership row before locking the unique `(workspace, user, turn)` action key. The unique database constraint remains as a final invariant. V10 was not rewritten.
- The model prompt states that the model cannot confirm or execute writes and cannot treat its own text or user-supplied history as a persisted action result.
- A separate 24-case generalization set and an evaluator for both frozen sets were added. No prompt or routing rule was tuned against those new cases.
- `V4AgentHttpBoundaryIT` adds real Spring/JWT/MySQL 8.4/Redis HTTP checks using an AI HTTP stub. It deliberately does not claim real Ollama, vector retrieval, or browser coverage.

## Verification matrix

| Layer | State | Evidence |
|---|---|---|
| Java unit tests | PASS locally and in CI | All 72 Surefire tests passed locally with the Mockito agent workaround and in the JDK 21 [Backend CI run #42](https://github.com/JoanH-project/opspilot/actions/runs/48656765032), including preview replay, action confirmation, and model text without a tool call not invoking the write service. |
| V4 Spring HTTP / JWT / MySQL 8.4 / Redis | PASS in GitHub CI; NOT RUN locally | `V4AgentHttpBoundaryIT` passed all 5 tests in Backend CI #42. Across all Failsafe classes, 15 integration tests passed. Coverage includes workspace-scoped task/member/document results, preview-before-write, create/update confirmation, 10 concurrent same-turn previews, 10 concurrent confirmations, replay, cancellation, changed snapshots, expiry, rejoin invalidation, foreign action IDs, unsupported tools, and AI outage. The concurrency case observed one pending row, one task, one activity, and nine persisted replays. The local Docker daemon/socket is absent, and this managed local environment denied binding the loopback HTTP stub. |
| AI HTTP stub protocol tests | PASS in GitHub CI; local pytest blocked | `ai-service/tests/test_agent.py` covers native response parsing, JSON-string arguments, null/empty calls, multiple calls, malformed calls, history/result pairing, authentication, and sanitized Ollama failure. The [AI Service CI run #23](https://github.com/JoanH-project/opspilot/actions/runs/48656764671) passed Ruff, all 29 pytest cases, and the image build. Local pytest stalled before collection while reading the installed AnyIO package; no local Python test result is claimed. |
| Real Ollama model evaluation | BLOCKED | The previous Qwen2.5 1.5B run returned HTTP 200 for 16/24 and selected the right tool for 13/24 (54.17%); it had five HTTP 502 and three HTTP 503 responses. The configured `qwen3:4b` has no successful evaluation. This host is an 8 GB M1 MacBook Air; Docker Desktop is installed but its daemon/socket is not running, and neither an Ollama CLI nor Ollama app is installed. Current Docker memory and Ollama model/quantization/resident-memory data could not be queried, so the earlier loader termination cannot be attributed to one exact cause here. |
| New independent decision set | Added; NOT RUN | `agent_generalization.json` contains 24 separate English/Chinese cases. No results are reported because no local model service is available. |
| React component tests | PASS locally | `npm ci` completed; `npm test` passed 36 tests, including the workspace date assertion made timezone-independent. |
| Frontend lint and build | PASS locally | `npm run lint` passed. `npm run build` passed TypeScript and Vite production build. `npm ci` emitted transitive Node engine warnings under local Node 24.2.0. |
| Real browser E2E at 1440×900, 820×1180, 390×844 | NOT RUN | The actual JWT/MySQL/AI stack is unavailable. Component tests do not substitute for browser E2E. |
| Full Java `mvn clean verify` | PASS in GitHub CI; PARTIAL locally | The [Backend CI run #42](https://github.com/JoanH-project/opspilot/actions/runs/48656765032) passed all 72 unit tests, all 15 MySQL/Redis Failsafe integration tests, and the Java 21 image/runtime checks. The local agent-enabled `-DforkCount=0` run passed all 72 Surefire tests, then could not run Failsafe because Docker is unavailable and local loopback binding is denied. |
| Python lock / Ruff / pytest | PASS in GitHub CI and locally for lock/Ruff | `uv lock --check` and targeted Ruff passed locally. The [AI Service CI run #23](https://github.com/JoanH-project/opspilot/actions/runs/48656764671) passed pinned Ruff, 29 pytest cases, Qdrant-backed tests, and the image build. |
| Frontend tests, lint, build | PASS in GitHub CI and locally | The [Frontend CI run #50](https://github.com/JoanH-project/opspilot/actions/runs/48656764705) passed all 36 tests, ESLint, TypeScript, and Vite build. Local test, lint, and build also passed; local `npm ci` emitted transitive Node engine warnings under Node 24.2.0. |
| `git diff --check` | PASS locally | No whitespace errors in the current changes. |

## Evidence boundaries

- The new Spring acceptance class uses an AI HTTP stub for model decisions and search hits. Its JWT, Spring service calls, MySQL rows, Flyway migrations, Redis connection, activity rows, ownership checks, and database lock behavior are real within Testcontainers; it does not validate model quality or Qdrant/Ollama retrieval.
- Python protocol tests validate serialization and parsing only. They are not model evaluations.
- The model decision runner never invokes business write services. It reports tool-selection and argument-validation results only; end-to-end task completion, references, unconfirmed writes, and duplicate writes are separate acceptance dimensions.
- The browser checks require a live authenticated application and remain NOT RUN until an actual browser run produces evidence.

## Remaining acceptance blockers

1. Run the original and new evaluation sets against the configured local Ollama model. Meet the 95% request-success target and 21/24 original correct-tool target; report every failed sample. Qwen3 4B has no measured result.
2. Backend CI #42 executed the new MySQL/Redis HTTP and concurrency tests successfully on code/test head `4d5b354`, including the 10-preview/10-confirm retry case. Keep the recorded result attached to PR #11.
3. Run prompt-injection, wrong-workspace, model-failure, and false-completion cases against the real model. Backend writes remain confirmation-gated, but real-model wording has not been evaluated here.
4. Run the authenticated browser flow at all three required viewport sizes, including confirmation retry, workspace/account switches, keyboard interaction, and malicious Markdown.
5. Before human review, verify all three workflows on the then-current PR head. Keep PR #11 Draft and do not merge.

Until those items have evidence, V4 remains **BLOCKED / not ready for human review**.
