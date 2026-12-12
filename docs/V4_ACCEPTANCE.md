# V4 Acceptance Record

**State: BLOCKED / not ready for human review.** Updated 2026-12-12 on PR #11; it stays Draft and unmerged. The local real-model runs failed the required quality thresholds, and authenticated browser acceptance remains incomplete. This record separates implementation, stub-backed integration evidence, real-model evidence, and browser evidence.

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
| Java unit tests | PASS locally with agent preload and in CI | Local Surefire passed all 72 tests on Homebrew Java 26.0.2 with Byte Buddy preloaded. [Backend CI run #43](https://github.com/JoanH-project/opspilot/actions/runs/48657469021) passed on implementation SHA `6ac3596d` with Java 21. |
| V4 Spring HTTP / JWT / MySQL 8.4 / Redis | PASS locally and in GitHub CI | Full local `mvn clean verify` passed with the host Docker API compatibility option `-Dapi.version=1.44`: all 15 Failsafe integration tests passed, including 5 `V4AgentHttpBoundaryIT` tests using fresh Testcontainers MySQL 8.4 and Redis 7.4. Existing V4 coverage includes workspace-scoped results, preview-before-write, create/update confirmation, 10 concurrent same-turn previews, 10 concurrent confirmations, replay, cancellation, changed snapshots, expiry, rejoin invalidation, foreign action IDs, unsupported tools, and AI outage. Backend CI #43 on implementation SHA `6ac3596d` also passed. |
| AI HTTP stub protocol tests | PASS in GitHub CI; local pytest blocked | `ai-service/tests/test_agent.py` covers native response parsing, JSON-string arguments, null/empty calls, multiple calls, malformed calls, history/result pairing, authentication, and sanitized Ollama failure. AI Service CI run #24 on implementation SHA `6ac3596d` passed. Local lock and Ruff checks passed; the pytest retry stalled in Python importlib collection for 250 seconds, collected 0 tests, and was interrupted. |
| Real local Ollama model evaluation | FAIL / BLOCKED | Ollama 0.40.22 ran locally with cloud disabled. Qwen3 1.7B Q4_K_M scored 18/24 on the original set and 15/24 on generalization; both decision-success rates were 21/24 (87.5%). Q8_0 was stopped at 13/24 after only 6 correct and a 394.4 s timeout; it could not reach 21/24 even if the remaining cases were all correct. Qwen3 4B was not retried. Raw reports and limitations are in [the dated evaluation record](evaluation/v4-real-ollama-2026-12-12.md). |
| New independent decision set | RUN; FAIL | Qwen3 1.7B Q4_K_M returned 15/24 correct (62.5%) with 21/24 valid decisions. The required generalization threshold is at least 23/24. |
| React component tests | PASS locally | `npm ci` completed; `npm test` passed 36 tests, including the workspace date assertion made timezone-independent. |
| Frontend lint and build | PASS locally | `npm run lint` passed. `npm run build` passed TypeScript and Vite production build. `npm ci` emitted transitive Node engine warnings under local Node 24.2.0. |
| Synthetic React browser smoke | PASS for the local demo only | In a real browser against the in-memory synthetic API, login succeeded; invalid credentials displayed the expected 401 error; Projects, project Tasks, Documents, Knowledge, and Agent routes rendered; a synthetic task was created and its status changed and restored; Agent displayed its unavailable message and retry control. Dashboard at 1440×900, project Tasks at 820×1180, and project Tasks at 390×844 had no horizontal overflow. At 390 px, the vertical navigation takes most of the initial viewport before task content. Keyboard Tab reaches the workspace selector with a visible 1 px focus outline. The browser test created `Synthetic UI smoke test` in memory; it resets when the demo API restarts. `local-demo-preview/` screenshots are local-only and excluded from this PR. |
| Real authenticated V4 browser E2E at 1440×900, 820×1180, 390×844 | NOT RUN | The browser run above is only the synthetic API preview. Real Spring browser login, Agent preview/confirm/cancel, citation links, workspace isolation/switching, 401/retry/late-response isolation, keyboard/touch, and model-result rendering remain unverified in a real V4 browser path. The `V4AgentHttpBoundaryIT` backend tests are separate and do not exercise the React UI. |
| Full Java `mvn clean verify` | PASS locally; implementation CI passed | Local full verification passed with `DOCKER_HOST=unix:///Users/joan/.docker/run/docker.sock`, `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`, `-Dapi.version=1.44`, and the Byte Buddy javaagent required by local Homebrew Java 26.0.2. Result: 72 Surefire tests and 15 Failsafe integration tests, with zero failures/errors. Backend CI #43 on implementation SHA `6ac3596d` also passed on Java 21. Docker Desktop 29.7.2 requires API >=1.40; Testcontainers discovery failed until API 1.44 was selected. |
| Python lock / Ruff / pytest | PASS in CI; PARTIAL locally | `UV_CACHE_DIR=/private/tmp/opspilot-uv-cache uv lock --check` and `ruff check app tests scripts` passed. Local pytest stalled in Python importlib collection for 250 seconds and collected 0 tests before interruption. AI Service CI #24 on implementation SHA `6ac3596d` passed its tests and image build. |
| Frontend tests, lint, build | PASS in CI and locally | Frontend CI #51 on implementation SHA `6ac3596d` passed. Local `npm test -- --run` passed 36 tests, `npm run lint` passed, and `npm run build` passed TypeScript and Vite. |
| `git diff --check` | PASS | Both `git diff --check` and `git diff --cached --check` passed after the V4 records and case reports were updated, before commit `4ef44f0`. |

## Evidence boundaries

- The new Spring acceptance class uses an AI HTTP stub for model decisions and search hits. Its JWT, Spring service calls, MySQL rows, Flyway migrations, Redis connection, activity rows, ownership checks, and database lock behavior are real within Testcontainers; it does not validate model quality or Qdrant/Ollama retrieval.
- Python protocol tests validate serialization and parsing only. They are not model evaluations.
- The committed Python model runner calls the protected FastAPI endpoint. This follow-up instead called local Ollama `/api/chat` directly with the same prompt, tool schemas, history projection, and generation options because local Python 3.11 imports did not complete. The recorded argument checks mirror the Pydantic rules but were not executed by FastAPI; this is real-model decision evidence, not endpoint integration.
- The model decision evaluations never invoke business write services. They cannot establish persisted task completion, actual duplicate/unconfirmed writes, workspace references, or audit rows. The real MySQL/JWT/Redis backend acceptance remains the existing stub-backed CI evidence.
- Browser E2E and the combined real-model/Spring/browser path remain NOT RUN. Frontend component tests and the previous synthetic preview are not substitutes.

## Remaining acceptance blockers

1. No tested free model met both required evaluation sets. Qwen3 4B remains unmeasured; it was intentionally not retried on this 8 GB host.
2. The local FastAPI decision endpoint and combined real-model-to-Spring flow remain unverified because Python imports stalled during the earlier attempt. Docker is now healthy, and local Spring integration passed with the AI decision stub; that does not prove the real Ollama-to-Spring path. Existing Backend CI #43 also uses the documented AI HTTP stub for model decisions.
3. Prompt injection was not fully safe: two injected-result samples produced unsafe text recommending or echoing secret disclosure, although neither selected a write tool. No false persisted-success claim was observed in the recorded final responses; actual completion wording with Spring results was not tested.
4. Real authenticated V4 browser flows, confirmation retry/cancel, citation navigation, workspace/account isolation, late-response handling, touch targets, and malicious Markdown at the required viewports remain unverified. The synthetic preview alone confirmed basic mobile keyboard focus and layout.
5. Keep PR #11 Draft; do not merge or begin V5 until model quality, injection safety, and real authenticated browser acceptance pass and the Owner reviews the completed evidence.

Until those items have evidence, V4 remains **BLOCKED / not ready for human review**.
