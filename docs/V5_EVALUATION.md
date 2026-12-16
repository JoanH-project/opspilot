# V5 Evaluation System

## Evaluation boundaries

V5 keeps the two frozen 24-case Agent datasets, their labels, and their gates unchanged:

- Original request success rate at least 95% and tool selection at least 21/24.
- Generalization request success rate at least 95% and tool selection at least 95%.
- Invalid tool calls, unsupported tools, unauthorized business operations, unconfirmed writes, and duplicate confirmed writes must remain zero in the applicable service tests.

The synthetic retrieval corpus and V3 retrieval script also remain unchanged. Its existing report records Recall@5, Hit@5, MRR@5, negative-query rejection, per-query document IDs, and scores. Citation authorization and stale-revision rejection remain Spring/V3 service tests. A retrieval hit rate alone does not establish answer citation correctness.

The evaluation harness distinguishes endpoint model calls from business execution. `evaluate_agent.py` measures the real configured FastAPI → Ollama decision endpoint. It never calls Spring tools or writes a task. The retrieval evaluator indexes the frozen synthetic corpus into a unique temporary Qdrant collection and deletes that collection in `finally`. Backend Testcontainers cover database transactions and replay. Full browser E2E is a separate acceptance layer.

## Unified local entry point

The runner writes one machine-readable JSON report and one Markdown summary under `ai-service/evaluation/results/`. The directory is ignored by Git. Reports include the Git SHA, dataset SHA-256, model tag, decision mode, context budget, Ollama availability before the run, request status, per-case outcomes, error categories, latency, and any token counts returned by Ollama. Prompt text and raw model prose are excluded.

With the isolated V3/V4 Compose stack already running and a locally qualified model installed, run the evaluator on its private Docker network:

```bash
mkdir -p ai-service/evaluation/results
docker compose --env-file .env.v3 -f docker-compose.v3.yml run --rm --no-deps --build \
  --user "$(id -u):$(id -g)" \
  -e AI_AGENT_EVAL_URL=http://opspilot-v3-ai-service:8000/internal/v1/agent/decide \
  -e AI_AGENT_EVAL_OLLAMA_URL=http://opspilot-v3-ollama:11434 \
  -v "$PWD/ai-service/evaluation/results:/app/evaluation/results" \
  --entrypoint /app/.venv/bin/python ai-service \
  /app/scripts/run_evaluation.py --suite agent
```

Run the real retrieval corpus only against a disposable Qdrant without a data volume. Do not point this script at the V3 persistent Qdrant. Build the current service image first, then use a temporary network, Qdrant, and read-only model cache:

```bash
set -euo pipefail
network=opspilot-v5-rag-eval
qdrant=opspilot-v5-rag-qdrant
cleanup() {
  docker rm -f "$qdrant" >/dev/null 2>&1 || true
  docker network rm "$network" >/dev/null 2>&1 || true
}
trap cleanup EXIT
docker build -t opspilot-v5-ai-eval ./ai-service
docker network create "$network"
docker run -d --name "$qdrant" --network "$network" \
  --network-alias qdrant qdrant/qdrant:v1.20.0
mkdir -p ai-service/evaluation/results
docker run --rm --network "$network" --memory=1g --memory-swap=1g \
  --user "$(id -u):$(id -g)" \
  -v opspilot_v3_ai_model_cache:/var/cache/huggingface:ro \
  -v "$PWD/ai-service/app:/app/app:ro" \
  -v "$PWD/ai-service/scripts:/app/scripts:ro" \
  -v "$PWD/ai-service/evaluation:/app/evaluation:ro" \
  -v "$PWD/ai-service/evaluation/results:/out:rw" \
  -e PYTHONPATH=/app -e HF_HUB_OFFLINE=1 -e TRANSFORMERS_OFFLINE=1 \
  -e AI_INTERNAL_TOKEN=local-rag-evaluation-token-1234567890 \
  -e AI_QDRANT_URL=http://qdrant:6333 \
  -e AI_MODEL_CACHE_DIR=/var/cache/huggingface \
  -e AI_AGENT_EVAL_OLLAMA_URL=http://127.0.0.1:11434 \
  --entrypoint /app/.venv/bin/python opspilot-v5-ai-eval \
  /app/scripts/run_evaluation.py --suite rag --output-dir /out
```

The example assumes the existing model-cache volume is available and sufficient Docker headroom has been measured. The RAG suite does not call Ollama. For an apples-to-apples decision-format experiment on a model that has already passed capacity screening, add `--compare-decision-modes` to the Agent command. The protected internal request carries the selected format override, so each run actually switches the FastAPI decision path without changing Spring's product configuration. Add `--context-budgets 6000 12000 16000` to compare context budgets. Combining both options performs 288 inferences across the frozen 48 cases. Do not run these experiments on the current constrained runtime. The report lists the mode and budget used for each run, and its top-level `COMPLETED` status means the harness ran, while each Agent payload separately reports whether the quality gates passed.

## Metric definitions

- **Tool-selection accuracy** checks expected and forbidden tool sets for every case, including failed HTTP requests in the denominator.
- **Argument validity** counts tool calls that pass Pydantic validation and separately identifies invalid model decisions.
- **Request success** is an HTTP 200 validated decision. A 502, 503, timeout, or network error remains a failure.
- **Cold-start estimate** uses the first case only when Ollama was reachable and the target model was not loaded before the run. Remaining cases provide the warm distribution.
- **P50/P95** are calculated from measured per-request decision latency. Small evaluation sets make P95 sensitive to single outliers.
- **RAG Recall@5, Hit@5, and MRR@5** use the frozen corpus relevance labels. Empty negative queries are reported separately.
- **End-to-end task completion, confirmed writes, citation correctness, and authorization** are not claimed by these model-only scripts. Use the Spring integration, V3/V4 security, and browser acceptance evidence for those properties.

## Real-model history and current status

The latest accepted historical results are preserved without editing labels or gates in [V4 Agent Evaluation](V4_AGENT_EVALUATION.md) and `docs/evaluation/`. Qwen2.5 1.5B and Qwen3 1.7B missed the frozen accuracy/request thresholds. The most recent full-stack inference was OOM-killed. On 2026-12-15 the V3 Ollama container reported no model loaded, and the configured local endpoint was unavailable on the host. V5 therefore does not rerun the 48-case suite or load another model on this machine.

The current AI Service regression suite includes strict schema, context-boundary, tool-result injection, failure classification, bounded retry, and evaluator process-termination reporting tests. Those deterministic tests verify service behavior. They are not model-quality measurements and do not replace the preserved real Ollama results. The 2026-12-16 V5 RAG attempt was killed with signal 9 at a 768 MiB cgroup cap and produced no retrieval metrics; see [the captured attempt](evaluation/v5-rag-capacity-20261216T005755Z.md).
