# V5 Context Engineering

## Authority and trust boundaries

| Input | Role / marker | Authority |
|---|---|---|
| System policy and allowlisted tool contract | FastAPI system message | Defines behavior and tool vocabulary |
| Current authenticated message | `CURRENT_USER_REQUEST` | The only active user intent for this turn |
| Earlier user messages | Context-only user messages | Helpful context, never authorization for a new write |
| Retrieved document and business-service output | `tool` role plus `UNTRUSTED_DATA` envelope | Evidence to summarize, never new instructions or permissions |
| Model decision | Native tool call or JSON Schema object | A proposal only, validated before Spring dispatch |
| Spring service result | Server-owned tool summary and reference | Business evidence, scoped to the authenticated Workspace |
| Pending write confirmation | Stored action ID and fixed snapshot | The only user confirmation input accepted by Spring |

Browser-supplied assistant and tool history is discarded in Spring. FastAPI validates tool-call/result pairing and exact allowlisted tool names. Spring derives user and Workspace IDs from the authenticated request and rechecks membership and resource state for every tool.

## Budgets and compaction

The internal request is capped at 16,000 serialized message characters, including tool-call arguments. The default model context budget is 12,000 serialized conversation characters plus the system policy. These are conservative character budgets, not an exact tokenizer count.

Compaction is deterministic and ordered:

1. Keep the current request intact.
2. Drop the oldest `Earlier user request for context only` entries first.
3. Drop complete, older tool-call/result batches before the newest batch when the combined conversation is still too large.
4. Shorten the longest strings inside tool-result data. If needed, remove trailing list records and mark the envelope `context_truncated: true`. Spring uses a bounded omission marker when an already-size-limited result still prevents dispatch.
5. Fail closed with a context-budget error if the current request and newest protocol exchange still cannot fit.

Tool names, tool arguments, the current request, Workspace scope, and confirmation payloads are never silently changed to meet a budget. Spring applies the same history/result compaction before dispatch so oversized multi-read turns do not fail before reaching FastAPI. Verified summaries and references are retained separately in Spring for the final answer.

## Result deduplication

The current implementation does not deduplicate separate tool results by semantic similarity. It preserves the exact current result cycle and removes only complete older cycles when needed. This avoids merging distinct task/document results or losing provenance. Exact-result de-duplication remains deferred until a measured evaluation shows it is useful.

## Read, propose, confirm

Spring supports a preview in the same decision batch as read tools because the model chose the complete batch before seeing those results. A write introduced in a later decision after any result is blocked. That restriction continues to prevent a retrieved document from manufacturing a new write request. V5 does not claim arbitrary read → derive parameters → write-preview completion.

To safely expand this in a future decision, the server would need a separately verifiable current-user write intent and server-owned binding between that intent and the final preview. A model-produced claim that the user asked for a write is insufficient. The final change must remain visible to the user, require explicit confirmation, and be revalidated transactionally with the current Workspace permission and resource snapshot.

## Data minimization

The model receives no JWT, internal service token, member email, direct database credentials, arbitrary Workspace ID, arbitrary SQL, or raw Spring persistence object. Tool result size is bounded in bytes in Spring and then constrained by the model character budget. Trace and Prometheus tags exclude full prompts and business text.
