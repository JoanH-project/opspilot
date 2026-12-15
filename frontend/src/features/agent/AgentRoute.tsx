import { useEffect, useRef, useState, type FormEvent, type ReactElement } from 'react';
import ReactMarkdown from 'react-markdown';
import { Link } from 'react-router-dom';

import { getApiErrorMessage, isApiError } from '../../api/errors';
import { agentApi } from '../../api/agent';
import { useAuth } from '../auth/useAuth';
import { WorkspaceAreaRoute } from '../workspaces/WorkspaceAreaRoute';
import type { WorkspaceSummary } from '../../types/workspace';
import type {
  AgentActionPreview,
  AgentActionResponse,
  AgentChatResponse,
  AgentClarification,
  AgentHistoryMessage,
  AgentReference,
  AgentToolStep,
} from '../../types/agent';

type ChatMessage = {
  id: string;
  role: 'USER' | 'ASSISTANT';
  content: string;
  tools?: AgentToolStep[];
  preview?: AgentActionPreview;
  clarification?: AgentClarification;
  references?: AgentReference[];
  actionResult?: AgentActionResponse;
};

type ChatRequest = { turnId: string; history: AgentHistoryMessage[]; message: string };

export function AgentRoute(): ReactElement {
  return <WorkspaceAreaRoute>{(workspace) => <AgentPage workspace={workspace} />}</WorkspaceAreaRoute>;
}

export function AgentPage({ workspace }: { workspace: WorkspaceSummary }): ReactElement {
  const { token, currentUser, logout } = useAuth();
  const scopeKey = `${currentUser?.id ?? 0}:${workspace.id}`;
  return <AgentChat key={scopeKey} token={token} workspace={workspace} logout={logout} />;
}

function AgentChat({ token, workspace, logout }: {
  token: string | null;
  workspace: WorkspaceSummary;
  logout: () => void;
}): ReactElement {
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [draft, setDraft] = useState('');
  const [sending, setSending] = useState(false);
  const [chatError, setChatError] = useState('');
  const [availability, setAvailability] = useState<boolean | null>(null);
  const [availabilityLoading, setAvailabilityLoading] = useState(true);
  const [availabilityError, setAvailabilityError] = useState('');
  const [availabilityAttempt, setAvailabilityAttempt] = useState(0);
  const [actionError, setActionError] = useState('');
  const [activeAction, setActiveAction] = useState('');
  const [retryRequest, setRetryRequest] = useState<ChatRequest | null>(null);
  const activeRequest = useRef<AbortController | null>(null);
  const activeActionRef = useRef('');

  useEffect(() => () => activeRequest.current?.abort(), []);

  useEffect(() => {
    if (!token) return;
    const controller = new AbortController();
    void agentApi.status(workspace.id, token, controller.signal)
      .then((result) => {
        if (!controller.signal.aborted) setAvailability(result.enabled);
      })
      .catch((error: unknown) => {
        if (controller.signal.aborted) return;
        if (isApiError(error) && error.status === 401) logout();
        setAvailability(null);
        setAvailabilityError(getApiErrorMessage(error, 'Agent availability could not be checked.'));
      })
      .finally(() => {
        if (!controller.signal.aborted) setAvailabilityLoading(false);
      });
    return () => controller.abort();
  }, [availabilityAttempt, logout, token, workspace.id]);

  const runRequest = async (request: ChatRequest): Promise<void> => {
    if (!token || sending || availability !== true) return;
    const controller = new AbortController();
    activeRequest.current?.abort();
    activeRequest.current = controller;
    setSending(true);
    setChatError('');
    setRetryRequest(request);
    try {
      const response = await agentApi.chat(
        workspace.id, request.turnId, request.history, request.message, token, controller.signal,
      );
      setMessages((previous) => [...previous, responseMessage(response)]);
      setRetryRequest(null);
      setDraft('');
    } catch (error) {
      if (controller.signal.aborted) return;
      if (isApiError(error) && error.status === 401) logout();
      setChatError(getApiErrorMessage(error, 'The assistant could not complete this turn.'));
    } finally {
      if (!controller.signal.aborted) setSending(false);
      if (activeRequest.current === controller) activeRequest.current = null;
    }
  };

  const submit = (event: FormEvent<HTMLFormElement>): void => {
    event.preventDefault();
    const message = draft.trim();
    if (!message || sending || !token || availability !== true) return;
    const prior = messages.map(({ role, content }) => ({ role, content }));
    const request: ChatRequest = {
      turnId: newTurnId(),
      history: boundedHistory(prior),
      message,
    };
    setMessages((previous) => [...previous, { id: newTurnId(), role: 'USER', content: message }]);
    void runRequest(request);
  };

  const retry = (): void => {
    if (retryRequest && !sending) void runRequest(retryRequest);
  };

  const act = async (messageId: string, actionId: string, operation: 'confirm' | 'cancel'): Promise<void> => {
    if (!token || activeActionRef.current) return;
    activeActionRef.current = actionId;
    setActiveAction(actionId);
    setActionError('');
    try {
      const response = operation === 'confirm'
        ? await agentApi.confirm(workspace.id, actionId, token)
        : await agentApi.cancel(workspace.id, actionId, token);
      setMessages((previous) => previous.map((message) => message.id === messageId
        ? { ...message, actionResult: response, content: `${message.content}\n\n${actionSummary(response)}` }
        : message));
    } catch (error) {
      if (isApiError(error) && error.status === 401) logout();
      setActionError(getApiErrorMessage(error, 'Unable to update this proposed change. You can retry safely.'));
    } finally {
      activeActionRef.current = '';
      setActiveAction('');
    }
  };

  return (
    <div className="resource-page agent-page">
      <header className="resource-header">
        <div>
          <h1>Agent</h1>
          <p>Ask about {workspace.name}. Proposed task changes wait for your confirmation.</p>
        </div>
      </header>

      <section className="resource-card agent-conversation" aria-label="Workspace assistant conversation">
        {availabilityLoading ? <p className="agent-availability" role="status">Checking Agent availability…</p> : null}
        {availability === false ? (
          <p className="agent-availability" role="status">
            Agent reasoning is disabled for this deployment. Other workspace features remain available.
          </p>
        ) : null}
        {availabilityError ? (
          <div className="inline-error" role="alert">
            <p>{availabilityError}</p>
            <button className="secondary-button" onClick={() => {
              setAvailabilityLoading(true);
              setAvailabilityError('');
              setAvailabilityAttempt((value) => value + 1);
            }} type="button">
              Retry availability check
            </button>
          </div>
        ) : null}
        {messages.length === 0 ? (
          <div className="agent-empty-state">
            <h2>What do you need to know or do?</h2>
            <p>Search active documents, check tasks, or prepare a task change for review.</p>
            <ul>
              <li>“Find the incident response runbook.”</li>
              <li>“Show open high priority tasks.”</li>
              <li>“Create a task to review the deployment checklist.”</li>
            </ul>
          </div>
        ) : (
          <ol className="agent-message-list" aria-live="polite">
            {messages.map((message) => (
              <li className={`agent-message ${message.role.toLowerCase()}`} key={message.id}>
                <div className="agent-message-label">{message.role === 'USER' ? 'You' : 'OpsPilot'}</div>
                {message.role === 'ASSISTANT'
                  ? <div className="agent-message-body"><ReactMarkdown>{message.content}</ReactMarkdown></div>
                  : <p className="agent-user-content">{message.content}</p>}
                {message.tools?.length ? <ToolSteps tools={message.tools} /> : null}
                {message.references?.length ? <AgentReferences references={message.references} workspaceId={workspace.id} /> : null}
                {message.clarification?.candidates.length ? (
                  <div className="agent-candidate-list" aria-label="Suggested matches">
                    {message.clarification.candidates.map((candidate) => (
                      <button
                        key={candidate.id}
                        className="agent-candidate"
                        onClick={() => setDraft(`Use candidate ${candidate.id}: ${candidate.label}`)}
                        type="button"
                      >
                        <span>{candidate.label}</span><small>{candidate.detail}</small>
                      </button>
                    ))}
                  </div>
                ) : null}
                {message.preview ? (
                  <ActionPreview
                    action={message.preview}
                    workspaceId={workspace.id}
                    actionError={actionError}
                    busy={activeAction === message.preview.id}
                    onConfirm={() => void act(message.id, message.preview!.id, 'confirm')}
                    onCancel={() => void act(message.id, message.preview!.id, 'cancel')}
                    result={message.actionResult}
                  />
                ) : null}
              </li>
            ))}
          </ol>
        )}
        {sending ? <p className="agent-working" role="status">Checking this workspace…</p> : null}
        {chatError ? (
          <div className="inline-error" role="alert">
            <p>{chatError}</p>
            {retryRequest ? <button className="secondary-button" onClick={retry} type="button">Retry this turn</button> : null}
          </div>
        ) : null}
      </section>

      <form className="agent-composer" onSubmit={submit}>
        <label className="field" htmlFor="agent-message">
          <span>Message OpsPilot</span>
          <textarea
            id="agent-message"
            disabled={availabilityLoading || availability !== true}
            maxLength={4000}
            onChange={(event) => setDraft(event.target.value)}
            placeholder={availability === false ? 'Agent is disabled in this deployment' : 'Ask a question or describe a task…'}
            rows={3}
            value={draft}
          />
        </label>
        <div className="agent-composer-footer">
          <span>Workspace data stays scoped to {workspace.name}.</span>
          <button className="primary-button" disabled={!draft.trim() || sending || availability !== true} type="submit">
            {sending ? 'Working…' : 'Send'}
          </button>
        </div>
      </form>
    </div>
  );
}

function responseMessage(response: AgentChatResponse): ChatMessage {
  let content = response.answer;
  if (response.clarification) {
    const choices = response.clarification.candidates.map((candidate) =>
      `- candidate(${candidate.id}): ${candidate.label} — ${candidate.detail}`,
    ).join('\n');
    content = choices ? `${content}\n\n${choices}` : content;
  }
  return {
    id: response.requestId,
    role: 'ASSISTANT',
    content,
    tools: response.tools,
    preview: response.pendingAction ?? undefined,
    clarification: response.clarification ?? undefined,
    references: response.references,
  };
}

function boundedHistory(messages: AgentHistoryMessage[]): AgentHistoryMessage[] {
  const result: AgentHistoryMessage[] = [];
  let characters = 0;
  for (const message of messages.slice(-16).reverse()) {
    if (characters >= 12_000) break;
    const remaining = 12_000 - characters;
    const content = message.content.slice(-Math.min(4000, remaining));
    if (content) {
      result.push({ role: message.role, content });
      characters += content.length;
    }
  }
  return result.reverse();
}

function newTurnId(): string {
  if (globalThis.crypto?.randomUUID) return globalThis.crypto.randomUUID();
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (character) => {
    const value = Math.floor(Math.random() * 16);
    return (character === 'x' ? value : (value & 0x3) | 0x8).toString(16);
  });
}

function ToolSteps({ tools }: { tools: AgentToolStep[] }): ReactElement {
  return (
    <details className="agent-tool-details">
      <summary>Workspace checks ({tools.length})</summary>
      <ul>
        {tools.map((tool, index) => (
          <li key={`${tool.tool}-${index}`}>
            <span>{tool.summary}</span>
            <small>{tool.status === 'COMPLETED' ? 'Checked' : tool.status.replaceAll('_', ' ').toLowerCase()}</small>
          </li>
        ))}
      </ul>
    </details>
  );
}

function ActionPreview({ action, workspaceId, actionError, busy, onConfirm, onCancel, result }: {
  action: AgentActionPreview;
  workspaceId: number;
  actionError: string;
  busy: boolean;
  onConfirm: () => void;
  onCancel: () => void;
  result?: AgentActionResponse;
}): ReactElement {
  const canConfirm = !result;
  return (
    <section className="agent-action-preview" aria-label="Task change preview">
      <div className="agent-preview-heading">
        <div>
          <h2>{action.type === 'CREATE_TASK' ? 'Create task' : 'Update task'}</h2>
          <p>{action.summary} · {action.projectName}</p>
        </div>
        <span className="agent-preview-status">Review required</span>
      </div>
      <dl>
        <div><dt>Task</dt><dd>{action.taskTitle}</dd></div>
        {Object.entries(action.changes).map(([field, change]) => (
          <div key={field}><dt>{fieldLabel(field)}</dt><dd>{displayValue(change.before)} <span aria-hidden="true">→</span> {displayValue(change.after)}</dd></div>
        ))}
      </dl>
      <p className="agent-expiry">Expires {new Date(action.expiresAt).toLocaleTimeString()}</p>
      {result?.status === 'EXECUTED' && result.task ? (
        <p className="agent-action-result" role="status">
          Task saved. <Link to={result.href ?? `/app/${workspaceId}/projects/${action.projectId}`}>{result.task.title}</Link>
          {result.replayed ? ' (confirmation recovered)' : ''}
        </p>
      ) : null}
      {result?.status === 'CANCELLED' ? <p className="agent-action-result" role="status">Change cancelled.</p> : null}
      {result?.status === 'STALE' ? <p className="inline-error" role="alert">This task or project changed. Ask again to prepare a fresh preview.</p> : null}
      {result?.status === 'EXPIRED' ? <p className="inline-error" role="alert">This preview expired. Ask again to prepare a fresh one.</p> : null}
      {actionError ? <p className="inline-error" role="alert">{actionError}</p> : null}
      {canConfirm ? (
        <div className="agent-preview-actions">
          <button className="primary-button" disabled={busy} onClick={onConfirm} type="button">
            {busy ? 'Saving…' : 'Confirm change'}
          </button>
          <button className="secondary-button" disabled={busy} onClick={onCancel} type="button">
            Cancel
          </button>
        </div>
      ) : null}
    </section>
  );
}

function fieldLabel(field: string): string {
  return field === 'dueDate' ? 'Due date' : field.charAt(0).toUpperCase() + field.slice(1);
}

function AgentReferences({ references, workspaceId }: {
  references: AgentReference[];
  workspaceId: number;
}): ReactElement {
  const scoped = references.filter((reference) => reference.href.startsWith(`/app/${workspaceId}/`));
  if (!scoped.length) return <></>;
  return (
    <section className="agent-references" aria-label="Workspace results">
      <h2>Workspace results</h2>
      <ul>
        {scoped.map((reference) => (
          <li key={`${reference.type}-${reference.id}`}>
            <Link to={reference.href}>{reference.title}</Link>
            <small>{reference.type === 'DOCUMENT' ? 'Document' : 'Task'}</small>
            {reference.excerpt ? <p>{reference.excerpt}</p> : null}
          </li>
        ))}
      </ul>
    </section>
  );
}

function displayValue(value: unknown): string {
  if (value === null || value === undefined || value === '') return 'None';
  return String(value);
}

function actionSummary(response: AgentActionResponse): string {
  if (response.status === 'EXECUTED' && response.task) return `Confirmed: task ${response.task.id} was saved.`;
  if (response.status === 'CANCELLED') return 'The proposed change was cancelled.';
  if (response.status === 'STALE') return 'The proposed change was not applied because the task or project changed.';
  if (response.status === 'EXPIRED') return 'The proposed change expired without being applied.';
  return 'The proposed change was not applied.';
}
