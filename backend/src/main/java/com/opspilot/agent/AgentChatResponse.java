package com.opspilot.agent;

import java.util.List;

public record AgentChatResponse(
        String status,
        String answer,
        String requestId,
        List<AgentToolStep> tools,
        AgentActionPreview pendingAction,
        AgentClarification clarification,
        List<AgentReference> references) {
}
