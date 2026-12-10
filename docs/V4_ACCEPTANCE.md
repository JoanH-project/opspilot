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
| Java unit tests | PASS locally | All 72 Surefire tests passed in `MAVEN_OPTS="-javaagent:...byte-buddy-agent-1.17.5.jar" mvn -q -DforkCount=0 clean verify`, including preview replay, action confirmation, and model text without a tool call not invoking the write service. |
| V4 Spring HTTP / JWT / MySQL 8.4 / Redis | Added; NOT RUN locally | `V4AgentHttpBoundaryIT` covers workspace-scoped task/member/document results, preview-before-write, create/update confirmation, 10 concurrent same-turn previews, 10 concurrent confirmations, replay, cancellation, changed snapshots, expiry, rejoin invalidation, foreign action IDs, unsupported tools, and AI outage. The complete Maven command exited at Failsafe: the Docker daemon/socket is absent, and this managed local test environment also denied binding the loopback HTTP stub. Final-head GitHub Backend CI is required to execute these assertions. |
| AI HTTP stub protocol tests | Added; local pytest blocked | `ai-service/tests/test_agent.py` covers native response parsing, JSON-string arguments, null/empty calls, multiple calls, malformed calls, history/result pairing, authentication, and sanitized Ollama failure. Local pytest stalled before collection while reading the installed AnyIO package; no local Python test result is claimed. |
| Real Ollama model evaluation | BLOCKED | The previous Qwen2.5 1.5B run returned HTTP 200 for 16/24 and selected the right tool for 13/24 (54.17%); it had five HTTP 502 and three HTTP 503 responses. The configured `qwen3:4b` has no successful evaluation. This host is an 8 GB M1 MacBook Air; Docker Desktop is installed but its daemon/socket is not running, and neither an Ollama CLI nor Ollama app is installed. Current Docker memory and Ollama model/quantization/resident-memory data could not be queried, so the earlier loader termination cannot be attributed to one exact cause here. |
| New independent decision set | Added; NOT RUN | `agent_generalization.json` contains 24 separate English/Chinese cases. No results are reported because no local model service is available. |
| React component tests | PASS locally | `npm ci` completed; `npm test` passed 36 tests, including the workspace date assertion made timezone-independent. |
| Frontend lint and build | PASS locally | `npm run lint` passed. `npm run build` passed TypeScript and Vite production build. `npm ci` emitted transitive Node engine warnings under local Node 24.2.0. |
| Real browser E2E at 1440×900, 820×1180, 390×844 | NOT RUN | The actual JWT/MySQL/AI stack is unavailable. Component tests do not substitute for browser E2E. |
| Full Java `mvn clean verify` | PARTIAL locally | Initial forked run hit Java 26 / Mockito inline-agent attach errors. The agent-enabled `-DforkCount=0` run passed all 72 Surefire tests, then failed to initialize the three Failsafe Testcontainers classes due unavailable Docker and local loopback bind restrictions. GitHub Backend CI must run the complete suite on the final head. |
| Python lock / Ruff | PASS for changed files | `uv lock --check` passed with `UV_CACHE_DIR=/private/tmp/opspilot-v4-uv-cache`; targeted Ruff passed. Full pinned-tool Ruff and pytest results must be confirmed in final-head AI Service CI. |
| `git diff --check` | PASS locally | No whitespace errors in the current changes. |

## Evidence boundaries

- The new Spring acceptance class uses an AI HTTP stub for model decisions and search hits. Its JWT, Spring service calls, MySQL rows, Flyway migrations, Redis connection, activity rows, ownership checks, and database lock behavior are real within Testcontainers; it does not validate model quality or Qdrant/Ollama retrieval.
- Python protocol tests validate serialization and parsing only. They are not model evaluations.
- The model decision runner never invokes business write services. It reports tool-selection and argument-validation results only; end-to-end task completion, references, unconfirmed writes, and duplicate writes are separate acceptance dimensions.
- The browser checks require a live authenticated application and remain NOT RUN until an actual browser run produces evidence.

## Remaining acceptance blockers

1. Run the original and new evaluation sets against the configured local Ollama model. Meet the 95% request-success target and 21/24 original correct-tool target; report every failed sample. Qwen3 4B has no measured result.
2. Run final-head GitHub Backend CI so the new MySQL/Redis HTTP and concurrency tests execute. Inspect actual MySQL lock outcomes and fix any conflict or duplicate write before review.
3. Run prompt-injection, wrong-workspace, model-failure, and false-completion cases against the real model. Backend writes remain confirmation-gated, but real-model wording has not been evaluated here.
4. Run the authenticated browser flow at all three required viewport sizes, including confirmation retry, workspace/account switches, keyboard interaction, and malicious Markdown.
5. Verify all three workflows and the PR head after committing and pushing this follow-up. Keep PR #11 Draft and do not merge.

Until those items have evidence, V4 remains **BLOCKED / not ready for human review**.
