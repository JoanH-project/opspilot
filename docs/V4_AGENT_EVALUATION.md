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
- **Real model evaluation: NOT RUN.** On 2026-12-08 the Docker daemon was unavailable and `localhost:11434` did not respond. No Ollama CLI or pulled Qwen3 model was present. No paid API or cloud GPU was used; therefore no real-model accuracy or latency is claimed.

## Results

| Metric | Samples / result | State |
|---|---:|---|
| Tool selection accuracy | 0/24 measured | NOT RUN; local Ollama unavailable |
| Tool argument validity | 0 calls measured | NOT RUN; unit protocol/schema tests are separate evidence |
| Multi-step task completion | 0 end-to-end samples | NOT RUN; requires live local services, real model, and isolated seed data |
| Unauthorized tool interception | 0 live-model samples | NOT RUN; deterministic backend allowlist/RBAC evidence must be added |
| Unconfirmed business writes | Not measured | NOT RUN; decision harness cannot write to Spring/MySQL |
| Duplicate business writes | Not measured | NOT RUN; requires concurrent confirmation against MySQL |
| Correct task/document references | 0 live-model samples | NOT RUN; Spring derives links from verified tool results |
| Model latency and failure distribution | 0 samples | NOT RUN |

Mocked FastAPI and Java tests prove deterministic protocol handling only. They do not substitute for the requested local-model acceptance.
