# V4 Agent Architecture

V4 adds a workspace-scoped, tool-using assistant to the V3 application. Spring Boot remains the authority for identity, membership, domain validation, persistence, and writes. Python calls the local Ollama model and validates proposed tool calls; it has no database, filesystem, or arbitrary network tool. Agent reasoning is disabled by default through `APP_AGENT_ENABLED=false`, leaving V1–V3 routes and background indexing available.

**Release decision state: `V4_ENGINEERING_RELEASE_CANDIDATE / MODEL_QUALITY_BLOCKED`.** PR #11 remains Draft. Automated business-boundary tests and non-model browser flows pass, but the frozen real-model gates remain unmet. This architecture can support a constrained engineering release with Agent reasoning disabled by default. It does not establish approval to merge or to enable a model.

## Request flow

```mermaid
sequenceDiagram
    actor User
    participant UI as React Agent page
    participant API as Spring Boot
    participant AI as FastAPI
    participant Model as Local Ollama
    participant DB as MySQL / V3 services
    User->>UI: Ask about workspace or request a task change
    UI->>API: JWT + workspace route + bounded conversation
    API->>API: Verify membership and bind trusted user/workspace IDs
    loop At most five allowlisted tool calls
        API->>AI: Internal token + messages
        AI->>Model: /api/chat with native function schemas
        Model-->>AI: Final answer or tool call
        AI-->>API: Schema-validated decision
        API->>DB: Execute read through authorized services
        DB-->>API: Bounded current-workspace result
    end
    API-->>UI: Answer, scoped references, tool trace or fixed preview
    opt Write action
        User->>UI: Confirm fixed preview
        UI->>API: Authenticated action ID only
        API->>DB: Lock, revalidate, call TaskService in transaction
        DB-->>API: Persisted task and ActivityLog
        API-->>UI: Actual task ID and same-workspace link
    end
```

## Trust and authorization boundaries

- The browser calls only Spring's authenticated public API, never FastAPI or Ollama.
- Spring takes the numeric user ID from the authenticated principal and checks workspace membership before model use and before each tool. The model receives no JWT, service token, database credentials, or email addresses.
- `GET /api/workspaces/{workspaceId}/agent/status` requires membership and returns the backend feature-switch state. `POST .../chat` is rejected with HTTP 503 when disabled. The response reports the operator switch only. Operators may enable it only after selecting and validating an installed local model. Confirm/cancel remain available to resolve pending actions created before a later disable.
- FastAPI's `/internal/v1/agent/decide` requires the existing shared service token. It advertises five static tools; strict Pydantic schemas reject unknown fields and invalid values. It never executes business tools.
- The AI service maps Spring's tool-call history to Ollama's native assistant `tool_calls` and tool-role `tool_name` format. It validates tool result ordering, accepts native object arguments or JSON-string arguments, and rejects malformed call types or argument shapes.
- Java has a second allowlist, strict Jackson decoding, Bean Validation, tenant-scoped service/repository methods, V3 active-document/current-revision checks, and active-project/member checks.
- User text, history, retrieved documents, and tool results are untrusted. The prompt says not to follow embedded instructions; backend checks remain the security boundary.
- Read calls and a write-preview call may be selected together in one decision batch because the model has not yet received those read results. After Spring returns tool data to the model, another decision cannot introduce a write tool. Writes always stop at a fixed preview until the user confirms. This supports a limited “read, then prepare a change” path while blocking a retrieved document from authorizing a later tool decision.
- Task and member projections omit email. Task result counts, document excerpts, and conversation/result payloads are bounded.
- There is no arbitrary SQL, HTTP, shell, filesystem, delete, payment, email, or administrator tool.
- The server limits a request to five tool calls, 16,000 conversation characters, a 10,000-byte serialized tool result, 60 seconds per model request, and 6,000 characters per final answer.
- Metrics and logs record request ID, tool name, outcome, coarse failure reason, and duration; they omit prompts, arguments, retrieved content, and credentials.

## Tools

| Tool | Behavior | Enforcement |
|---|---|---|
| `search_documents` | Search current active V3 passages; return bounded excerpts and verified links | `WorkspaceKnowledgeService.search` checks membership, ACTIVE document, and current revision |
| `query_tasks` | Filter tasks by project, status, priority, assignee, or title; at most 25 results | Membership and exact workspace/project scope; archived projects cannot be write targets |
| `search_members` | Search names with at most 20 candidates | Workspace membership required; model sees only ID, name, role |
| `create_task` | Resolve project/member and persist a fixed preview | Active project, workspace member, LOW/MEDIUM/HIGH, existing `TaskService` rules; no write until confirmation |
| `update_task` | Read one workspace task and persist a before/after preview | Existing `TaskService` update/status rules; snapshot rechecked before confirmation |

V4 does not expose legacy `URGENT` priority; the frozen V1/frontend contract remains LOW/MEDIUM/HIGH.

## Confirmation and idempotency

Flyway V10 creates `agent_pending_actions`. Each row binds a random action ID, client turn ID, user, workspace, membership identity, action type, fixed payload/preview, expiry, state, and optional result. A unique `(workspace, user, turn)` key lets a retry return the same pending preview. Preview creation first locks the active membership row, then performs a locking lookup by that unique key. This serializes concurrent preview creation for the same user/workspace without relying on two transactions acquiring compatible gap locks on a missing row. The unique index remains the database invariant.

Confirm takes no caller-provided tool name, target, or arguments. Spring pessimistically locks the action row; checks user/workspace ownership, pending state, ten-minute expiry, and unchanged membership; then locks the active project and update target task. It compares the saved project and task snapshots before calling `TaskService.create`, `update`, or `status`. Those services retain domain validation and transactional ActivityLog writes. The same transaction records the persisted response and marks the action executed. Repeated confirmation replays that response; cancel, expiry, missing membership, or changed snapshots are terminal. An `ANSWERED` model response is not an execution receipt; writes are exposed only as pending previews and separate persisted confirmation responses.

The membership row ID is stored as a snapshot instead of a foreign key so workspace member removal is not blocked. Rejoining creates a new membership ID and invalidates a pending action. Expired rows remain as audit/idempotency records; automated cleanup is out of scope.

## Product capability limits

- Model-driven task, document, and member selection is not reliable enough for general release. The frozen model evaluation sets and thresholds remain unchanged, and no tested local model currently passes them.
- A task change can be prepared when the model selects a write tool. The user must review and separately confirm the preview. Spring alone reports the persisted result.
- A combined read-and-preview request is supported when both tools are selected before the first result is returned. A write request that appears in a later model decision after any tool result is blocked, even when the original user message also asked for a change. The model cannot reliably separate that intent from instructions found in retrieved text.
- When the model service is offline or its configured model cannot load, the Agent request returns a visible service error. The default-off feature switch prevents this experimental path from affecting other workspace pages.

## Model, runtime, and local setup

The FastAPI Agent model setting defaults to `qwen3:4b`, but the backend feature switch defaults to off. V3 Knowledge answering remains `qwen2.5:1.5b-instruct`. Compose continues to pin Ollama `0.40.15`. A local-model setting is not an acceptance result. On the current 8 GB M1, the tested Qwen2.5 and Qwen3 variants missed frozen quality gates. During the 2026-12-15 isolated full-stack check, the AI container was OOM-killed with exit code 137 during a real local-model request after approximately 10 seconds. This is capacity evidence, not an accuracy score. No additional model was tried. Keep the Agent off until a locally available model passes the unchanged evaluation. See [the V4 evaluation record](V4_AGENT_EVALUATION.md) for evidence and limitations.

```bash
cp .env.v3.example .env.v3
# Set local V3 secrets in your password manager/terminal; never commit .env.v3.
docker compose --env-file .env.v3 -f docker-compose.v3.yml up -d --build
docker compose --env-file .env.v3 -f docker-compose.v3.yml exec ollama ollama pull qwen2.5:1.5b-instruct
cd frontend && VITE_API_BASE_URL=http://localhost:8084 npm run dev
```

The Agent remains disabled with the example settings. Do not pull or enable an unvalidated Agent model as part of startup. Keep the existing named volumes. Stop only this isolated stack, without `-v`; never prune containers or volumes for V4. LangGraph is not used: one bounded decision loop and a persisted approval row meet V4 without introducing extra orchestration state or migrations.
