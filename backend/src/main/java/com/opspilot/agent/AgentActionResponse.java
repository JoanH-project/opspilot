package com.opspilot.agent;

public record AgentActionResponse(String status, boolean replayed, AgentTaskView task, String href) {
}
