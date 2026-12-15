package com.opspilot.agent;

public record AgentToolStep(String tool, String status, String summary, long durationMs) {
}
