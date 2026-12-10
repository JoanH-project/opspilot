package com.opspilot.agent;

public record AgentToolOutcome(
        Object modelResult,
        String summary,
        AgentActionPreview pendingAction,
        AgentClarification clarification) {
    public static AgentToolOutcome result(Object result, String summary) {
        return new AgentToolOutcome(result, summary, null, null);
    }
    public static AgentToolOutcome pending(AgentActionPreview preview) {
        return new AgentToolOutcome(null, "Awaiting user confirmation", preview, null);
    }
    public static AgentToolOutcome clarification(AgentClarification clarification) {
        return new AgentToolOutcome(clarification, "Needs user input", null, clarification);
    }
}
