package com.opspilot.agent;

public class AgentActionConflictException extends RuntimeException {
    public AgentActionConflictException() {
        super("This agent action is no longer available for confirmation");
    }
}
