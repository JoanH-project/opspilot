# V5 AI Engineering Acceptance

Updated 2026-12-15 from the `feat/v5-ai-engineering` worktree based on merged V4 `e9c95b8bb7c9a043a74e799ac0f2ce0bac563349`.

## Decision

**Engineering implementation: `V5_ENGINEERING_CANDIDATE`, with live RAG/trace acceptance incomplete. Agent model quality: `AGENT_MODEL_QUALITY_BLOCKED`.** The automated Java, Python, and Frontend suites pass. The constrained host has no loaded Agent model and the frozen real-model gates remain unmet. No new Agent model inference was attempted. A live Spring → FastAPI → Ollama trace and current RAG metrics have not been demonstrated in this V5 run, so this record does not claim full end-to-end acceptance or authorize enabling Agent reasoning.

`APP_AGENT_ENABLED=false` remains the default and is enforced in Spring. The Agent remains unsuitable for ordinary users until a local model passes the frozen selection, reliability, and security gates.

## Engineering evidence

| Area | Result | Evidence and boundary |
|---|---|---|
| Agent and RAG evaluation tooling | Implemented; runner formatting covered | `ai-service/scripts/run_evaluation.py` runs frozen Agent suites and/or the existing synthetic RAG corpus. It writes JSON and Markdown with code/data hashes, per-case outcomes, failure categories, latency, and available model usage. It excludes prompts, raw model prose, and tool argument values. The Agent runner computes the frozen quality gate separately from its execution-completion status. |
| Structured tool decision | Implemented; service regression tests pass | `native_tools` and `json_schema` share strict Pydantic argument validation. A protected internal evaluation request can vary decision mode and context budget per run. The Java product client does not send overrides. No real-model comparison was run. |
| Context engineering | Implemented; Python and Java regressions pass | Serialized user/assistant/tool messages and tool-call arguments are budgeted. Old user context and complete older tool cycles are removed first. Untrusted tool results are shortened or replaced with an explicit omission marker. The current user message and tool arguments are not rewritten. |
| Trust and authorization | Regression tests pass | Browser-supplied assistant/tool history is discarded by Spring. Tool calls remain allowlisted and server-validated. Model text cannot report a successful write; Spring answers from server-owned tool outcomes. A write after returned tool data remains blocked. Malicious paired tool-result coverage verifies protocol parsing without treating the fixture as model evidence. |
| Failure recovery | Regression tests pass | One bounded retry applies only to connection-establishment failures. Timeouts, HTTP errors, invalid decisions, and tool failures are surfaced as failures. Writes are not automatically retried. |
| Metrics and tracing code | Implemented; local full-stack trace not verified | Spring observations, action counters, request/trace/span correlation, FastAPI server spans, and HTTPX Ollama spans are configured. Request IDs and per-request outcomes are trace/log fields, never metric labels. Trace sampling defaults to zero. The optional Jaeger viewer is loopback-only and in-memory. A verified Spring-to-FastAPI-to-Ollama trace remains outstanding. |
| V3 RAG | Unchanged; evaluation blocked by local resource cap | No retrieval code, corpus labels, thresholds, or Flyway migrations changed. An isolated E5/Qdrant attempt used the existing cache read-only, a volume-free temporary Qdrant, and a 768 MiB evaluator cap. The child process received signal 9 after 14.079 seconds before producing metrics. No `OOMKilled` status was captured, so the exact kill cause is unconfirmed. The temporary Qdrant and network were removed. See [the captured attempt](evaluation/v5-rag-capacity-20261216T005755Z.md). |
| Browser and product UI | No UI changes | Frontend sources are unchanged. This phase does not include browser UX acceptance or visual redesign. |

## Automated test results

- **Backend:** `mvn clean verify -Dapi.version=1.44` passed, with 78 unit tests and 17 Testcontainers integration tests. MySQL 8.4 and Redis Testcontainers ran in disposable test containers. The Docker API option is needed for this local daemon and does not change CI configuration.
- **AI Service:** `uv lock --check`, Ruff, and pytest passed. `42 passed`, with one expected local-Qdrant warning that payload indexes are unavailable in its in-memory local client. FastAPI protocol tests use controlled HTTP clients for parser/error paths and do not represent real-model results.
- **Frontend:** `npm ci`, 38 tests, lint, and production build passed. Local Node was 24.2.0, below the lockfile dependencies' declared Node 24.15+ engine, so npm emitted engine warnings. GitHub Frontend CI uses Node 22. The install reported 13 existing npm audit findings (11 moderate, 1 high, 1 critical); no dependency update was made in this backend/AI-focused phase.
- **Repository hygiene:** `git diff --check` and all final CI checks are recorded in the PR after push.

The added evaluator signal-classification regression is included in the 42 passing AI Service tests.

During the bounded RAG attempt, Docker also OOM-killed the already-running V4 E2E AI container (`exit 137`, `OOMKilled=true`). It was restarted without changing its read-only model-cache mount. Its `/healthz` returned HTTP 200 after recovery. Database, Redis, and Qdrant containers and their persistent volumes were left untouched. No further resource-intensive local evaluation is appropriate on this running stack.

## Agent Model Quality Acceptance

**Status: `BLOCKED_FOR_MODEL_CAPACITY`.** V5 preserved the frozen datasets and V4 gates unchanged. The existing real-model reports remain the latest available evidence:

| Real model and route | Original selection | Generalization selection | Request success | Outcome |
|---|---:|---:|---:|---|
| Qwen2.5 1.5B via FastAPI | 15/24 | 19/24 | 18/24 and 21/24 | Fails quality and original request-success gates |
| Qwen3 1.7B Q4 | 18/24 | 15/24 | See preserved V4 report | Fails both selection gates |
| Qwen3 1.7B Q8 | 6/13 observed | Not run | Not completed | Stopped with 394.44 s observed P95 |
| Qwen3 4B | Not run in V5 | Not run | Not run | Not qualified on this hardware |

The host is an 8 GB M1 MacBook Air. On the recorded Docker snapshot, the existing Docker VM was already using about 2.7 GiB of 3.83 GiB, with the V4 AI container near 1 GiB. No model was loaded in the V3 Ollama service, native host Ollama was unavailable, and a prior V4 inference had OOM-killed the AI container. V5 therefore did not repeat the 48-case suite or load a larger model. See [model capacity](V5_MODEL_CAPACITY.md), [evaluation definitions](V5_EVALUATION.md), and [preserved V4 results](V4_AGENT_EVALUATION.md).

No V5 cold/warm latency, context-budget quality comparison, mode-quality comparison, peak model memory, or full Agent business-completion score is claimed. The comparison harness is available for a later no-cost machine with measured headroom. A reasonable screening target is at least 16 GB total RAM with at least 8 GB remaining for inference after the operating system and application services. That is a candidate test environment, not a guarantee of quality.

## Required before enabling the Agent

1. Run both frozen 24-case suites with a real, locally hosted Ollama model. Both suites must meet their unchanged request-success and tool-selection gates.
2. Record cold/warm latency and a controlled process-memory peak. Compare native tools with JSON Schema and selected context budgets on the same qualified model.
3. Verify a real Spring → FastAPI → Ollama trace in the local Jaeger viewer, including one read tool and its bounded result. Verify that trace/log/metric data contain no credentials, prompts, document bodies, or personal data.
4. Re-run the real Spring/MySQL confirmation, replay, Workspace isolation, and security regression matrix. Keep all unauthorized and unconfirmed writes at zero.
5. Obtain Owner approval before changing `APP_AGENT_ENABLED` from its default-off state.
