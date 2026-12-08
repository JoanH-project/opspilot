export type AgentHistoryMessage = { role: 'USER' | 'ASSISTANT'; content: string };

export type AgentToolStep = {
  tool: string;
  status: 'COMPLETED' | 'PENDING_CONFIRMATION' | 'NEEDS_INPUT';
  summary: string;
  durationMs: number;
};

export type AgentReference = {
  type: 'DOCUMENT' | 'TASK';
  id: number;
  title: string;
  excerpt: string;
  href: string;
};

export type AgentCandidate = { id: number; label: string; detail: string };
export type AgentClarification = {
  field: string;
  question: string;
  candidates: AgentCandidate[];
};

export type AgentFieldChange = { before: unknown; after: unknown };
export type AgentActionPreview = {
  id: string;
  type: 'CREATE_TASK' | 'UPDATE_TASK';
  summary: string;
  projectName: string;
  projectId: number;
  taskId: number | null;
  taskTitle: string;
  changes: Record<string, AgentFieldChange>;
  expiresAt: string;
};

export type AgentTask = {
  id: number;
  projectId: number;
  title: string;
  description: string | null;
  status: 'TODO' | 'IN_PROGRESS' | 'DONE';
  priority: 'LOW' | 'MEDIUM' | 'HIGH';
  assigneeId: number | null;
  assigneeName: string | null;
  dueDate: string | null;
};

export type AgentChatResponse = {
  status: 'ANSWERED' | 'PENDING_CONFIRMATION' | 'NEEDS_INPUT' | 'LIMIT_REACHED';
  answer: string;
  requestId: string;
  tools: AgentToolStep[];
  pendingAction: AgentActionPreview | null;
  clarification: AgentClarification | null;
  references: AgentReference[];
};

export type AgentActionResponse = {
  status: 'EXECUTED' | 'CANCELLED' | 'EXPIRED' | 'STALE';
  replayed: boolean;
  task: AgentTask | null;
  href: string | null;
};
