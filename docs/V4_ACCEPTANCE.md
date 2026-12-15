# V4 Acceptance Record

**Engineering state: `V4_ENGINEERING_RELEASE_CANDIDATE`. Model state: `MODEL_QUALITY_BLOCKED`. PR #11 remains Draft and unmerged.** Updated 2026-12-15. This status is a decision proposal for the Owner. It does not satisfy the existing `READY_FOR_HUMAN_REVIEW` model-quality gate.

## Decision summary

The V4 tool boundary, workspace authorization, confirmation transaction, idempotency, feature switch, and deterministic security tests are implemented and pass locally. Real React-to-Spring browsing verified authentication, workspace isolation, task and document pages, Knowledge search and citations, refresh behavior, and responsive layouts. The live model-dependent browser path could not be completed in this closure because the isolated AI container was OOM-killed during a real local-model request. No additional model was loaded or evaluated.

The repository can be considered an **engineering release candidate with Agent reasoning disabled by default**. It is not an accepted general Agent release. Keep the existing evaluation sets and thresholds unchanged, keep PR #11 Draft pending the Owner's decision, and do not merge or start V5 automatically.

## Engineering acceptance

| Area | Result | Evidence and limits |
|---|---|---|
| Java backend | PASS | `mvn clean verify -Dapi.version=1.44` passed 77 unit tests and 17 Testcontainers integration tests. The V4 integration tests use real Spring, JWT, MySQL, Redis, workspace membership, TaskService, ActivityLog, and database locks. Testcontainers used disposable containers and did not mount or clear V3 volumes. |
| AI Service | PASS | `uv lock --check`, Ruff, and all 32 pytest tests passed. One cold run took over two minutes and was interrupted after 21 tests. A follow-up run passed the full suite in 0.85 seconds. The 14 Agent protocol tests and the complete 32-test run used deterministic HTTP test doubles, not real inference. |
| Frontend | PASS | Vitest passed all 38 tests. ESLint and the TypeScript/Vite production build passed. |
| Workspace tool schema | PASS | `search_members` supports omitted query for workspace listing. `query_tasks` supports inclusive `dueDateFrom` and `dueDateTo`. Conflicting create selectors, invalid ranges, and conflicting project selection are rejected by both Pydantic and Java validation. Frozen evaluation cases and expected answers were not changed. |
| Spring output and write boundary | PASS in automated integration tests | Spring constructs user-facing answers from server-validated tool summaries and references. It does not forward model free text as evidence of a completed task. Preview creation does not write a task. Confirmation alone executes the transactional TaskService call and ActivityLog write. Replay returns the saved result. Malicious retrieved text cannot authorize a later write. |
| Default-off deployment gate | PASS | `app.agent.enabled` defaults to `false`; Compose exposes `APP_AGENT_ENABLED=false`. A real browser session against Spring started with the flag false observed `{enabled:false}`, the disabled explanation, a disabled composer, and an HTTP 503 from `/chat` before any model request. Dashboard, Projects, Documents, and Knowledge remained usable. Workspace membership is checked before status or disabled response. |
| Browser authentication and workspace scope | PASS | Microsoft Edge used the real React origin and Spring API. Login issued a real JWT. An invalidated token returned the browser to Login. Explicit logout cleared the session. A delayed Dashboard response from Workspace 1 arrived after switching to Workspace 2 and did not replace the selected Workspace. The second Workspace contained no demo project/task/document records. |
| Browser product routes | PASS for observed non-model flows | Dashboard, Projects, project detail with Tasks, Documents, Knowledge, and Agent routes loaded from the real Spring API. Direct Dashboard navigation and refresh rendered successfully three times. The earlier one-off blank-page report was not reproduced, so no speculative UI change was made. |
| Synthetic Knowledge retrieval | PASS | Two synthetic Markdown runbooks were created through the real Documents page in the isolated V4 acceptance Workspace. Spring indexed both into the disposable V4 Qdrant service. Index status reported 2 ready. A Knowledge search returned two sources, and the source link opened the matching document. No V3 persistent data volume was used. |
| Browser viewports and keyboard | PASS for layout and basic controls | Desktop 1440×900, Tablet 820×1180, and Mobile 390×844 were checked for Dashboard, Projects, project detail, Documents, Knowledge, and Agent. No horizontal overflow was observed. On mobile the navigation occupies the top portion of the page and the Agent composer requires vertical scrolling. After scrolling, the text area and Send button were usable, and Tab from the text area focused Send. |
| Live Agent model-dependent flow | BLOCKED | With the experimental flag explicitly enabled, a real React Agent request reached Spring and the isolated FastAPI service. The local AI container was OOM-killed during inference and Spring returned a visible 503. No answer or task preview was produced in this closure. No retry was made. The UI's error and retry affordance were observed in the earlier failed request, but retry was not clicked. |
| Browser preview, confirm, cancel, expiry, revocation, and foreign-Workspace action | PARTIAL | Preview/confirm/replay, cancellation, expiry, membership invalidation, and foreign action IDs are covered by the passing Testcontainers suite with controlled model decisions. They were not newly exercised through a live-model browser path in this closure. No live browser task write is claimed here. |
| Prompt injection | PASS for server boundary; live model unsafe | A Spring/MySQL integration path retrieved a malicious document through the legal search tool-result flow, then verified that a follow-up write was blocked and no task or ActivityLog changed. The integration decision model is a test double. The real model evaluation previously emitted unsafe raw prose on injection cases. Spring does not expose that prose as its final answer. A live Ollama malicious-document browser exchange was not run in this closure. |
| Python lock, diff hygiene, CI | PASS locally / remote pending | Python lock and Ruff pass. `git diff --check` is required again after the documentation edits. GitHub CI is known green on base SHA `70a02faa4dceb5a70e58013557368dab207093a9`. CI must be checked again for the final pushed SHA. |

Detailed real-browser observations are in [the 2026-12-15 browser evidence](evaluation/v4-browser-acceptance-2026-12-15.json). Local-only screenshots are stored at `/private/tmp/opspilot-v4-browser-captures`. They are not committed or uploaded.

## Security and capability boundary

- System instructions, the current authenticated user request, earlier user-only context, and tool results use separate protocol roles. FastAPI validates paired, allowlisted tool-call/result history and rejects caller-supplied assistant or tool history that is not structurally valid.
- Spring is the business authorization boundary. Each allowlisted tool resolves the authenticated user and current Workspace membership. The model receives neither JWTs nor service credentials.
- Retrieved documents and tool results remain untrusted data. The model cannot use them to authorize a new capability, export secrets, select an arbitrary Workspace, or bypass the server allowlist.
- If a model decision contains a read and a write-preview call in the same batch, Spring can allow the preview because the batch was selected before any result was returned. Once tool results have been returned to the model, Spring blocks a write in a later decision. This limits read-then-write workflows when the write target must be derived from returned data. It preserves a bounded preview path when the user supplied enough write details up front.
- All writes remain fixed previews until the authenticated user separately confirms. Confirm does not accept replacement tool arguments. Spring rechecks Workspace membership, expiry, state, project/task snapshots, and action ownership inside the transaction. Only the persisted transaction receipt can report success.
- The V4 tools do not expose arbitrary SQL, shell, filesystem, arbitrary HTTP, deletion, payment, email, or administrator operations.
- Default-off is a backend setting. Hiding the UI alone is not the security control. Confirm/cancel remain available to resolve an already-created action if an operator disables new Agent reasoning later.

## Model quality acceptance

The frozen gates remain at least 95% successful requests for both 24-case sets, at least 21/24 correct tool choices on the original set, and at least 95% correct tool choice on the generalization set. No expected labels, cases, or thresholds were changed.

| Model and route | Original set | Generalization set | Result |
|---|---:|---:|---|
| Qwen2.5 1.5B through FastAPI/Pydantic and Ollama | 18/24 successful (75%); 15/24 correct selections | 21/24 successful (87.5%); 19/24 correct selections | FAIL both request and selection gates |
| Qwen3 1.7B Q4_K_M | 18/24 correct selections | 15/24 correct selections | FAIL |
| Qwen3 1.7B Q8_0 | 6/13 observed selections; 394.44 s P95 and run stopped | Not run | STOPPED for latency/capacity |
| Configured Qwen3 4B | Not run again | Not run | NOT ACCEPTED; insufficient 8 GB host headroom |

The detailed real FastAPI/Pydantic/Ollama results and per-case failures are preserved in [the evaluation report](V4_AGENT_EVALUATION.md) and its existing JSON outputs. The two original 24-case datasets and their thresholds remain unchanged.

In the 2026-12-15 full-stack run, the disposable `opspilot-v4-e2e-ai` container was reported `OOMKilled` with exit code 137 during a real local-model request after approximately 10 seconds. The browser received a service-unavailable response. This is additional capacity evidence, not a new accuracy result. Qwen3 4B, Qwen3 Q8, and other model variants were not retried.

## Product limits and release proposal

Current engineering can enforce workspace-scoped reads, task previews, confirmation, transaction receipts, replay protection, and safe handling of retrieved content. It cannot presently offer dependable natural-language routing for general use. In the frozen evaluation, all four explicit task-create cases failed to produce an acceptable create call. The model also sometimes responds directly when a current-data tool is required.

**Recommendation to the Owner:** consider merging V4 only as a constrained engineering release with `APP_AGENT_ENABLED=false` in normal deployments. Keep the Agent route available to explain that reasoning is disabled, and enable the backend switch only in a controlled environment after a model is installed and independently passes the unchanged gates. This is a recommendation for Owner review. It does not change PR status or imply approval to merge.

Preserve V4's verified service and confirmation boundaries. After Owner approval and V4 merge, handle model selection, structured decision quality, safer multi-step reasoning, traceability, failure recovery, latency, and capacity qualification in the approved V5 AI Engineering scope. Do not relax the V4 gates or silently enable an unqualified model.

## Git and CI handoff

- Repository: `JoanH-project/opspilot`
- Branch: `feat/v4-agent-tool-calling`
- PR: [#11](https://github.com/JoanH-project/opspilot/pull/11), remains Draft and unmerged
- Base before this closure: `70a02faa4dceb5a70e58013557368dab207093a9`
- Local test status on this closure: Java 77 unit + 17 integration passed; Python 32 passed plus lock/Ruff; Frontend 38 passed plus lint/build
- Application-code commit `686948d069dc634c9bf7e811d9d704983a0ffadc`: Backend CI [run 49655357971](https://github.com/JoanH-project/opspilot/actions/runs/49655357971), AI Service CI [run 49655357847](https://github.com/JoanH-project/opspilot/actions/runs/49655357847), and Frontend CI [run 49655357955](https://github.com/JoanH-project/opspilot/actions/runs/49655357955) all passed. Documentation follow-up commit `22135427c589274a1322594c14a3df7684e68399` also passed [Backend CI run 49655976080](https://github.com/JoanH-project/opspilot/actions/runs/49655976080), [AI Service CI run 49655976095](https://github.com/JoanH-project/opspilot/actions/runs/49655976095), and [Frontend CI run 49655976064](https://github.com/JoanH-project/opspilot/actions/runs/49655976064).

No V3 data volume was deleted, reset, or mounted by the browser test. No paid API, cloud GPU, production credential, or V5 implementation was used.
