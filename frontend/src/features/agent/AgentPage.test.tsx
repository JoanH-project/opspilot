import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { agentApi } from '../../api/agent';
import { AgentPage } from './AgentRoute';
import type { WorkspaceSummary } from '../../types/workspace';

const authState = vi.hoisted(() => ({
  token: 'test-token',
  currentUser: { id: 10, email: 'member@example.com', name: 'Member', createdAt: '2026-01-01T00:00:00Z' },
  logout: vi.fn(),
}));

vi.mock('../auth/useAuth', () => ({ useAuth: () => authState }));
vi.mock('../../api/agent', () => ({
  agentApi: { status: vi.fn(), chat: vi.fn(), confirm: vi.fn(), cancel: vi.fn() },
}));

const api = vi.mocked(agentApi);
const workspace: WorkspaceSummary = { id: 1, name: 'Operations', role: 'MEMBER', createdAt: '2026-01-01T00:00:00Z' };
const preview = {
  id: 'action-1', type: 'CREATE_TASK' as const, summary: 'Create task', projectName: 'Launch',
  projectId: 4, taskId: null, taskTitle: 'Review deployment checklist',
  changes: { priority: { before: null, after: 'MEDIUM' } }, expiresAt: '2026-12-08T06:30:00Z',
};

function renderAgent() {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter><AgentPage workspace={workspace} /></MemoryRouter>
    </QueryClientProvider>,
  );
}

describe('Agent page', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    api.status.mockResolvedValue({ enabled: true });
    api.chat.mockResolvedValue({ status: 'ANSWERED', answer: 'I found the runbook.', requestId: 'request-1', tools: [], pendingAction: null, clarification: null, references: [] });
    api.confirm.mockResolvedValue({
      status: 'EXECUTED', replayed: false,
      task: { id: 9, projectId: 4, title: 'Review deployment checklist', description: null,
        status: 'TODO', priority: 'MEDIUM', assigneeId: null, assigneeName: null, dueDate: null },
      href: '/app/1/projects/4#task-9',
    });
    api.cancel.mockResolvedValue({ status: 'CANCELLED', replayed: false, task: null, href: null });
  });

  afterEach(cleanup);

  async function waitForAgentReady(): Promise<void> {
    await waitFor(() => expect(screen.getByRole('textbox', { name: 'Message OpsPilot' })).toBeEnabled());
  }

  it('sends a workspace scoped turn and renders a safe markdown answer', async () => {
    const user = userEvent.setup();
    api.chat.mockResolvedValueOnce({
      status: 'ANSWERED', answer: 'Run `<script>alert(1)</script>` for details.', requestId: 'request-1',
      tools: [{ tool: 'search_documents', status: 'COMPLETED', summary: 'Found 1 current document passage(s)', durationMs: 16 }],
      pendingAction: null, clarification: null, references: [],
    });
    renderAgent();
    await waitForAgentReady();

    await user.type(screen.getByRole('textbox', { name: 'Message OpsPilot' }), 'Find the runbook');
    await user.click(screen.getByRole('button', { name: 'Send' }));

    expect(screen.getByText('<script>alert(1)</script>', { selector: 'code' })).toBeInTheDocument();
    expect(screen.getByText('Found 1 current document passage(s)')).toBeInTheDocument();
    expect(api.chat).toHaveBeenCalledWith(1, expect.any(String), [], 'Find the runbook', 'test-token', expect.any(AbortSignal));
  });

  it('keeps task writes as a preview until the user confirms', async () => {
    const user = userEvent.setup();
    api.chat.mockResolvedValueOnce({
      status: 'PENDING_CONFIRMATION', answer: 'Review the proposed change below. Nothing has been written yet.',
      requestId: 'request-2', tools: [{ tool: 'create_task', status: 'PENDING_CONFIRMATION', summary: 'Create task', durationMs: 4 }],
      pendingAction: preview, clarification: null, references: [],
    });
    renderAgent();
    await waitForAgentReady();

    await user.type(screen.getByRole('textbox', { name: 'Message OpsPilot' }), 'Create a task to review the deployment checklist');
    await user.click(screen.getByRole('button', { name: 'Send' }));
    expect(await screen.findByRole('region', { name: 'Task change preview' })).toBeInTheDocument();
    expect(api.confirm).not.toHaveBeenCalled();

    await user.click(screen.getByRole('button', { name: 'Confirm change' }));
    expect(await screen.findByRole('status')).toHaveTextContent('Task saved.');
    expect(api.confirm).toHaveBeenCalledWith(1, 'action-1', 'test-token');
    expect(screen.getByRole('link', { name: 'Review deployment checklist' })).toHaveAttribute('href', '/app/1/projects/4#task-9');
  });

  it('provides candidate choices for ambiguous workspace matches', async () => {
    const user = userEvent.setup();
    api.chat.mockResolvedValueOnce({
      status: 'NEEDS_INPUT', answer: 'Which project did you mean?\n\n- candidate(4): Launch — Active project',
      requestId: 'request-3', tools: [], pendingAction: null,
      clarification: { field: 'projectId', question: 'Which project did you mean?', candidates: [{ id: 4, label: 'Launch', detail: 'Active project' }] },
      references: [],
    });
    renderAgent();
    await waitForAgentReady();
    await user.type(screen.getByRole('textbox', { name: 'Message OpsPilot' }), 'Create a task in Launch');
    await user.click(screen.getByRole('button', { name: 'Send' }));
    await user.click(await screen.findByRole('button', { name: /Launch/ }));
    expect(screen.getByRole('textbox', { name: 'Message OpsPilot' })).toHaveValue('Use candidate 4: Launch');
  });

  it('retries a failed turn with the same turn id and request body', async () => {
    const user = userEvent.setup();
    api.chat.mockRejectedValueOnce({ status: 0, message: 'Network unavailable' }).mockResolvedValueOnce({
      status: 'ANSWERED', answer: 'Recovered.', requestId: 'request-4', tools: [], pendingAction: null, clarification: null, references: [],
    });
    renderAgent();
    await waitForAgentReady();
    await user.type(screen.getByRole('textbox', { name: 'Message OpsPilot' }), 'Check tasks');
    await user.click(screen.getByRole('button', { name: 'Send' }));
    await screen.findByRole('alert');
    await user.click(screen.getByRole('button', { name: 'Retry this turn' }));
    await waitFor(() => expect(api.chat).toHaveBeenCalledTimes(2));
    expect(api.chat.mock.calls[1].slice(0, 4)).toEqual(api.chat.mock.calls[0].slice(0, 4));
    expect(await screen.findByText('Recovered.')).toBeInTheDocument();
  });

  it('shows the backend disabled state and prevents a chat request', async () => {
    api.status.mockResolvedValueOnce({ enabled: false });
    renderAgent();

    expect(await screen.findByText(/Agent reasoning is disabled for this deployment/)).toBeInTheDocument();
    expect(screen.getByRole('textbox', { name: 'Message OpsPilot' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Send' })).toBeDisabled();
    expect(api.chat).not.toHaveBeenCalled();
  });

  it('lets the user retry availability after the status request fails', async () => {
    api.status.mockRejectedValueOnce({ status: 503, message: 'Agent service is unavailable' })
      .mockResolvedValueOnce({ enabled: true });
    renderAgent();

    expect(await screen.findByRole('alert')).toHaveTextContent('Agent service is unavailable');
    await userEvent.setup().click(screen.getByRole('button', { name: 'Retry availability check' }));
    await waitForAgentReady();
    expect(api.status).toHaveBeenCalledTimes(2);
  });
});
