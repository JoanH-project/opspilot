package com.opspilot.agent;

import java.time.Instant;
import java.util.Map;

public record AgentActionPreview(
        String id,
        String type,
        String summary,
        String projectName,
        Long projectId,
        Long taskId,
        String taskTitle,
        Map<String, AgentFieldChange> changes,
        Instant expiresAt) {
}
