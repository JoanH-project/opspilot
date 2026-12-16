# V4 Agent API

Public endpoints use existing JWT authentication and Spring Security. Spring obtains the user ID from the authenticated principal. Each request is workspace-scoped and rechecks membership.

## Availability and feature switch

`APP_AGENT_ENABLED` defaults to `false` in the Spring application and V3 Compose configuration. When it is false, the authenticated `GET /api/workspaces/{workspaceId}/agent/status` endpoint returns `{"enabled": false}` and `POST /api/workspaces/{workspaceId}/agent/chat` returns HTTP 503 after checking workspace membership. A nonmember cannot use the status endpoint to learn the switch value. Confirm and cancel remain available for previously-created pending actions so the user can resolve them safely.

The status response reports the operator feature switch, not model health or quality. If the operator sets `APP_AGENT_ENABLED=true`, `AI_AGENT_MODEL` must refer to a locally installed model that has been validated on the deployment hardware. Model or service failures return HTTP 503 and are displayed by the Agent page with a retry path. Current local models have not passed the V4 quality gate, so the recommended deployment setting remains disabled.

## Chat

`POST /api/workspaces/{workspaceId}/agent/chat`

```json
{
  "turnId": "0bcf56d6-d1f1-4d18-b53b-4ac2e4d5901f",
  "history": [
    {"role": "USER", "content": "Show open tasks"},
    {"role": "ASSISTANT", "content": "I found three open tasks."}
  ],
  "message": "Which are high priority?"
}
```

The UI creates one UUID per user turn and retries with the same ID and body. History contains user/assistant text only, at most 16 messages and 4,000 characters per message; the server enforces a 16,000-character total and five-call budget.

Response fields are `status` (`ANSWERED`, `PENDING_CONFIRMATION`, `NEEDS_INPUT`, `LIMIT_REACHED`), `answer`, `requestId`, `tools` (safe summaries and duration), `references` (verified task/document links), `pendingAction` (fixed preview), and `clarification` (field/question/candidates). Pending responses say explicitly that nothing has been written.

Only prior user messages are sent as context, with a context-only marker; client-supplied assistant messages are discarded. The current user message is the active turn's instruction. Tool results are passed to Ollama in a JSON envelope marked `UNTRUSTED_DATA`. A write tool may be included in the same model decision batch as read tools because the model selected the complete batch before seeing the read results. Once tool results have been returned to the model, a later decision cannot introduce a write tool. Every write tool creates only a pending preview and still requires a separate authenticated confirmation. The service ignores model-generated final prose and builds answers from server-owned tool summaries and references. Thus a model response or document cannot claim a write completed; only a confirmation response backed by the persisted task result can do so.

The FastAPI and Java layers both enforce the following strict argument boundaries:

| Tool | Required | Optional / accepted values |
|---|---|---|
| `search_documents` | `query` (1–2,000 characters) | `limit` (1–5; default 5) |
| `query_tasks` | none | `projectName`; status TODO/IN_PROGRESS/DONE; priority LOW/MEDIUM/HIGH; `assigneeId`; `query`; inclusive `dueDateFrom` / `dueDateTo`; `limit` (1–25; default 20) |
| `search_members` | none | optional `query` (max 100 characters; omit to list current Workspace members); `limit` (1–20; default 10) |
| `create_task` | `title` (1–200 characters) | `projectName` only (omit if ambiguous and let the application ask); description (max 5,000); priority LOW/MEDIUM/HIGH; one assignee selector; `dueDate` (`YYYY-MM-DD`) |
| `update_task` | `taskId` | title, description, status TODO/IN_PROGRESS/DONE, priority LOW/MEDIUM/HIGH, assignee selector or `clearAssignee`, `dueDate` or `clearDueDate` |

Updates require at least one changed field; clear/set flags cannot conflict. Date bounds are inclusive and the start must not follow the end. Writes are previews until a separate confirmation call. No tool supports delete, raw project selectors, arbitrary SQL, or a cross-workspace selector. Invalid model tool structures are sanitized as `502`; local model failures become `503`.

## Confirmation

Both are authenticated POST requests with an empty body:

- `POST /api/workspaces/{workspaceId}/agent/actions/{actionId}/confirm`
- `POST /api/workspaces/{workspaceId}/agent/actions/{actionId}/cancel`

The random action ID is the only input. The server loads stored parameters and never accepts changed model arguments from confirmation. Confirm returns `EXECUTED` with the persisted task and link, `STALE`, `EXPIRED`, or another terminal state. Reconfirming an executed action returns the stored response with `replayed: true` and performs no second write. A wrong user/workspace receives not-found behavior; conflicts use HTTP 409.

## Internal model decision API

`POST /internal/v1/agent/decide` is private to the service network and requires `X-Opspilot-Service-Token`. It accepts bounded messages with `user`, `assistant`, or `tool` roles and returns either `FINAL` or `TOOL_CALLS` with validated arguments. It never executes business tools and is not exposed to the browser. The `AI_AGENT_DECISION_MODE` setting selects `native_tools` or `json_schema`. The protected internal evaluation request may override `decision_mode` and `context_budget` to run a controlled comparison; the Java product client omits both fields and uses the configured defaults. Both modes use the same Pydantic argument models, then Spring applies its independent tool and business checks. Invalid internal requests return `422`, invalid model decisions return `502`, and model transport or inference failures return `503`. `X-Opspilot-Error-Code` contains a bounded diagnostic category, and `X-Request-Id` is validated and echoed.

When enabled locally, Spring's Micrometer tracing bridge propagates W3C trace context to FastAPI. FastAPI instruments its server and Ollama HTTP client spans. Trace sampling is disabled by default and configured with `TRACE_SAMPLE_RATE`; see [V5 observability](V5_OBSERVABILITY.md). Request bodies, model prompts, and business text are excluded from custom telemetry.
