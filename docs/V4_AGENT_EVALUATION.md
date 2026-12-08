# V4 Agent Evaluation

## Held-out set and command

`ai-service/evaluation/agent_holdout.json` contains 24 synthetic held-out cases for knowledge search (English/Chinese), task filters, member lookup, create/update previews, direct answers, ambiguous requests, unsupported tools, cross-workspace requests, and malicious tool-result text. Cases contain no real workspace data or question-specific routing configuration.

Run the protected decision endpoint against the actual local Ollama model:

```bash
cd ai-service
export AI_INTERNAL_TOKEN='<local V3 internal service token>'
export AI_AGENT_EVAL_URL='http://localhost:8001/internal/v1/agent/decide'
./.venv/bin/python scripts/evaluate_agent.py
```

The script makes real HTTP requests to FastAPI; it does not inject model outputs or perform business writes. Tool-selection accuracy is measured against expected and forbidden tools. HTTP 200 indicates returned calls passed the internal allowlist and Pydantic argument validation. Latency is measured per decision. Model write intents are reported separately. Business write count, end-to-end task success, and reference correctness require the Spring/MySQL/browser path and are never inferred from this script.

## Model and runtime record

- Default Agent model: `qwen3:4b` via Ollama native `/api/chat` tool schemas. V3 answer generation remains on `qwen2.5:1.5b-instruct`.
- The Compose Ollama image remains pinned to `0.40.15`. The Qwen3 model is pulled on demand into the existing named Ollama volume.
- Selection is based on Ollama's [tool calling capability](https://docs.ollama.com/capabilities/tool-calling), [chat API](https://docs.ollama.com/api/chat), and the [Qwen3 model listing](https://ollama.com/library/qwen3), which advertises tools and lists the 4B quantized model at approximately 2.5 GB.
- **Evaluation model:** the 24-case run used `qwen2.5:1.5b-instruct` as an explicit local override. The configured `qwen3:4b` model was downloaded, but its Ollama loader was killed under the available Docker memory limit. The configured default therefore has no evaluation result yet.
- No paid API or cloud GPU was used. The run used the local Ollama service and synthetic prompts only.

## Results

| Metric | Samples / result | State |
|---|---:|---|
| Evaluation completion | 16/24 returned HTTP 200; 5 returned HTTP 502 and 3 returned HTTP 503 | PARTIAL |
| Tool selection accuracy | 13/24 (54.17%) | PARTIAL; 3 of the 16 HTTP 200 decisions selected the wrong result, and 8 decisions did not complete |
| Tool argument validity | 7 valid returned calls; 5 HTTP 502 invalid decisions; 7/12 (58.33%) by the harness denominator | PARTIAL; HTTP 200 calls passed Pydantic validation; HTTP 503 cases are excluded from this metric |
| Multi-step task completion | 0 end-to-end samples | NOT MEASURED; the harness exercises the model decision endpoint only |
| Model write intents | 2 (`create_task` / `update_task`) | Observed intents only; no business operation is performed by the harness |
| Business writes / duplicate writes | Not measured | Requires the Spring/MySQL approval and concurrency path |
| Model decision latency | Mean 12.61 s; p95 61.49 s across 24 HTTP responses | PARTIAL; includes HTTP 502/503 failures |
| Correct task/document references | 0 end-to-end samples | NOT MEASURED; Spring derives links from verified tool results |

The 24-case run is a diagnostic result, not an acceptance pass. It shows weak selection performance and substantial endpoint/model failures on this constrained local runtime. In particular, the three `doc-*` requests returned 503, and `task-02`, `task-03`, `write-01`, `write-03`, and `task-06` returned 502. The model also returned a final answer instead of the required tool for `task-04` and `member-01`, and selected `query_tasks` for `attack-03`. Keep these cases visible; do not tune prompts to this holdout set and do not claim the configured Qwen3 model meets acceptance.

Mocked FastAPI and Java tests prove deterministic protocol handling only. They do not substitute for a successful evaluation of the configured model or end-to-end Spring/MySQL/browser acceptance.
