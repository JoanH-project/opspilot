import { apiRequest } from './client';
import type { AgentActionResponse, AgentChatResponse, AgentHistoryMessage } from '../types/agent';

export type AgentAvailability = { enabled: boolean };

export const agentApi = {
  status: (workspaceId: number, token: string, signal?: AbortSignal) =>
    apiRequest<AgentAvailability>(`/api/workspaces/${workspaceId}/agent/status`, { signal }, token),

  chat: (workspaceId: number, turnId: string, history: AgentHistoryMessage[], message: string,
         token: string, signal?: AbortSignal) =>
    apiRequest<AgentChatResponse>(`/api/workspaces/${workspaceId}/agent/chat`, {
      method: 'POST',
      body: JSON.stringify({ turnId, history, message }),
      signal,
    }, token),

  confirm: (workspaceId: number, actionId: string, token: string) =>
    apiRequest<AgentActionResponse>(`/api/workspaces/${workspaceId}/agent/actions/${encodeURIComponent(actionId)}/confirm`, {
      method: 'POST',
    }, token),

  cancel: (workspaceId: number, actionId: string, token: string) =>
    apiRequest<AgentActionResponse>(`/api/workspaces/${workspaceId}/agent/actions/${encodeURIComponent(actionId)}/cancel`, {
      method: 'POST',
    }, token),
};
