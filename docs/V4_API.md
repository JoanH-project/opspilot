# V4 Agent API

Public endpoints use existing JWT authentication and Spring Security. Spring obtains the user ID from the authenticated principal. Each request is workspace-scoped and rechecks membership.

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

The FastAPI and Java layers both enforce the following strict argument boundaries:

| Tool | Required | Optional / accepted values |
|---|---|---|
| `search_documents` | `query` (1–2,000 characters) | `limit` (1–5; default 5) |
| `query_tasks` | none | one of `projectId` / `projectName`; status TODO/IN_PROGRESS/DONE; priority LOW/MEDIUM/HIGH; `assigneeId`; `query`; `limit` (1–25; default 20) |
| `search_members` | `query` (1–100 characters) | `limit` (1–20; default 10) |
| `create_task` | `title` (1–200 characters) | one project selector; description (max 5,000); priority LOW/MEDIUM/HIGH; one assignee selector; `dueDate` (`YYYY-MM-DD`) |
| `update_task` | `taskId` | title, description, status TODO/IN_PROGRESS/DONE, priority LOW/MEDIUM/HIGH, assignee selector or `clearAssignee`, `dueDate` or `clearDueDate` |

Updates require at least one changed field; clear/set flags cannot conflict. Writes are previews until a separate confirmation call. No tool supports delete or a cross-workspace selector. Invalid model tool structures are sanitized as `502`; local model failures become `503`.

## Confirmation

Both are authenticated POST requests with an empty body:

- `POST /api/workspaces/{workspaceId}/agent/actions/{actionId}/confirm`
- `POST /api/workspaces/{workspaceId}/agent/actions/{actionId}/cancel`

The random action ID is the only input. The server loads stored parameters and never accepts changed model arguments from confirmation. Confirm returns `EXECUTED` with the persisted task and link, `STALE`, `EXPIRED`, or another terminal state. Reconfirming an executed action returns the stored response with `replayed: true` and performs no second write. A wrong user/workspace receives not-found behavior; conflicts use HTTP 409.

## Internal model decision API

`POST /internal/v1/agent/decide` is private to the service network and requires `X-Opspilot-Service-Token`. It accepts bounded messages with `user`, `assistant`, or `tool` roles and returns either `FINAL` or `TOOL_CALLS` with validated arguments. It never executes business tools and is not exposed to the browser.
