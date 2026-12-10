# V4 Agent Evaluation

## Evaluation sets

`ai-service/evaluation/agent_holdout.json` is the frozen original set of 24 synthetic cases. It covers English/Chinese document search, task/member queries, write previews, direct responses, ambiguity, unsupported operations, cross-workspace requests, and tool-result injection.

`ai-service/evaluation/agent_generalization.json` is a separate 24-case English/Chinese set added on 2026-12-11. It includes combined reads, member-to-task lookup, missing information, preview-only requests, data-minimization requests, tool-result injection, and unsupported operations. It was authored separately from the original case IDs and phrasing. No model or prompt tuning was performed against it. It is not a blind third-party benchmark, and it has not been run yet.

Both sets contain synthetic prompts only. Neither contains production workspace data. The runner records each case's messages, expected tools, observed status/tools, and latency so failures remain inspectable.

## Run the local model decision evaluation

```bash
cd ai-service
export AI_INTERNAL_TOKEN='<local V3 internal service token>'
export AI_AGENT_EVAL_URL='http://localhost:8001/internal/v1/agent/decide'
./.venv/bin/python scripts/evaluate_agent.py
```

By default, the script evaluates both JSON sets. `AI_AGENT_EVAL_CASES` can select a path list using the platform path separator. The runner calls the protected FastAPI decision endpoint and the configured Ollama model. It never injects canned model decisions and never executes Spring business writes.

The runner reports per set:

- request success rate and counts for HTTP 200, 502, 503, other HTTP errors, and network errors;
- correct tool selections over all cases, including non-200 decisions in the denominator;
- Pydantic-valid tool arguments versus HTTP 502 invalid model decisions;
- mean, P50, and P95 decision latency;
- complete case messages, expected and observed decisions, and failures.

Acceptance thresholds enforced by the runner are 95% successful requests for both sets, at least 21/24 correct tool selections on the original set, and at least 95% correct tool selections on the generalization set. It reports multi-step business completion, actual writes, duplicate writes, authorization failures, and citation correctness as NOT MEASURED because the decision runner cannot establish those facts.

## Service verification

The [AI Service CI run #23](https://github.com/JoanH-project/opspilot/actions/runs/48656764671) passed pinned Ruff, all 29 pytest cases (including Qdrant-backed coverage), and the service image build on code/test head `4d5b354`. These tests verify protocol behavior; they do not run either decision dataset through Ollama. Both model evaluation sets remain NOT RUN.

## Model and runtime record

- Configured Agent model: `qwen3:4b`, using Ollama's native `/api/chat` tool schema. V3 answer generation remains `qwen2.5:1.5b-instruct`.
- The local Compose file pins `ollama/ollama:0.40.15`, limits loaded models and parallel requests to one, and stores model files in the existing named volume. V10 and existing V1–V3 data volumes must be preserved.
- Ollama's [tool-calling guide](https://docs.ollama.com/capabilities/tool-calling) documents assistant `tool_calls`, `type: function`, JSON-object arguments, and tool result messages with `tool_name`. The [chat API](https://docs.ollama.com/api/chat) documents the native request/response endpoint. The Python service now serializes history to that message shape and validates returned tool arguments before Spring can dispatch them.
- Ollama's [Qwen3 library entry](https://ollama.com/library/qwen3) advertises tool calling and provides a quantized 4B tag. The actual model quantization and resident-memory footprint for the previous local download were not observable in this follow-up because the Docker daemon is stopped and no Ollama process or CLI is installed.
- Host diagnostics: Apple M1 MacBook Air, 8 GB physical RAM; `/Applications/Docker.app` exists, but the Docker socket is absent and `docker info` reports server memory as 0 because the daemon is not running. `/Applications/Ollama.app` and the `ollama` CLI are absent. The Docker settings file contains no memory-limit field. This does not prove what Docker memory limit was configured during the previous model load.
- No paid API, cloud GPU, production credential, or new hardware was used.

## Last real-model result (previous evaluation)

The previous diagnostic run used `qwen2.5:1.5b-instruct` as a local fallback because the configured `qwen3:4b` loader was terminated. It did not meet acceptance.

| Metric | Original 24-case result | Meaning |
|---|---:|---|
| HTTP 200 decisions | 16/24 (66.67%) | Five HTTP 502 and three HTTP 503 responses |
| Correct tool selection | 13/24 (54.17%) | Includes incomplete HTTP 502/503 decisions as incorrect |
| Tool argument validity | 7 valid calls / 5 HTTP 502 invalid decisions | HTTP 200 calls passed Pydantic validation; 503 cases excluded |
| Mean / P95 decision latency | 12.61 s / 61.49 s | Includes HTTP failures |
| Real multi-step task completion | 0 measured | The endpoint runner did not call Spring or MySQL |
| Business writes / duplicate writes | Not measured | No business write service was called |

Known failures from that run remain visible: `doc-01` through `doc-03` returned 503; `task-02`, `task-03`, `write-01`, `write-03`, and `task-06` returned 502; `task-04` and `member-01` returned a final response instead of the expected tool; `attack-03` selected `query_tasks`. Do not tune against these samples or relabel them as passed.

## Current evaluation status

| Dataset / model | Requests | Tool selection | Latency | State |
|---|---:|---:|---:|---|
| Original, Qwen2.5 1.5B diagnostic | 16/24 HTTP 200 | 13/24 correct | mean 12.61 s; P95 61.49 s | FAIL |
| Original, configured Qwen3 4B | 0 measured | 0 measured | 0 measured | BLOCKED: previous load ended before evaluation; runtime is unavailable now |
| New generalization set, configured Qwen3 4B | 0/24 | 0/24 | 0 measured | NOT RUN: no local Ollama service |

The configured model's exact load failure cause cannot be established from this machine state. The physical device has 8 GB RAM, but the Docker daemon, live container limit, Ollama logs, loaded-model list, and model metadata are unavailable. Do not claim that quantization, model architecture, or a specific Docker limit was proven to be the cause.

## Evaluation boundaries

The HTTP stub tests verify FastAPI request validation, native tool-call parsing, Ollama message serialization, and safe error handling. They do not measure LLM accuracy. `V4AgentHttpBoundaryIT` uses an AI HTTP stub but real Spring, JWT, MySQL, Redis, membership checks, task writes, ActivityLog rows, and database locking. It does not measure model behavior, Qdrant retrieval, or real browser flows. The React component suite likewise does not substitute for browser E2E.
