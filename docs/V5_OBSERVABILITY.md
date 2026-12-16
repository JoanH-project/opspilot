# V5 Agent Observability

## What is instrumented

Spring Boot uses Micrometer Tracing with the OpenTelemetry bridge and OTLP exporter. It reuses the Actuator/Prometheus setup from V2. The injected auto-configured `RestClient.Builder` carries W3C trace context to FastAPI. FastAPI's OpenTelemetry instrumentation creates server spans, and the HTTPX instrumentation creates the Ollama client span and propagates the same trace context.

Custom Spring observations cover `opspilot.agent.model.decision`, `opspilot.agent.tool.execute`, `opspilot.agent.action.confirm`, and `opspilot.agent.action.cancel`. Observation metric tag keys stay stable across success and failure. Outcome/replay counters use bounded values, while per-request outcome and Request ID are high-cardinality trace attributes and log fields, never Prometheus labels. FastAPI echoes the validated Request ID and adds it to spans. Ollama `prompt_eval_count` and `eval_count` are recorded only when the response provides them.

Spring and AI Service traces do not record request or message bodies. Custom attributes omit JWTs, service tokens, credentials, document text, task descriptions, emails, and full prompts. The HTTP instrumentation records route/transport metadata and status, not HTTP bodies. Avoid enabling header/body capture in production agent settings.

## Failure and latency signals

Spring metrics already record bounded model-call outcomes/durations, per-tool execution outcomes/durations, Agent outcome counts, and token-count summaries when known. FastAPI exposes the exact internal failure category through `X-Opspilot-Error-Code` for timeout, connection, HTTP, malformed-decision, and invalid-argument failures. Model timeouts are not automatically retried. Only a connection-establishment failure can be retried once.

Trace errors include transport/model span status and a coarse failure category. The service does not infer OOM solely from an HTTP code. Correlate an Ollama connection reset/503 with Docker or Ollama runtime logs before labeling it OOM. Avoid model names or request IDs as Prometheus dimensions.

## Local trace viewer

The V3 Compose file adds a Jaeger all-in-one service behind the `observability` profile. It stores traces in memory and publishes only loopback ports `16686` (UI) and `4318` (OTLP HTTP). The default trace sample rate is `0.0`, so normal V3 operation does not export traces. Jaeger is not a new production dependency.

From the V5 checkout, use the existing local `.env.v3` only if it already exists and contains the correct local secrets. The isolated worktree may not contain that ignored file. In that case, point `--env-file` at the existing local copy without copying or printing it. Start only the optional viewer first:

```bash
ENV_FILE="${OPS_ENV_FILE:-.env.v3}"
docker compose --env-file "$ENV_FILE" --profile observability \
  -f docker-compose.v3.yml up -d jaeger
```

For a separate isolated V5 application run, set the sampling and exporter variables on the V5 Spring process and AI Service process:

```text
TRACE_SAMPLE_RATE=1.0
OTEL_EXPORTER_OTLP_ENDPOINT=http://jaeger:4318/v1/traces
AI_OTEL_EXPORTER_OTLP_ENDPOINT=http://jaeger:4318/v1/traces
```

When the Spring/AI processes run outside the Compose network, use `http://localhost:4318/v1/traces` for their exporter URLs. Open [Jaeger](http://localhost:16686), select `opspilot-backend` or `opspilot-ai-service`, then search recent traces. Keep the experiment isolated from the regular V3 service containers. Do not `down`, rebuild, or stop the existing services to enable the viewer.

Jaeger uses transient in-memory storage. Stop only the viewer with `docker compose --env-file "$ENV_FILE" --profile observability -f docker-compose.v3.yml stop jaeger`. If the stopped container should be removed, run `docker compose --env-file "$ENV_FILE" --profile observability -f docker-compose.v3.yml rm -f jaeger`. Do not run `down`, use `down -v`, or remove existing named volumes.

## Verification status

Spring span construction, Agent tool/confirmation paths, FastAPI instrumentation, request ID propagation, sanitized error codes, and the locked dependency builds are covered by unit/integration code and CI. No new live model request was issued on the current machine because no Ollama model was loaded and the local Docker VM was already carrying the V3/V4 service stack. A Jaeger-exported real Spring → FastAPI → Ollama trace remains a separate local runtime verification item; no synthetic span is presented as end-to-end product evidence.
