# V5 AI Engineering Architecture

## Scope and status

V5 adds evaluation and observability facilities around the V4 Agent and V3 retrieval services. It does not add a new business tool, migration, long-term memory, MCP server, or frontend redesign. `APP_AGENT_ENABLED` remains `false` by default. A locally configured model is not considered qualified until it passes the unchanged V4 gates.

## Decision path

```text
React + JWT
    │
    ▼
Spring Agent API ── membership and workspace checks
    │  Micrometer Observation / Request ID / W3C trace context
    ▼
FastAPI private decision endpoint ── Pydantic validation / context budget
    │  OpenTelemetry spans and bounded failure classification
    ▼
Ollama /api/chat ── native tool calling OR JSON Schema decision output
    │
    ▼
Spring tool allowlist ── authorized business services ── MySQL / Qdrant
```

Spring remains the only business executor and Workspace authorization boundary. The AI service returns a validated decision and never calls business services. Both decision modes share the same Pydantic tool schemas, and Spring repeats its own tool allowlist, argument, membership, and business validation.

Tracing currently begins with Spring's inbound HTTP server span. The React application does not emit a separate browser span in V5. Request IDs still correlate the browser request with server logs, while W3C trace context is propagated across Spring and FastAPI service calls.

## Decision formats

`AI_AGENT_DECISION_MODE=native_tools` is the default. It sends Ollama's native function tool definitions and parses `message.tool_calls`.

`AI_AGENT_DECISION_MODE=json_schema` sends a strict JSON Schema for the complete decision envelope through Ollama's `format` field. Each tool variant includes its own argument schema. Pydantic still validates tool names, arguments, decision status, and result shape. A JSON-shaped response is not evidence of correct tool selection.

No mode can execute a write. A create/update decision can only create the existing fixed Pending Preview. Spring still rejects a write decision introduced after the model has received a tool result. This prevents retrieved text from becoming new write authority. V5 keeps that restriction because no separate, server-verifiable intent attestation has been introduced.

## Context and trust

The authenticated current request is marked `CURRENT_USER_REQUEST` and is kept intact. Earlier user-only history is marked as context, not authority. Tool outputs stay in paired `tool` messages and carry an `UNTRUSTED_DATA` envelope. Context compaction drops old context first, then complete older tool-result batches, and finally shortens or summarizes untrusted result text with an explicit truncation marker. It does not alter tool arguments or Workspace IDs.

The application derives Workspace, user, project, document revision, and write-confirmation authority from authenticated Spring state. The model cannot supply a cross-Workspace selector or change a confirmation payload.

## Failure handling

- A single retry is permitted only for a connection-establishment failure before Ollama accepted the request.
- Inference timeouts, HTTP failures, malformed JSON, invalid arguments, and schema failures are returned as classified errors. Expensive inference is not automatically retried.
- A model failure remains a failure response. It is never converted into a successful answer.
- Tool execution is not retried by the model service. Confirmed writes retain the existing database idempotency and transaction behavior.
- `APP_AGENT_ENABLED=false` still blocks new Agent reasoning at Spring. Non-Agent product routes are independent of this switch.

## Telemetry

Spring Boot's Micrometer Tracing bridge and auto-configured `RestClient.Builder` propagate W3C trace context to FastAPI. FastAPI instrumentation creates server and HTTP client spans and carries the trace to the Ollama request. Custom observations cover the Agent model-decision loop, each business tool, and pending-action confirmation/cancellation. The existing request ID is forwarded as a bounded header and trace attribute.

The optional Jaeger service uses ephemeral in-memory storage and loopback-only host ports. Trace sampling defaults to zero in the Compose example. Enable it only for an isolated local run. No JWT, internal token, password, document body, member email, task description, or prompt text is added to custom spans or metric tags. Model latency, bounded outcome, tool name, request ID, and actual Ollama token counts (when the response supplies them) are recorded.

Flyway V1–V10 remain unchanged. No new persistent telemetry database or dashboard is introduced.
